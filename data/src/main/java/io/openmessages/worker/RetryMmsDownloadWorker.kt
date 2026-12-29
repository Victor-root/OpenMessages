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
import android.net.Uri
import android.provider.Telephony.Mms
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.android.mms.MmsConfig
import com.android.mms.transaction.DownloadManager
import com.android.mms.transaction.PushReceiver
import com.google.android.mms.pdu_alt.MmsException
import com.google.android.mms.pdu_alt.PduHeaders
import io.openmessages.mms.DirectMmsDownload
import io.openmessages.util.note
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Downloads again an MMS that could not be downloaded when it was announced, such as one that came
 * where there was no data, further and further apart until it is there.
 */
class RetryMmsDownloadWorker(appContext: Context, workerParams: WorkerParameters)
    : CoroutineWorker(appContext, workerParams) {
    companion object {
        private const val INPUT_DATA_NOTIFICATION_URI = "notificationUri"
        private const val INPUT_DATA_SUBSCRIPTION_ID = "subscriptionId"

        private const val FIRST_RETRY_MINUTES = 1L

        // About two and a half days: carriers don't keep a message much longer than that
        private const val MAX_ATTEMPTS = 20

        /** The notification is the one that announced the MMS, which is there until it is downloaded */
        fun schedule(context: Context, notificationUri: Uri, subscriptionId: Int) {
            note { "$notificationUri to be downloaded again, unless already planned, subscription $subscriptionId" }
            WorkManager.getInstance(context).enqueueUniqueWork(
                notificationUri.toString(),
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<RetryMmsDownloadWorker>()
                    .setInputData(
                        workDataOf(
                            INPUT_DATA_NOTIFICATION_URI to notificationUri.toString(),
                            INPUT_DATA_SUBSCRIPTION_ID to subscriptionId
                        )
                    )
                    .setInitialDelay(FIRST_RETRY_MINUTES, TimeUnit.MINUTES)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, FIRST_RETRY_MINUTES, TimeUnit.MINUTES)
                    .build()
            )
        }

        /**
         * Schedules every MMS announced and still kept by the carrier: one that was given up on, or
         * announced while another app was in charge of the messages. Blocking.
         */
        fun scheduleWaiting(context: Context) {
            val now = System.currentTimeMillis() / 1000
            try {
                context.contentResolver.query(
                    Mms.Inbox.CONTENT_URI,
                    arrayOf(Mms._ID, Mms.SUBSCRIPTION_ID),
                    "${Mms.MESSAGE_TYPE} = ${PduHeaders.MESSAGE_TYPE_NOTIFICATION_IND} AND ${Mms.EXPIRY} > $now",
                    null, null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        schedule(context, ContentUris.withAppendedId(Mms.Inbox.CONTENT_URI, cursor.getLong(0)), cursor.getInt(1))
                    }
                    note { "${cursor.count} announced mms still to download" }
                } ?: note { "could not look for the mms still to download: no answer from the system" }
            } catch (e: RuntimeException) {
                Timber.w(e, "could not look for the mms still to download")
            }
        }
    }

    override suspend fun doWork(): Result {
        val notificationUri = inputData.getString(INPUT_DATA_NOTIFICATION_URI)?.toUri() ?: run {
            note { "mms not downloaded again: no announcement given" }
            return Result.failure()
        }

        val location = try {
            PushReceiver.getContentLocation(applicationContext, notificationUri)
        } catch (e: MmsException) {
            note { "$notificationUri downloaded since, or deleted" }
            return Result.success()
        } catch (e: SecurityException) {
            // Not the default SMS app for now: failing here would drop the message for good
            Timber.w(e, "the mms can't be read")
            return Result.retry()
        }

        if (runAttemptCount >= MAX_ATTEMPTS) {
            Timber.w("mms given up on after $runAttemptCount attempts")
            return Result.failure()
        }

        val subscriptionId = inputData.getInt(INPUT_DATA_SUBSCRIPTION_ID, -1)
        note { "downloading $notificationUri again, attempt ${runAttemptCount + 1}, subscription $subscriptionId" }
        // Android has failed at it already
        if (DirectMmsDownload(applicationContext, notificationUri, location, subscriptionId).run()) {
            note { "$notificationUri fetched without Android, to be taken in" }
            return Result.retry()
        }

        try {
            note { "asking Android to download $notificationUri" }
            MmsConfig.init(applicationContext)
            DownloadManager.getInstance().downloadMultimediaMessage(
                applicationContext, location, notificationUri, subscriptionId
            )
            WatchMmsDownloadWorker.start(applicationContext, notificationUri, location, subscriptionId)
        } catch (e: RuntimeException) {
            Timber.w(e, "could not download the mms again")
        }

        // Whether it went through is known at the next attempt
        return Result.retry()
    }

}
