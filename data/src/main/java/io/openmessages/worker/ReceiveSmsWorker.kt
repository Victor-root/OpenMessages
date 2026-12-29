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

import android.content.ContentUris
import android.content.Context
import android.provider.Telephony
import androidx.work.ForegroundInfo
import androidx.work.Worker
import androidx.work.WorkerParameters
import io.openmessages.blocking.BlockingClient
import io.openmessages.blocking.LinkSpamFilter
import io.openmessages.interactor.UpdateBadge
import io.openmessages.manager.NotificationManager
import io.openmessages.manager.ShortcutManager
import io.openmessages.repository.ContactRepository
import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.MessageContentFilterRepository
import io.openmessages.repository.MessageRepository
import io.openmessages.repository.SyncRepository
import io.openmessages.util.Preferences
import io.openmessages.util.note
import javax.inject.Inject

class ReceiveSmsWorker(appContext: Context, workerParams: WorkerParameters)
    : Worker(appContext, workerParams) {
    companion object {
        /** The id of the received SMS in the system's messages */
        const val INPUT_DATA_KEY_CONTENT_ID = "contentId"
    }

    @Inject lateinit var conversationRepo: ConversationRepository
    @Inject lateinit var blockingClient: BlockingClient
    @Inject lateinit var prefs: Preferences
    @Inject lateinit var messageRepo: MessageRepository
    @Inject lateinit var syncRepo: SyncRepository
    @Inject lateinit var notificationManager: NotificationManager
    @Inject lateinit var updateBadge: UpdateBadge
    @Inject lateinit var shortcutManager: ShortcutManager
    @Inject lateinit var filterRepo: MessageContentFilterRepository
    @Inject lateinit var contactsRepo: ContactRepository
    @Inject lateinit var linkSpamFilter: LinkSpamFilter

    override fun doWork(): Result {
        val contentId = inputData.getLong(INPUT_DATA_KEY_CONTENT_ID, -1)
        if (contentId <= 0) {
            note { "received sms not taken in: content id was $contentId" }
            return Result.failure(inputData)
        }

        note { "taking in the received content://sms/$contentId, attempt ${runAttemptCount + 1}" }

        // Written to the app's database here rather than when the message arrived, as that waits
        // for a sync running just now, which is fine for a worker
        val message = syncRepo.syncMessage(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, contentId))
            ?: run {
                note { "content://sms/$contentId could not be taken into the app: not shown, not notified" }
                return Result.failure(inputData)
            }
        note { "received sms is message ${message.id} on thread ${message.threadId}" }

        val baseAction = blockingClient.shouldBlock(message.address).blockingGet()

        // Phishing links: if not already blocked and the source is on, treat the message as blocked
        // when its body contains a link to a known phishing domain.
        val action = when {
            baseAction !is BlockingClient.Action.Block &&
                prefs.blockSourcePhishing.get() ->
                linkSpamFilter.firstBlockedDomain(message.getText())
                    ?.let { domain -> BlockingClient.Action.Block(domain) }
                    ?: baseAction
            else -> baseAction
        }

        note {
            "message ${message.id}: blocking says ${baseAction.javaClass.simpleName}, " +
                    "blocked for a phishing link ${action !== baseAction}"
        }

        // Handle the "delete and bail" cases first, before the conversation row is created below.
        // A dropped message must not leave a conversation behind in either the inbox or the blocked
        // list, so these have to run before getOrCreateConversation().
        if ((action is BlockingClient.Action.Block) && prefs.drop.get()) {
            // blocked and 'drop blocked' remove from db and don't continue
            note { "message ${message.id} dropped: sender blocked and dropping blocked messages is on" }
            messageRepo.deleteMessages(listOf(message.id))
            return Result.failure(inputData)
        }

        val messageFilterAction = filterRepo.isBlocked(message.getText(), message.address, contactsRepo)
        if (messageFilterAction) {
            note { "message ${message.id} dropped: it matches a content filter" }
            messageRepo.deleteMessages(listOf(message.id))
            return Result.failure(inputData)
        }

        // Create/refresh the conversation row *before* applying the block state. A message from
        // a brand-new sender has no conversation row yet at this point (insertReceivedSms only
        // saves the Message), so marking it blocked first would no-op and the row created
        // afterwards would default to not-blocked, letting spam slip into the inbox.
        //
        // The onCreate hook seeds the blocked state *inside* the creation transaction, so a
        // newly arrived spam conversation is born blocked and never flashes in the inbox before a
        // separate block transaction lands. The when() below still covers conversations that already
        // existed (onCreate only runs when the row is actually created).
        conversationRepo.updateConversations(listOf(message.threadId))
        val conversation = conversationRepo.getOrCreateConversation(message.threadId) { created ->
            if (action is BlockingClient.Action.Block) {
                created.blocked = true
                created.blockingClient = prefs.blockingManager.get()
                created.blockReason = action.reason
            }
        } ?: run {
            note { "message ${message.id}: no conversation for thread ${message.threadId}, not notified" }
            return Result.failure(inputData)
        }

        when {
            action is BlockingClient.Action.Block -> {
                // blocked
                note { "thread ${message.threadId} marked as blocked and read" }
                messageRepo.markRead(listOf(message.threadId))
                conversationRepo.markBlocked(
                    listOf(message.threadId),
                    prefs.blockingManager.get(),
                    action.reason
                )
            }

            action is BlockingClient.Action.Unblock -> {
                // unblock
                note { "thread ${message.threadId} unblocked if it was blocked" }
                conversationRepo.markUnblocked(message.threadId)
            }
        }

        // Re-read the freshly-applied state rather than the conversation we fetched before the
        // block decision: don't notify (continue) for blocked conversations.
        if (conversationRepo.getConversation(message.threadId)?.blocked == true) {
            note { "message ${message.id} not notified: its conversation is blocked" }
            return Result.failure(inputData)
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

        note { "message ${message.id} taken in" }

        return Result.success()
    }

    override fun getForegroundInfo() = ForegroundInfo(
        0,
        notificationManager.getForegroundNotificationForWorkersOnOlderAndroids()
    )

}
