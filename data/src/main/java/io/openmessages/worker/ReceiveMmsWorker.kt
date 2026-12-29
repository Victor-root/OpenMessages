/*
 * Copyright (C) 2025
 *
 * This file is part of Open Messages.
 *
 * Open Messages is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Open Messages is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Open Messages.  If not, see <http://www.gnu.org/licenses/>.
 */
package io.openmessages.worker

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import androidx.core.net.toUri
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.android.mms.MmsConfig
import com.android.mms.service_alt.DownloadedMms
import com.android.mms.transaction.DownloadManager
import com.google.android.mms.pdu_alt.AcknowledgeInd
import com.google.android.mms.pdu_alt.EncodedStringValue
import com.google.android.mms.pdu_alt.NotificationInd
import com.google.android.mms.pdu_alt.NotifyRespInd
import com.google.android.mms.pdu_alt.PduComposer
import com.google.android.mms.pdu_alt.PduHeaders
import com.google.android.mms.pdu_alt.PduPersister
import com.google.android.mms.util_alt.SqliteWrapper
import com.klinker.android.send_message.MmsIntents
import com.klinker.android.send_message.SmsManagerFactory
import com.klinker.android.send_message.Utils
import io.openmessages.blocking.BlockingClient
import io.openmessages.blocking.LinkSpamFilter
import io.openmessages.interactor.UpdateBadge
import io.openmessages.manager.ActiveConversationManager
import io.openmessages.manager.NotificationManager
import io.openmessages.manager.ShortcutManager
import io.openmessages.mms.isMms
import io.openmessages.receiver.MessageSentReceiver
import io.openmessages.repository.ContactRepository
import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.MessageContentFilterRepository
import io.openmessages.repository.MessageRepository
import io.openmessages.repository.SyncRepository
import io.openmessages.util.Preferences
import io.openmessages.util.kb
import io.openmessages.util.note
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

