/*
 * Copyright (C) 2026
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
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.android.mms.transaction.DownloadManager
import io.openmessages.manager.NotificationManager
import io.openmessages.mms.DirectMmsDownload
import io.openmessages.mms.MmsNetworks
import io.openmessages.util.note
import kotlinx.coroutines.delay
import javax.inject.Inject

/**
 * Fetches an MMS in the place of Android when Android, asked for it, gets stuck: it only owns up to
 * it after three minutes, and would get stuck again at the next try.
 *
 * It mostly waits, which must not take the place of a message being received: WorkManager only has
 * a few threads for all the workers that are not coroutines.
 */
class WatchMmsDownloadWorker(appContext: Context, workerParams: WorkerParameters)
    : CoroutineWorker(appContext, workerParams) {
    companion object {
        private const val INPUT_DATA_NOTIFICATION_URI = "notificationUri"
        private const val INPUT_DATA_LOCATION = "location"
        private const val INPUT_DATA_SUBSCRIPTION_ID = "subscriptionId"

        private const val NETWORK_PATIENCE_MS = 30_000L

        // A download takes well under a second, unless the mobile network is poor. Over Wi-Fi, one too
        // many costs nothing, so that there is no need to wait until Android is known to be stuck
        private const val WIFI_PATIENCE_MS = 500L
        private const val MOBILE_PATIENCE_MS = 25_000L

        private const val LOOK_EVERY_MS = 100L

        /** The notification is the one that announced the MMS at [location] */
        fun start(context: Context, notificationUri: Uri, location: String, subscriptionId: Int) {
            WorkManager.getInstance(context).enqueue(
                OneTimeWorkRequestBuilder<WatchMmsDownloadWorker>()
                    .setInputData(
                        workDataOf(
                            INPUT_DATA_NOTIFICATION_URI to notificationUri.toString(),
                            INPUT_DATA_LOCATION to location,
                            INPUT_DATA_SUBSCRIPTION_ID to subscriptionId
                        )
                    )
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
            )
        }
    }

    @Inject lateinit var notificationManager: NotificationManager

    override suspend fun doWork(): Result {
        val notificationUri = inputData.getString(INPUT_DATA_NOTIFICATION_URI)?.toUri() ?: run {
            note { "mms download not watched: no announcement given" }
            return Result.failure()
        }
        val location = inputData.getString(INPUT_DATA_LOCATION) ?: run {
            note { "download of $notificationUri not watched: no location given" }
            return Result.failure()
        }
        val subscriptionId = inputData.getInt(INPUT_DATA_SUBSCRIPTION_ID, -1)
        note { "watching Android download $notificationUri, subscription $subscriptionId" }

        if (isStuck(location, subscriptionId)) {
            note { "mms: no answer from Android for $notificationUri, fetching it without" }
            DirectMmsDownload(applicationContext, notificationUri, location, subscriptionId).run()
        } else {
            note { "Android is done with $notificationUri" }
        }
        return Result.success()
    }

    /** Waits for Android to answer, false when it did. */
    private suspend fun isStuck(location: String, subscriptionId: Int): Boolean =
        MmsNetworks(applicationContext, subscriptionId).use { networks ->
            var since = SystemClock.elapsedRealtime()
            var up = false
            while (DownloadManager.isDownloading(location)) {
                val now = SystemClock.elapsedRealtime()
                val network = networks.broughtUp(0)?.second
                if (network != null && !up) {
                    up = true
                    since = now
                    note { "mms: network up, mobile ${network.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)}" }
                }
                val patience = when {
                    network == null -> NETWORK_PATIENCE_MS
                    network.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> MOBILE_PATIENCE_MS
                    else -> WIFI_PATIENCE_MS
                }
                if (now - since > patience) {
                    note { "mms: waited ${now - since} ms, network up $up" }
                    return true
                }
                delay(LOOK_EVERY_MS)
            }
            false
        }

    override suspend fun getForegroundInfo() = ForegroundInfo(
        0,
        notificationManager.getForegroundNotificationForWorkersOnOlderAndroids()
    )

}
