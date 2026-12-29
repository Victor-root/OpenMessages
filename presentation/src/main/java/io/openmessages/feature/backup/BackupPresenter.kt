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

import android.content.Context
import android.net.Uri
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import io.openmessages.R
import io.openmessages.common.base.BasePresenter
import io.openmessages.common.util.DateFormatter
import io.openmessages.common.util.LauncherIconManager
import io.openmessages.common.util.extensions.makeToast
import io.openmessages.interactor.PerformBackup
import io.openmessages.manager.PermissionManager
import io.openmessages.model.BackupCategory
import io.openmessages.model.BackupFolder
import io.openmessages.model.BackupItem
import io.openmessages.repository.BackupRepository
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.openmessages.util.noteFailure
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.schedulers.Schedulers
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class BackupPresenter @Inject constructor(
    private val backupRepo: BackupRepository,
    private val context: Context,
    private val dateFormatter: DateFormatter,
    private val launcherIconManager: LauncherIconManager,
    private val performBackup: PerformBackup,
    private val permissionManager: PermissionManager,
    private val prefs: Preferences
) : BasePresenter<BackupView, BackupState>(BackupState()) {

    /** Restore parameters held while we ask the user to grant the exact-alarm permission. */
    private var pendingRestore: Triple<Uri, String, Set<BackupCategory>>? = null

    init {
        disposables += backupRepo.getBackupProgress()
                .sample(16, TimeUnit.MILLISECONDS)
                .distinctUntilChanged()
                .subscribe { progress -> newState { copy(backupProgress = progress) } }

        disposables += backupRepo.getRestoreProgress()
                .sample(16, TimeUnit.MILLISECONDS)
                .distinctUntilChanged()
                .subscribe { progress -> newState { copy(restoreProgress = progress) } }

        disposables += backupRepo.getRestoreProgress()
                .ofType(BackupRepository.Progress.Finished::class.java)
                .filter { progress -> progress.failed > 0 }
                .subscribe { progress ->
                    note { "restore incomplete: ${progress.failed} of ${progress.total} not restored" }
                    newState { copy(restoreIncomplete = progress.failed to progress.total) }
                }

        // Once a restore is done, the settings it brought back may ask for a launcher icon this install
        // isn't showing. Offer to apply it here, where an activity is available to close the app; the
        // restore itself runs in a service and could not do it.
        disposables += backupRepo.getRestoreProgress()
                .filter { progress -> progress is BackupRepository.Progress.Finished }
                .filter { launcherIconManager.isIconChangeNeeded(launcherIconManager.desiredColor()) }
                .subscribe {
                    note { "restored settings ask for another launcher icon, offering it" }
                    newState { copy(showIconChangeDialog = true) }
                }

        disposables += prefs.backupFrequency.asObservable()
                .subscribe { frequency -> newState { copy(autoBackupFrequency = frequency) } }

        disposables += prefs.backupKeep.asObservable()
                .subscribe { keep -> newState { copy(backupKeep = keep) } }

        disposables += prefs.backupZip.asObservable()
                .subscribe { enabled -> newState { copy(zipEnabled = enabled) } }

        newState { copy(backupLocation = backupRepo.getBackupLocationLabel()) }
    }

    override fun bindIntents(view: BackupView) {
        super.bindIntents(view)

        // Optional: let the user pick a custom destination folder instead of the default
        view.setBackupLocationClicks()
                .observeOn(AndroidSchedulers.mainThread())
                .autoDispose(view.scope())
                .subscribe { view.selectFolder(backupRepo.getBackupPathUriForPicker()) }

        // Automatic backup: pick how often a full backup should run on its own
        view.autoBackupClicks()
                .autoDispose(view.scope())
                .subscribe { view.showAutoBackupFrequencyPicker(prefs.backupFrequency.get()) }

        view.autoBackupFrequencySelected()
                .autoDispose(view.scope())
                .subscribe(prefs.backupFrequency::set)

        view.backupKeepClicks()
                .autoDispose(view.scope())
                .subscribe { view.showBackupKeepPicker(prefs.backupKeep.get()) }

        view.backupKeepSelected()
                .autoDispose(view.scope())
                .subscribe(prefs.backupKeep::set)

        // Toggle whether backups are written as a single .zip archive
        view.zipClicks()
                .autoDispose(view.scope())
                .subscribe { prefs.backupZip.set(!prefs.backupZip.get()) }

        // Manage backups: list the existing ones so the user can rename or delete them
        view.manageBackupsClicks()
                .observeOn(Schedulers.io())
                .map { backupRepo.getManagedBackups() }
                .observeOn(AndroidSchedulers.mainThread())
                .autoDispose(view.scope())
                .subscribe { backups ->
                    note { "backup manager: ${backups.size} backups" }
                    view.showBackupManager(backups)
                }

        view.renameBackupSelected()
                .observeOn(Schedulers.io())
                .map { (item, newName) ->
                    backupRepo.renameBackup(item, newName) to backupRepo.getManagedBackups()
                }
                .observeOn(AndroidSchedulers.mainThread())
                .autoDispose(view.scope())
                .subscribe { (ok, backups) ->
                    note { "backup renamed=$ok, ${backups.size} backups listed" }
                    if (!ok) context.makeToast(R.string.backup_manage_error)
                    view.showBackupManager(backups)
                }

        view.deleteBackupSelected()
                .observeOn(Schedulers.io())
                .map { item -> backupRepo.deleteBackup(item) to backupRepo.getManagedBackups() }
                .observeOn(AndroidSchedulers.mainThread())
                .autoDispose(view.scope())
                .subscribe { (ok, backups) ->
                    note { "backup deleted=$ok, ${backups.size} backups left" }
                    if (!ok) context.makeToast(R.string.backup_manage_error)
                    view.showBackupManager(backups)
                }

        // Backup writes automatically (no folder to pick), so go straight to the category picker
        view.backupClicks()
                .autoDispose(view.scope())
                .subscribe { view.showBackupCategoryPicker() }

        view.backupCategoriesSelected()
                .autoDispose(view.scope())
                .subscribe { categories ->
                    note { "backup asked: $categories" }
                    performBackup.execute(categories)
                }

        // Restore: refused while a backup or a restore is running, then pick the backup folder
        view.restoreClicks()
                .filter {
                    permissionManager.isDefaultSms().also {
                        if (!it) {
                            note { "restore refused: not the default SMS app" }
                            view.requestDefaultSms()
                        }
                    }
                }
                .withLatestFrom(
                        backupRepo.getBackupProgress(),
                        backupRepo.getRestoreProgress())
                { _, backupProgress, restoreProgress ->
                    note {
                        "restore asked, backup running=${backupProgress.running}, " +
                                "restore running=${restoreProgress.running}"
                    }
                    when {
                        backupProgress.running -> context.makeToast(R.string.backup_restore_error_backup)
                        restoreProgress.running -> context.makeToast(R.string.backup_restore_error_restore)
                        else -> view.showRestoreSourceChoice(backupRepo.getBackupPathUriForPicker())
                    }
                }
                .autoDispose(view.scope())
                .subscribe()

        // A folder was picked: list the backup sets it holds off the main thread
        view.restoreFolderSelected()
                .observeOn(Schedulers.io())
                .map { uri -> uri to backupRepo.listBackups(uri) }
                .observeOn(AndroidSchedulers.mainThread())
                .autoDispose(view.scope())
                .subscribe({ (uri, backups) -> onBackupsListed(view, uri, backups) },
                        { error ->
                            noteFailure(error) { "listing the backups of the picked folder" }
                            newState { copy(showSelectedBackupError = true) }
                        })

        // A .zip was picked: extract it to a temp folder, then treat it exactly like a picked folder
        view.restoreZipSelected()
                .observeOn(Schedulers.io())
                .map { zipUri ->
                    val folder = backupRepo.importZip(zipUri)
                    folder to (folder?.let { backupRepo.listBackups(it) } ?: emptyList())
                }
                .observeOn(AndroidSchedulers.mainThread())
                .autoDispose(view.scope())
                .subscribe({ (folder, backups) ->
                    if (folder == null) {
                        note { "picked .zip could not be extracted" }
                        newState { copy(showSelectedBackupError = true) }
                    } else onBackupsListed(view, folder, backups)
                }, { error ->
                    noteFailure(error) { "reading the picked .zip" }
                    newState { copy(showSelectedBackupError = true) }
                })

        // Several backups in the folder: the user picked which one to restore from
        view.restoreSourceSelected()
                .autoDispose(view.scope())
                .subscribe { (uri, backup) ->
                    view.showRestoreCategoryPicker(uri, backup.folderName, backup.categories,
                            dateFormatter.getDetailedTimestamp(backup.date))
                }

        view.restoreCategoriesSelected()
                .autoDispose(view.scope())
                .subscribe { (folder, folderName, categories) ->
                    // Scheduled messages need the exact-alarm permission to fire on time; ask for it first
                    if (BackupCategory.SCHEDULED in categories && !permissionManager.hasExactAlarms()) {
                        note { "restore held back: exact alarms not allowed, asking" }
                        pendingRestore = Triple(folder, folderName, categories)
                        newState { copy(showExactAlarmDialog = true) }
                    } else {
                        RestoreBackupService.start(context, folder, folderName, categories)
                    }
                }

        // "Grant": open the exact-alarm settings and only start the restore once the user comes back,
        // so the alarms are already in place. "Skip": run the restore now with the inexact-alarm fallback.
        view.exactAlarmGrantClicks()
                .doOnNext { newState { copy(showExactAlarmDialog = false) } }
                .autoDispose(view.scope())
                .subscribe { view.openExactAlarmSettings() }

        view.exactAlarmSettingsClosed()
                .autoDispose(view.scope())
                .subscribe { startPendingRestore() }

        view.exactAlarmSkipClicks()
                .doOnNext { newState { copy(showExactAlarmDialog = false) } }
                .autoDispose(view.scope())
                .subscribe { startPendingRestore() }

        view.selectedBackupErrorClicks()
                .autoDispose(view.scope())
                .subscribe { newState { copy(showSelectedBackupError = false) } }

        view.restoreIncompleteClicks()
                .autoDispose(view.scope())
                .subscribe { newState { copy(restoreIncomplete = null) } }

        // A restore brings back the icon colour the user had, but it cannot enable the matching
        // launcher alias by itself: that swap has to close the app, so it is offered here once the
        // restore is done rather than done behind the user's back.
        view.iconChangeConfirmClicks()
                .doOnNext { newState { copy(showIconChangeDialog = false) } }
                .autoDispose(view.scope())
                .subscribe { view.applyIconAndClose(launcherIconManager.desiredColor()) }

        view.iconChangeDismissClicks()
                .autoDispose(view.scope())
                .subscribe { newState { copy(showIconChangeDialog = false) } }

        view.stopRestoreClicks()
                .autoDispose(view.scope())
                .subscribe { newState { copy(showStopRestoreDialog = true) } }

        view.stopRestoreConfirmed()
                .doOnNext { newState { copy(showStopRestoreDialog = false) } }
                .autoDispose(view.scope())
                .subscribe {
                    note { "restore stop asked" }
                    backupRepo.stopRestore()
                }

        view.stopRestoreCancel()
                .autoDispose(view.scope())
                .subscribe { newState { copy(showStopRestoreDialog = false) } }

        // The user picked a custom destination folder: persist it and refresh the shown location
        view.documentTreeSelected()
                .autoDispose(view.scope())
                .subscribe { uri ->
                    note { "backup folder changed" }
                    backupRepo.persistBackupDirectory(uri)
                    newState { copy(backupLocation = backupRepo.getBackupLocationLabel()) }
                }
    }

    /** Shows the right picker for the backup sets found in a source folder (or extracted .zip). */
    private fun onBackupsListed(view: BackupView, uri: Uri, backups: List<BackupFolder>) {
        note { "restore source holds ${backups.size} backups" }
        when {
            backups.isEmpty() -> newState { copy(showSelectedBackupError = true) }
            backups.size == 1 -> backups.first().let { backup ->
                view.showRestoreCategoryPicker(uri, backup.folderName, backup.categories,
                        dateFormatter.getDetailedTimestamp(backup.date))
            }
            else -> view.showRestoreSourcePicker(uri, backups,
                    backups.map { dateFormatter.getDetailedTimestamp(it.date) })
        }
    }

    /** Kicks off the restore held back while the exact-alarm dialog was showing. */
    private fun startPendingRestore() {
        pendingRestore?.let { (folder, folderName, categories) ->
            RestoreBackupService.start(context, folder, folderName, categories)
        }
        pendingRestore = null
    }

}