class ReceiveMmsWorker(appContext: Context, workerParams: WorkerParameters)
    : Worker(appContext, workerParams) {
    companion object {
        private const val INPUT_DATA_SUBSCRIPTION_ID = "subscriptionId"
        private const val INPUT_DATA_EXTRA_FILE_PATH = "filePath"
        private const val INPUT_DATA_EXTRA_LOCATION_URL = "locationUrl"
        private const val INPUT_DATA_EXTRA_MMS_HTTP_STATUS = "mmsHttpStatus"
        private const val INPUT_DATA_EXTRA_URI = "extraUri"

        private const val LOCATION_SELECTION =
            Telephony.Mms.MESSAGE_TYPE + "=? AND " + Telephony.Mms.CONTENT_LOCATION + " =?"

        /**
         * Takes in what the download of the MMS at [location] left in the file at [filePath], once
         * what an earlier one left is dealt with: Android and the app may both have fetched it.
         */
        fun start(
            context: Context, notificationUri: Uri?, location: String?, filePath: String?, subscriptionId: Int,
            httpStatus: Int = 0
        ) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "receive $location",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<ReceiveMmsWorker>()
                    .setInputData(
                        workDataOf(
                            INPUT_DATA_SUBSCRIPTION_ID to subscriptionId,
                            INPUT_DATA_EXTRA_FILE_PATH to filePath,
                            INPUT_DATA_EXTRA_LOCATION_URL to location,
                            INPUT_DATA_EXTRA_MMS_HTTP_STATUS to httpStatus,
                            INPUT_DATA_EXTRA_URI to notificationUri?.toString()
                        )
                    )
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
            )
        }
    }

    @Inject lateinit var activeConversationManager: ActiveConversationManager
    @Inject lateinit var conversationRepo: ConversationRepository
    @Inject lateinit var blockingClient: BlockingClient
    @Inject lateinit var prefs: Preferences
    @Inject lateinit var syncRepo: SyncRepository
    @Inject lateinit var messageRepo: MessageRepository
    @Inject lateinit var notificationManager: NotificationManager
    @Inject lateinit var updateBadge: UpdateBadge
    @Inject lateinit var shortcutManager: ShortcutManager
    @Inject lateinit var filterRepo: MessageContentFilterRepository
    @Inject lateinit var contactsRepo: ContactRepository
    @Inject lateinit var linkSpamFilter: LinkSpamFilter

    override fun doWork(): Result {
        val subscriptionId = inputData.getInt(INPUT_DATA_SUBSCRIPTION_ID, -1)
        val filePath = inputData.getString(INPUT_DATA_EXTRA_FILE_PATH) ?: ""
        val locationUrl = inputData.getString(INPUT_DATA_EXTRA_LOCATION_URL) ?: ""
        val extraUri = inputData.getString(INPUT_DATA_EXTRA_URI) ?: ""

        if (filePath.isEmpty()) {
            Timber.e("empty file path")
            return Result.failure(inputData)
        }

        if (locationUrl.isEmpty()) {
            Timber.e("empty location url")
            return Result.failure(inputData)
        }

        if (extraUri.isEmpty()) {
            Timber.e("empty extra uri")
            return Result.failure(inputData)
        }

        note {
            "taking in the download of $extraUri, subscription $subscriptionId, " +
                    "http status ${inputData.getInt(INPUT_DATA_EXTRA_MMS_HTTP_STATUS, 0)}, " +
                    "attempt ${runAttemptCount + 1}"
        }

        val downloadFile = File(filePath)
        if (DownloadManager.isDownloaded(locationUrl)) {
            note { "download of $extraUri ignored: that mms was already received" }
            downloadFile.delete()
            DownloadManager.finishDownload(locationUrl)
            return Result.success()
        }

        try {
            // empty or absent when it could not be downloaded
            val mmsData = if (downloadFile.exists()) downloadFile.readBytes() else ByteArray(0)

            note { "downloaded: ${kb(mmsData.size)}, is an mms ${mmsData.isMms()}" }

            if (mmsData.isMms()) {
                // build notification ind (beware this must be done prior to DownloadedMms.persist)
                val notificationInd =
                    PduPersister.getPduPersister(applicationContext).load(extraUri.toUri())
                            as NotificationInd

                // persist message
                MmsConfig.init(applicationContext)
                val messageUri = DownloadedMms.persist(
                    applicationContext, mmsData, locationUrl, subscriptionId, null
                )

                handleHttpError(
                    applicationContext,
                    inputData.getInt(INPUT_DATA_EXTRA_MMS_HTTP_STATUS, 0),
                    locationUrl
                )

                // if message was persisted ok
                if (messageUri != null) {
                    DownloadManager.setDownloaded(locationUrl)

                    // Received, whatever is decided about it below: a message blocked or filtered
                    // out here and left unacknowledged would be pushed again by the carrier
                    sendAcknowledgeInd(applicationContext, subscriptionId, notificationInd)
                    sendNotifyRespInd(applicationContext, subscriptionId, notificationInd)

                    // Sync the message
                    val message = syncRepo.syncMessage(messageUri)
                        ?: run {
                            note { "$messageUri could not be taken into the app: not shown, not notified" }
                            return Result.failure(inputData)
                        }
                    note { "received mms $messageUri is message ${message.id} on thread ${message.threadId}" }

                    // TODO: Ideally this is done when we're saving the MMS to ContentResolver
                    // This change can be made once we move the MMS storing code to the Data module
                    if (activeConversationManager.getActiveConversation() == message.threadId) {
                        messageRepo.markRead(listOf(message.threadId))
                    }

                    // Because we use the smsmms library for receiving and storing MMS, we'll need
                    // to check if it should be blocked after we've pulled it into the database. If it
                    // turns out that it should be dropped, then delete it
                    // TODO Don't store blocked messages in the first place
                    val baseAction = blockingClient.shouldBlock(message.address).blockingGet()

                    // Phishing links: upgrade to a block when the body contains a known phishing
                    // link (unless already blocked or the source is off).
                    val action = when {
                        baseAction !is BlockingClient.Action.Block &&
                            prefs.blockSourcePhishing.get() ->
                            linkSpamFilter.firstBlockedDomain(message.getText())
                                ?.let { domain -> BlockingClient.Action.Block(domain) }
                                ?: baseAction
                        else -> baseAction
                    }

                    val shouldDrop = prefs.drop.get()
                    note {
                        "message ${message.id}: blocking says ${baseAction.javaClass.simpleName}, " +
                                "blocked for a phishing link ${action !== baseAction}, drop blocked $shouldDrop"
                    }

                    if (action is BlockingClient.Action.Block && shouldDrop) {
                        note { "message ${message.id} dropped: sender blocked and dropping blocked messages is on" }
                        messageRepo.deleteMessages(listOf(message.id))
                    } else {
                        val messageFilterAction = filterRepo.isBlocked(message.getText(), message.address, contactsRepo)
                        if (messageFilterAction) {
                            note { "message ${message.id} dropped: it matches a content filter" }
                            messageRepo.deleteMessages(listOf(message.id))
                            return Result.failure(inputData)
                        }

                        // Create/refresh the conversation row *before* applying the block
                        // state. A message from a brand-new sender has no conversation row yet at
                        // this point, so marking it blocked first would no-op and the row
                        // created afterwards would default to not-blocked, letting spam through.
                        //
                        // The onCreate hook seeds the blocked state inside the creation
                        // transaction so a new spam conversation is born blocked and never flashes in
                        // the inbox. The when() below still covers already-existing conversations.
                        conversationRepo.updateConversations(listOf(message.threadId))
                        val conversation =
                            conversationRepo.getOrCreateConversation(message.threadId) { created ->
                                if (action is BlockingClient.Action.Block) {
                                    created.blocked = true
                                    created.blockingClient = prefs.blockingManager.get()
                                    created.blockReason = action.reason
                                }
                            } ?: run {
                                note { "message ${message.id}: no conversation for its thread, not notified" }
                                return Result.failure(inputData)
                            }

                        when (action) {
                            is BlockingClient.Action.Block -> {
                                messageRepo.markRead(listOf(message.threadId))
                                conversationRepo.markBlocked(
                                    listOf(message.threadId),
                                    prefs.blockingManager.get(),
                                    action.reason
                                )
                            }

                            is BlockingClient.Action.Unblock ->
                                conversationRepo.markUnblocked(message.threadId)

                            else -> Unit
                        }

                        // don't notify (continue) for blocked conversations. Re-read the freshly
                        // applied state rather than the row we fetched before the block decision.
                        if (conversationRepo.getConversation(message.threadId)?.blocked == true) {
                            note { "message ${message.id} not notified: its conversation is blocked" }
                            return Result.success(inputData)
                        }

                        // unarchive conversation if necessary
                        if (conversation.archived) {
                            note { "thread ${conversation.id} unarchived" }
                            conversationRepo.markUnarchived(listOf(conversation.id))
                        }

                        // update/create notification
                        note { "message ${message.id}: updating the notification of thread ${conversation.id}" }
                        notificationManager.update(conversation.id)

                        // update shortcuts
                        shortcutManager.updateShortcuts()
                        shortcutManager.getOrCreateShortcut(conversation.id)

                        // update the badge and widget
                        updateBadge.execute(Unit)
                    }
                } else {
                    note { "the downloaded mms of $extraUri could not be written in the system's messages" }
                    tryAgainLater(extraUri, subscriptionId)
                }
            } else {
                tryAgainLater(extraUri, subscriptionId)
            }
        } catch (e: IOException) {
            Timber.e(e, "could not read the downloaded mms")
        } catch (e: Exception) {
            Timber.e(e, "could not take in the downloaded mms")
        } finally {
            downloadFile.delete()
            // Done with, received or not: a download left marked as running could never be tried again
            DownloadManager.finishDownload(locationUrl)
        }

        note { "download of $extraUri dealt with" }

        return Result.success()
    }

    private fun tryAgainLater(notificationUri: String, subscriptionId: Int) {
        Timber.e("no mms in the response")
        RetryMmsDownloadWorker.schedule(applicationContext, notificationUri.toUri(), subscriptionId)
    }

    private fun handleHttpError(context: Context, mmsHttpStatus: Int, locationUrl: String) {
        if ((mmsHttpStatus == 404) || (mmsHttpStatus == 400)) {
            // Delete the corresponding NotificationInd
            note { "http status $mmsHttpStatus: deleting the announcement of the mms, it will not be retried" }
            SqliteWrapper.delete(
                context, context.contentResolver, Telephony.Mms.CONTENT_URI,
                LOCATION_SELECTION,
                arrayOf(
                    PduHeaders.MESSAGE_TYPE_NOTIFICATION_IND.toString(),
                    locationUrl
                )
            )
        }
    }

    private fun sendResponsePdu(
        context: Context, subscriptionId: Int, contentLocation: ByteArray, pduBytes: ByteArray
    ) {
        // write pdu bytes to temporary file
        val fileName = "send.notify.${UUID.randomUUID()}.dat"

        val contentUri = Uri.Builder()
            .authority("${context.packageName}.MmsFileProvider")
            .path(fileName)
            .scheme(ContentResolver.SCHEME_CONTENT)
            .build()

        val file = File(context.cacheDir, fileName)
        try {
            FileOutputStream(file).use { outputStream ->
                outputStream.write(pduBytes)
            }
        } catch (e: Exception) {
            Timber.e(e, "error writing notify send file")
        }

        val useWapMmsc = MmsConfig.getNotifyWapMMSC()
        note { "handing the answer to the carrier to Android, subscription $subscriptionId, wap mmsc $useWapMmsc" }

        SmsManagerFactory.createSmsManager(context, subscriptionId).sendMultimediaMessage(
            context, contentUri,
            if (useWapMmsc) String(contentLocation) else null,
            null,
            PendingIntent.getBroadcast(
                context, 0,
                Intent(context, MessageSentReceiver::class.java)
                    .setData(contentUri) // this is only used to make pending intent unique
                    .putExtra(MmsIntents.EXTRA_FILE_PATH, file.path)
                    .putExtra(MessageSentReceiver.EXTRA_IS_NOTIFY, 1),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
    }

    private fun sendAcknowledgeInd(
        context: Context, subscriptionId: Int, notificationInd: NotificationInd
    ) {
        note { "create m-acknowledge.ind, asked for ${notificationInd.transactionId != null}" }

        try {
            // if the Transaction-ID isn't set in the M-Retrieve.conf, it means
            // the MMS proxy-relay doesn't require an ACK
            if (notificationInd.transactionId != null) {
                val ackInd = AcknowledgeInd(
                    PduHeaders.CURRENT_MMS_VERSION, notificationInd.transactionId
                ).apply {
                    // insert the 'from' address per spec
                    from = EncodedStringValue(Utils.getMyPhoneNumber(context).orEmpty())
                }

                val pdu = PduComposer(context, ackInd).make()

                // pack m-acknowledge.ind and send it
                sendResponsePdu(context, subscriptionId, notificationInd.contentLocation, pdu)
            }
        } catch (e: Exception) {
            Timber.e(e, "error creating m-acknowledge.ind")
        }
    }

    private fun sendNotifyRespInd(
        context: Context, subscriptionId: Int, notificationInd: NotificationInd
    ) {
        note { "create m-notifyresp.ind, asked for ${notificationInd.transactionId != null}" }

        try {
            if (notificationInd.transactionId != null) {
                val notifyRespInd = NotifyRespInd(
                    PduHeaders.CURRENT_MMS_VERSION,
                    notificationInd.transactionId,
                    PduHeaders.STATUS_RETRIEVED
                )

                val pdu = PduComposer(context, notifyRespInd).make()

                // pack m-notifyresp.ind and send it
                sendResponsePdu(context, subscriptionId, notificationInd.contentLocation, pdu)
            }
        } catch (e: Exception) {
            Timber.e(e, "error creating m-notifyresp.ind")
        }
    }

    override fun getForegroundInfo() = ForegroundInfo(
        0,
        notificationManager.getForegroundNotificationForWorkersOnOlderAndroids()
    )

}
