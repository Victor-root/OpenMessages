/*
 * Copyright (C) 2017 Moez Bhatti <moez.bhatti@gmail.com>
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
package io.openmessages.feature.backup

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.android.AndroidInjection
import io.openmessages.common.util.extensions.getLabel
import io.openmessages.manager.NotificationManager
import io.openmessages.model.BackupCategory
import io.openmessages.repository.BackupRepository
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.schedulers.Schedulers
import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject


class RestoreBackupService : Service() {

    companion object {
        private const val NOTIFICATION_ID = -1

        private const val ACTION_START = "ACTION_START"
        private const val ACTION_STOP = "ACTION_STOP"
        private const val EXTRA_FOLDER_URI = "EXTRA_FOLDER_URI"
        private const val EXTRA_FOLDER_NAME = "EXTRA_FOLDER_NAME"
        private const val EXTRA_CATEGORIES = "EXTRA_CATEGORIES"

        fun start(context: Context, folder: Uri, folderName: String, categories: Set<BackupCategory>) {
            val intent = Intent(context, RestoreBackupService::class.java)
                .setAction("${context.packageName}.$ACTION_START")
                .putExtra("${context.packageName}.$EXTRA_FOLDER_URI", folder.toString())
                .putExtra("${context.packageName}.$EXTRA_FOLDER_NAME", folderName)
                .putExtra("${context.packageName}.$EXTRA_CATEGORIES", categories.map { it.name }.toTypedArray())

            ContextCompat.startForegroundService(context, intent)
        }
    }

    @Inject lateinit var backupRepo: BackupRepository
    @Inject lateinit var notificationManager: NotificationManager

    private val notification by lazy { notificationManager.getNotificationForBackup() }

    override fun onCreate() = AndroidInjection.inject(this)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            "${baseContext.packageName}.${ACTION_START}" -> start(intent)
            "${baseContext.packageName}.${ACTION_STOP}" -> stop()
            else -> note { "started with nothing to do" }
        }

        // A restore cut short by the app being killed can't take up where it stopped, so the
        // service is not brought back without one
        return START_NOT_STICKY
    }

    @SuppressLint("CheckResult")
    private fun start(intent: Intent) {
        val notificationManager = NotificationManagerCompat.from(this)

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification.build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        backupRepo.getRestoreProgress()
            .sample(200, TimeUnit.MILLISECONDS, true)
            .subscribeOn(Schedulers.io())
            .subscribe { progress ->
                when (progress) {
                    is BackupRepository.Progress.Idle -> stop()

                    is BackupRepository.Progress.Running -> notification
                        .setProgress(progress.max, progress.count, progress.indeterminate)
                        .setContentText(progress.getLabel(this))
                        .let { notificationManager.notify(NOTIFICATION_ID, it.build()) }

                    else -> notification
                        .setProgress(0, 0, progress.indeterminate)
                        .setContentText(progress.getLabel(this))
                        .let { notificationManager.notify(NOTIFICATION_ID, it.build()) }
                }
            }

        // Start the restore
        Observable.just(intent)
            .map { i ->
                val folder = Uri.parse(i.getStringExtra("${baseContext.packageName}.$EXTRA_FOLDER_URI"))
                val folderName = i.getStringExtra("${baseContext.packageName}.$EXTRA_FOLDER_NAME").orEmpty()
                val categories = (i.getStringArrayExtra("${baseContext.packageName}.$EXTRA_CATEGORIES") ?: emptyArray())
                    .mapNotNull { name -> BackupCategory.values().firstOrNull { it.name == name } }
                    .toSet()
                note { "restore started: $categories" }
                Triple(folder, folderName, categories)
            }
            .subscribeOn(Schedulers.io())
            .subscribe({ (folder, folderName, categories) ->
                try {
                    backupRepo.performRestore(folder, folderName, categories)
                    note { "restore call returned" }
                } finally {
                    // Restoring from a .zip unpacks it into the cache first. Drop that copy however
                    // the restore ended — finished, cancelled or failed — instead of leaving a second
                    // copy of the whole backup on the device until the next restore overwrites it.
                    backupRepo.clearRestoreCache()
                }
            }, Timber::w)
    }

    /**
     * Android 15 stops waiting on a data sync after 6 hours, and the service has to stop then
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        note { "stopped by the system, out of time (service type $fgsType)" }
        stop()
    }

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

}