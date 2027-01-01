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
package io.openmessages.common

import android.app.Application
import androidx.emoji2.bundled.BundledEmojiCompatConfig
import androidx.emoji2.text.EmojiCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import dagger.android.AndroidInjector
import dagger.android.DispatchingAndroidInjector
import dagger.android.HasAndroidInjector
import io.openmessages.R
import io.openmessages.common.glass.isGlassPossible
import io.openmessages.common.journal.Journal
import io.openmessages.common.hidden.HiddenAccess
import io.openmessages.common.util.FileLoggingTree
import io.openmessages.injection.AppComponentManager
import io.openmessages.injection.appComponent
import io.openmessages.interactor.MarkFailed
import io.openmessages.interactor.SpeakThreads
import io.openmessages.interactor.SyncContacts
import io.openmessages.interactor.UpdateScheduledMessageAlarms
import io.openmessages.manager.PermissionManager
import io.openmessages.migration.AppMigration
import io.openmessages.repository.MessageRepository
import io.openmessages.repository.SyncRepository
import io.openmessages.service.AutoDeleteService
import io.openmessages.util.NightModeManager
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.openmessages.worker.AutoBackupWorker
import io.openmessages.worker.HousekeepingWorker
import io.openmessages.worker.PhishingListWorker
import io.openmessages.worker.RetryMmsDownloadWorker
import io.openmessages.worker.TakeInMessageWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import rxdogtag2.RxDogTag
import rxdogtag2.autodispose2.AutoDisposeConfigurer
import timber.log.Timber
import javax.inject.Inject

class OpenMessagesApplication : Application(), HasAndroidInjector {

    @Inject lateinit var appMigration: AppMigration

    @Inject lateinit var androidInjector: DispatchingAndroidInjector<Any>
    @Inject lateinit var fileLoggingTree: FileLoggingTree
    @Inject lateinit var hiddenAccess: HiddenAccess
    @Inject lateinit var markFailed: MarkFailed
    @Inject lateinit var messageRepository: MessageRepository
    @Inject lateinit var nightModeManager: NightModeManager
    @Inject lateinit var permissionManager: PermissionManager
    @Inject lateinit var prefs: Preferences
    @Inject lateinit var syncContacts: SyncContacts
    @Inject lateinit var syncRepository: SyncRepository
    @Inject lateinit var updateScheduledMessageAlarms: UpdateScheduledMessageAlarms
    @Inject lateinit var workerFactory: WorkerFactory

    override fun onCreate() {
        super.onCreate()

        // set translated "no messages" string for speakThreads interactor
        SpeakThreads.setNoMessagesString(getString(R.string.speak_no_messages))

        AppComponentManager.init(this)
        appComponent.inject(this)

        appMigration.performMigration()

        nightModeManager.updateCurrentTheme()

        // configure timber logging
        Timber.plant(Timber.DebugTree(), fileLoggingTree)
        Journal.start(this)
        note {
            "app process started, glass effect possible=$isGlassPossible, on=${prefs.glassEffect.get()}"
        }

        // configure emoji compatibility with bundled package
        // (bundled library works with no play-services/gsm os versions)
        EmojiCompat.init(BundledEmojiCompatConfig(this, Dispatchers.IO.asExecutor())
            .registerInitCallback(object: EmojiCompat.InitCallback() {
                override fun onInitialized() {
                    super.onInitialized()
                    note { "bundled emojicompat initialized" }
                }

                override fun onFailed(throwable: Throwable?) {
                    super.onFailed(throwable)
                    Timber.e("bundled emojicompat initialization failed")
                }
            })
        )

        // rxdogtag provides 'look-back' for exceptions in rxjava 'chains'
        RxDogTag.builder()
                .configureWith(AutoDisposeConfigurer::configure)
                .install()

        // init work manager with custom factory supporting dagger/injection capability
        WorkManager.initialize(
            this,
            Configuration.Builder()
                .setWorkerFactory(workerFactory)
                .setWorkerExecutionExceptionHandler { failure ->
                    Timber.e(failure.throwable, "${failure.workerClassName.substringAfterLast('.')} stopped short")
                }
                .build()
        )

        // What an earlier run was stopped in the middle of, or left by the app that had the messages
        // before this one: a received message not shown yet, an MMS waiting to be downloaded
        Dispatchers.IO.asExecutor().execute {
            if (permissionManager.isDefaultSms()) {
                takeInMissedMessages()
                RetryMmsDownloadWorker.scheduleWaiting(this)
                // Android forgets the alarms of an app stopped from its settings or by the phone itself
                updateScheduledMessageAlarms.execute(Unit)
                messageRepository.getInterruptedSends().forEach { messageId ->
                    note { "message $messageId was never reported on: marked as failed, to be sent again" }
                    markFailed.execute(MarkFailed.Params(messageId, 0))
                }
            } else {
                note { "waiting messages not looked for: not the default SMS app" }
            }
        }

        // register, or re-register, housekeeping work manager
        HousekeepingWorker.register(applicationContext)

        // The automatic backup and deletion and the refresh of the phishing list follow their settings,
        // whether picked on their screen or brought back by restoring a backup's settings
        prefs.backupFrequency.asObservable()
            .subscribe { frequency -> AutoBackupWorker.register(applicationContext, frequency) }
        prefs.autoDelete.asObservable()
            .subscribe { days ->
                if (days > 0) AutoDeleteService.scheduleJob(applicationContext)
                else AutoDeleteService.cancelJob(applicationContext)
            }
        prefs.blockSourcePhishing.asObservable()
            .subscribe { enabled ->
                if (enabled) PhishingListWorker.register(applicationContext)
                else PhishingListWorker.cancel(applicationContext)
            }

        ProcessLifecycleOwner.get().lifecycle.addObserver(hiddenAccess)

        // A contact edited while the app was away shows as soon as the app is back, whatever
        // screen it comes back to, rather than once Android reports the change, which can come
        // seconds later. Nothing is read again when no contact changed.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                if (permissionManager.hasContacts()) syncContacts.execute(Unit)
            }
        })
    }

    /** Before a first sync, every message is still to be read, and the sync is what does it */
    private fun takeInMissedMessages() {
        if (!syncRepository.hasSyncedMessages()) return
        try {
            val missed = messageRepository.getNotTakenIn()
            note { "${missed.size} received messages missing from the app" }
            missed.forEach { uri -> TakeInMessageWorker.start(this, uri) }
        } catch (e: RuntimeException) {
            Timber.w(e, "could not look for the received messages missing from the app")
        }
    }

    override fun androidInjector(): AndroidInjector<Any> = androidInjector

}