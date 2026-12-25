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

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.android.mms.MmsConfig
import com.android.mms.transaction.DownloadManager
import com.android.mms.transaction.PushReceiver
import com.google.android.mms.pdu_alt.MmsException
import io.openmessages.data.BuildConfig
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Downloads again an MMS that could not be downloaded when it was announced, such as one that came
 * where there was no data, further and further apart until it is there.
 */
class RetryMmsDownloadWorker(appContext: Context, workerParams: WorkerParameters)
    : Worker(appContext, workerParams) {
    companion object {
        private const val INPUT_DATA_NOTIFICATION_URI = "notificationUri"
        private const val INPUT_DATA_SUBSCRIPTION_ID = "subscriptionId"

        private const val FIRST_RETRY_MINUTES = 1L

        // About two and a half days: carriers don't keep a message much longer than that
        private const val MAX_ATTEMPTS = 20

        /** The notification is the one that announced the MMS, which is there until it is downloaded */
        fun schedule(context: Context, notificationUri: Uri, subscriptionId: Int) {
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
    }

    override fun doWork(): Result {
        val notificationUri = inputData.getString(INPUT_DATA_NOTIFICATION_URI)?.toUri() ?: return Result.failure()

        val location = try {
            PushReceiver.getContentLocation(applicationContext, notificationUri)
        } catch (e: MmsException) {
            Timber.v("mms downloaded since, or deleted")
            return Result.success()
        }

        if (runAttemptCount >= MAX_ATTEMPTS) {
            Timber.w("mms given up on after $runAttemptCount attempts")
            return Result.failure()
        }

        if (BuildConfig.DEBUG) Timber.v("downloading the mms again, attempt ${runAttemptCount + 1}")
        try {
            MmsConfig.init(applicationContext)
            DownloadManager.getInstance().downloadMultimediaMessage(
                applicationContext, location, notificationUri, inputData.getInt(INPUT_DATA_SUBSCRIPTION_ID, -1)
            )
        } catch (e: RuntimeException) {
            Timber.w(e, "could not download the mms again")
        }

        // Whether it went through is known at the next attempt
        return Result.retry()
    }

}
