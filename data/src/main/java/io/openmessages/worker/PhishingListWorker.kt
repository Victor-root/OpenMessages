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
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import io.openmessages.blocking.BlockingListDownloader
import io.openmessages.util.Preferences
import io.openmessages.util.note
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Downloads the phishing list again every week while its source is on, as the sites it names change
 * all the time. A download that fails leaves the list already there in place.
 */
class PhishingListWorker(appContext: Context, workerParams: WorkerParameters)
: Worker(appContext, workerParams) {

    companion object {
        private val WORKER_TAG: String = PhishingListWorker::class.java.simpleName
        private const val INTERVAL_DAYS = 7L

        fun register(context: Context) {
            note { "phishing list refresh planned every $INTERVAL_DAYS days" }
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORKER_TAG,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequest.Builder(PhishingListWorker::class.java, INTERVAL_DAYS, TimeUnit.DAYS)
                    // Turning the source on has just downloaded the list
                    .setInitialDelay(INTERVAL_DAYS, TimeUnit.DAYS)
                    .setConstraints(
                        Constraints.Builder()
                            // Several megabytes, which mobile data may be charged for
                            .setRequiredNetworkType(NetworkType.UNMETERED)
                            .setRequiresBatteryNotLow(true)
                            .build()
                    )
                    .addTag(WORKER_TAG)
                    .build()
            )
        }

        fun cancel(context: Context) {
            note { "no phishing list refresh: the source is off" }
            WorkManager.getInstance(context).cancelUniqueWork(WORKER_TAG)
        }
    }

    @Inject lateinit var downloader: BlockingListDownloader
    @Inject lateinit var prefs: Preferences

    override fun doWork(): Result {
        return try {
            val count = downloader.updatePhishing().blockingGet()
            note { "phishing list refreshed: $count domains" }
            if (prefs.blockSourcePhishing.get()) {
                prefs.blockPhishingCount.set(count)
            } else {
                // Turned off while the list was on its way
                note { "phishing source turned off meanwhile, list not kept" }
                downloader.clearPhishing()
            }
            Result.success()
        } catch (e: Exception) {
            Timber.w(e, "Phishing list refresh failed")
            Result.retry()
        }
    }

}
