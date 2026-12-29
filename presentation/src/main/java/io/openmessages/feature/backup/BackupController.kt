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
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.children
import androidx.core.view.isVisible
import com.jakewharton.rxbinding4.view.clicks
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.base.BaseController
import io.openmessages.common.util.Colors
import io.openmessages.common.util.LauncherIconManager
import io.openmessages.common.util.extensions.getLabel
import io.openmessages.common.util.extensions.launchOrTell
import io.openmessages.common.util.extensions.setNegativeButton
import io.openmessages.common.util.extensions.setPositiveButton
import io.openmessages.common.util.extensions.setShowing
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.util.extensions.themeButtons
import io.openmessages.common.util.extensions.themeChoiceItems
import io.openmessages.common.widget.PreferenceView
import io.openmessages.common.widget.TextInputDialog
import io.openmessages.injection.appComponent
import io.openmessages.model.BackupCategory
import io.openmessages.model.BackupFolder
import io.openmessages.model.BackupItem
import io.openmessages.repository.BackupRepository
import io.openmessages.databinding.BackupControllerBinding
import io.openmessages.databinding.BackupListDialogBinding
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import javax.inject.Inject

class BackupController : BaseController<BackupControllerBinding, BackupView, BackupState, BackupPresenter>(), BackupView {

    @Inject override lateinit var presenter: BackupPresenter
    @Inject lateinit var colors: Colors
    @Inject lateinit var launcherIconManager: LauncherIconManager
    @Inject lateinit var navigator: Navigator

    private val restoreErrorConfirmSubject: Subject<Unit> = PublishSubject.create()
    private val restoreIncompleteConfirmSubject: Subject<Unit> = PublishSubject.create()

    private val iconChangeConfirmSubject: Subject<Unit> = PublishSubject.create()
    private val iconChangeDismissSubject: Subject<Unit> = PublishSubject.create()

    private val exactAlarmGrantSubject: Subject<Unit> = PublishSubject.create()
    private val exactAlarmSkipSubject: Subject<Unit> = PublishSubject.create()
    private val exactAlarmSettingsClosedSubject: Subject<Unit> = PublishSubject.create()

    private val stopRestoreConfirmSubject: Subject<Unit> = PublishSubject.create()
    private val stopRestoreCancelSubject: Subject<Unit> = PublishSubject.create()

    private val documentTreeSelectedSubject: Subject<Uri> = PublishSubject.create()
    private val restoreFolderSelectedSubject: Subject<Uri> = PublishSubject.create()
    private val restoreZipSelectedSubject: Subject<Uri> = PublishSubject.create()

    private val autoBackupFrequencySelectedSubject: Subject<Int> = PublishSubject.create()
    private val backupKeepSelectedSubject: Subject<Int> = PublishSubject.create()
    private val renameBackupSelectedSubject: Subject<Pair<BackupItem, String>> = PublishSubject.create()
    private val deleteBackupSelectedSubject: Subject<BackupItem> = PublishSubject.create()
    private val backupCategoriesSelectedSubject: Subject<Set<BackupCategory>> = PublishSubject.create()
    private val restoreSourceSelectedSubject: Subject<Pair<Uri, BackupFolder>> = PublishSubject.create()
    private val restoreCategoriesSelectedSubject: Subject<Triple<Uri, String, Set<BackupCategory>>> = PublishSubject.create()

    private val stopRestoreDialog = StateDialog {
        AlertDialog.Builder(activity!!)
                .setTitle(R.string.backup_restore_stop_title)
                .setMessage(R.string.backup_restore_stop_message)
                .setPositiveButton(R.string.button_stop, stopRestoreConfirmSubject)
                .setNegativeButton(R.string.button_cancel, stopRestoreCancelSubject)
                .setCancelable(false)
                .create()
                .themeButtons(colors.theme().theme)
    }

    private val iconChangeDialog = StateDialog {
        AlertDialog.Builder(activity!!)
                .setTitle(R.string.backup_icon_change_title)
                .setMessage(R.string.backup_icon_change_message)
                .setPositiveButton(R.string.icon_change_confirm, iconChangeConfirmSubject)
                .setNegativeButton(R.string.icon_change_later, iconChangeDismissSubject)
                .setCancelable(false)
                .create()
                .themeButtons(colors.theme().theme)
    }

    private val selectedBackupErrorDialog = StateDialog {
        AlertDialog.Builder(activity!!)
                .setTitle(R.string.backup_selected_backup_error_title)
                .setMessage(R.string.backup_selected_backup_error_message)
                .setPositiveButton(R.string.button_continue, restoreErrorConfirmSubject)
                .setCancelable(false)
                .create()
                .themeButtons(colors.theme().theme)
    }

    private var restoreIncompleteMessage: String? = null
    private val restoreIncompleteDialog = StateDialog {
        AlertDialog.Builder(activity!!)
                .setTitle(R.string.backup_restore_incomplete_title)
                .setMessage(restoreIncompleteMessage)
                .setPositiveButton(R.string.button_close, restoreIncompleteConfirmSubject)
                .setCancelable(false)
                .create()
                .themeButtons(colors.theme().theme)
    }

    private val exactAlarmDialog = StateDialog {
        AlertDialog.Builder(activity!!)
                .setTitle(R.string.backup_exact_alarm_title)
                .setMessage(R.string.backup_exact_alarm_message)
                .setPositiveButton(R.string.backup_exact_alarm_grant, exactAlarmGrantSubject)
                .setNegativeButton(R.string.backup_exact_alarm_skip, exactAlarmSkipSubject)
                .setCancelable(false)
                .create()
                .themeButtons(colors.theme().theme)
    }

    private lateinit var openDirectory: ActivityResultLauncher<Uri?>
    private lateinit var openRestoreDirectory: ActivityResultLauncher<Uri?>
    private lateinit var openRestoreZip: ActivityResultLauncher<Uri?>
    private lateinit var exactAlarmSettings: ActivityResultLauncher<Intent>

    private var backupManagerDialog: AlertDialog? = null
    private var backupsAdapter: BackupsAdapter? = null

    init {
        appComponent.inject(this)
    }

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup): BackupControllerBinding =
        BackupControllerBinding.inflate(inflater, container, false)

    override fun onContextAvailable(context: Context) {
        openDirectory = themedActivity!!
            .registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                uri?.let(documentTreeSelectedSubject::onNext) ?: note { "backup folder picker closed, none chosen" }
            }

        openRestoreDirectory = themedActivity!!
            .registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                uri?.let(restoreFolderSelectedSubject::onNext) ?: note { "restore folder picker closed, none chosen" }
            }

        openRestoreZip = themedActivity!!
            .registerForActivityResult(OpenBackupFile()) { uri ->
                uri?.let(restoreZipSelectedSubject::onNext) ?: note { "restore file picker closed, none chosen" }
            }

        // Fires when the user returns from the exact-alarm settings, so restore can start only then
        exactAlarmSettings = themedActivity!!
            .registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                exactAlarmSettingsClosedSubject.onNext(Unit)
            }
    }

    override fun onAttach(view: View) {
        super.onAttach(view)
        presenter.bindIntents(this)
        setTitle(R.string.backup_title)
        showBackButton(true)
    }

    override fun onViewCreated() {
        super.onViewCreated()

        binding.progressBar.setTint(colors.readableOnBackground(activity!!, colors.theme().theme))

        // Make the list titles bold
        binding.linearLayout.children
            .mapNotNull { it as? PreferenceView }
            .map { it.titleView }
            .forEach { it.setTypeface(it.typeface, Typeface.BOLD) }
    }

    override fun onDestroyView(view: View) {
        listOf(stopRestoreDialog, iconChangeDialog, selectedBackupErrorDialog, restoreIncompleteDialog, exactAlarmDialog)
                .forEach(StateDialog::release)
        backupManagerDialog?.dismiss()
        backupManagerDialog = null
        backupsAdapter = null
        super.onDestroyView(view)
    }

    override fun render(state: BackupState) {
        when {
            state.backupProgress.running -> {
                // A failed backup keeps the panel up for a few seconds, but says so plainly and drops
                // the progress bar rather than posing as a backup still in progress.
                val failed = state.backupProgress is BackupRepository.Progress.Failed
                binding.progressIcon.setImageResource(R.drawable.ic_file_upload_black_24dp)
                binding.progressTitle.setText(
                    if (failed) R.string.backup_failed_title else R.string.backup_backing_up)
                binding.progressSummary.text = state.backupProgress.getLabel(activity!!)
                binding.progressSummary.isVisible = binding.progressSummary.text.isNotEmpty()
                binding.progressCancel.isVisible = false
                val running = (state.backupProgress as? BackupRepository.Progress.Running)
                binding.progressBar.isVisible = !failed &&
                    (state.backupProgress.indeterminate || (running?.max ?: 0) > 0)
                binding.progressBar.isIndeterminate = state.backupProgress.indeterminate
                binding.progressBar.max = running?.max ?: 0
                binding.progressBar.progress = running?.count ?: 0
                binding.progress.isVisible = true
                binding.backup.isVisible = false
            }

            state.restoreProgress.running -> {
                binding.progressIcon.setImageResource(R.drawable.ic_file_download_black_24dp)
                binding.progressTitle.setText(R.string.backup_restoring)
                binding.progressSummary.text = state.restoreProgress.getLabel(activity!!)
                binding.progressSummary.isVisible = binding.progressSummary.text.isNotEmpty()
                binding.progressCancel.isVisible = true
                val running = (state.restoreProgress as? BackupRepository.Progress.Running)
                binding.progressBar.isVisible =
                    state.restoreProgress.indeterminate || (running?.max ?: 0) > 0
                binding.progressBar.isIndeterminate = state.restoreProgress.indeterminate
                binding.progressBar.max = running?.max ?: 0
                binding.progressBar.progress = running?.count ?: 0
                binding.progress.isVisible = true
                binding.backup.isVisible = false
            }

            else -> {
                binding.progress.isVisible = false
                binding.backup.isVisible = true
            }
        }

        if (state.backupLocation.isNotEmpty()) binding.location.summary = state.backupLocation

        binding.autoBackup.summary = autoBackupFrequencyLabel(state.autoBackupFrequency)

        binding.backupKeep.isVisible = state.autoBackupFrequency != Preferences.BACKUP_FREQUENCY_NEVER
        binding.backupKeep.summary = backupKeepLabel(state.backupKeep)

        binding.zip.checkbox?.setChecked(state.zipEnabled, false)

        selectedBackupErrorDialog.setShowing(state.showSelectedBackupError)

        restoreIncompleteMessage = state.restoreIncomplete?.let { (failed, total) ->
            activity!!.getString(R.string.backup_restore_incomplete_message, failed, total)
        }
        restoreIncompleteDialog.setShowing(state.restoreIncomplete != null)

        iconChangeDialog.setShowing(state.showIconChangeDialog)

        exactAlarmDialog.setShowing(state.showExactAlarmDialog)

        stopRestoreDialog.setShowing(state.showStopRestoreDialog)
    }

    override fun setBackupLocationClicks(): Observable<*> = binding.location.clicks()

    override fun autoBackupClicks(): Observable<*> = binding.autoBackup.clicks()

    override fun autoBackupFrequencySelected(): Observable<Int> = autoBackupFrequencySelectedSubject

    override fun backupKeepClicks(): Observable<*> = binding.backupKeep.clicks()

    override fun backupKeepSelected(): Observable<Int> = backupKeepSelectedSubject

    override fun zipClicks(): Observable<*> = binding.zip.clicks()

    override fun manageBackupsClicks(): Observable<*> = binding.manage.clicks()

    override fun renameBackupSelected(): Observable<Pair<BackupItem, String>> = renameBackupSelectedSubject

    override fun deleteBackupSelected(): Observable<BackupItem> = deleteBackupSelectedSubject

    override fun restoreClicks(): Observable<*> = binding.restore.clicks()

    override fun selectedBackupErrorClicks(): Observable<*> = restoreErrorConfirmSubject

    override fun restoreIncompleteClicks(): Observable<*> = restoreIncompleteConfirmSubject

    override fun requestDefaultSms() = navigator.showDefaultSmsDialog(activity!!)

    override fun iconChangeConfirmClicks(): Observable<*> = iconChangeConfirmSubject

    override fun iconChangeDismissClicks(): Observable<*> = iconChangeDismissSubject

    override fun applyIconAndClose(color: Int) {
        // Capture the activity now: commitIconForColor answers a moment later, once the launcher has
        // repainted, and the controller may already be detached by then.
        val host = activity ?: run {
            note { "launcher icon not applied, screen gone" }
            return
        }
        launcherIconManager.commitIconForColor(color) { host.finishAffinity() }
    }

    override fun exactAlarmGrantClicks(): Observable<*> = exactAlarmGrantSubject

    override fun exactAlarmSkipClicks(): Observable<*> = exactAlarmSkipSubject

    override fun exactAlarmSettingsClosed(): Observable<*> = exactAlarmSettingsClosedSubject

    override fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            exactAlarmSettings.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    .setData(Uri.parse("package:${activity!!.packageName}")))
        } else {
            // The dialog only appears on Android 12+, but stay safe: proceed straight to the restore
            exactAlarmSettingsClosedSubject.onNext(Unit)
        }
    }

    override fun stopRestoreClicks(): Observable<*> = binding.progressCancel.clicks()

    override fun stopRestoreConfirmed(): Observable<*> = stopRestoreConfirmSubject

    override fun stopRestoreCancel(): Observable<*> = stopRestoreCancelSubject

    override fun backupClicks(): Observable<*> = binding.backup.clicks()

    override fun documentTreeSelected(): Observable<Uri> = documentTreeSelectedSubject

    override fun restoreFolderSelected(): Observable<Uri> = restoreFolderSelectedSubject

    override fun restoreZipSelected(): Observable<Uri> = restoreZipSelectedSubject

    override fun backupCategoriesSelected(): Observable<Set<BackupCategory>> = backupCategoriesSelectedSubject

    override fun restoreSourceSelected(): Observable<Pair<Uri, BackupFolder>> = restoreSourceSelectedSubject

    override fun restoreCategoriesSelected(): Observable<Triple<Uri, String, Set<BackupCategory>>> =
        restoreCategoriesSelectedSubject

    override fun selectFolder(initialUri: Uri) {
        openDirectory.launchOrTell(activity!!, initialUri)
    }

    override fun selectRestoreFolder(initialUri: Uri) {
        openRestoreDirectory.launchOrTell(activity!!, initialUri)
    }

    override fun selectRestoreZip(initialUri: Uri) {
        openRestoreZip.launchOrTell(activity!!, initialUri)
    }

    override fun showRestoreSourceChoice(initialUri: Uri) {
        val labels = arrayOf(
                activity!!.getString(R.string.backup_restore_from_folder),
                activity!!.getString(R.string.backup_restore_from_zip))

        AlertDialog.Builder(activity!!)
                .setTitle(R.string.backup_restore_from_title)
                .setItems(labels) { _, which ->
                    when (which) {
                        0 -> selectRestoreFolder(initialUri)
                        else -> selectRestoreZip(initialUri)
                    }
                }
                .setNegativeButton(R.string.button_cancel, null)
                .create()
                .themeButtons(colors.theme().theme)
                .show()
    }

    override fun showBackupManager(backups: List<BackupItem>) {
        // Rename/delete re-emit the refreshed list; if the manager is already open, update it in place
        if (backupManagerDialog?.isShowing == true) {
            backupsAdapter?.data = backups
            return
        }

        val adapter = BackupsAdapter(::showRenameBackupDialog, ::showDeleteBackupConfirm)
        backupsAdapter = adapter

        val dialogBinding = BackupListDialogBinding.inflate(LayoutInflater.from(activity!!))
        dialogBinding.files.adapter = adapter
        adapter.emptyView = dialogBinding.empty
        adapter.data = backups

        backupManagerDialog = AlertDialog.Builder(activity!!)
                .setView(dialogBinding.root)
                .setNegativeButton(R.string.button_close, null)
                .create()
                .themeButtons(colors.theme().theme)
                .also { it.show() }
    }

    private fun showRenameBackupDialog(item: BackupItem) {
        TextInputDialog(activity!!, colors, colors.theme().theme,
                activity!!.getString(R.string.backup_manage_rename), clearable = false) { name ->
            name.trim().takeIf { it.isNotEmpty() }?.let { renameBackupSelectedSubject.onNext(item to it) }
        }
                .setText(item.name)
                .show()
    }

    private fun showDeleteBackupConfirm(item: BackupItem) {
        AlertDialog.Builder(activity!!)
                .setTitle(R.string.backup_manage_delete)
                .setMessage(activity!!.getString(R.string.backup_manage_delete_confirm, item.name))
                .setPositiveButton(R.string.button_delete) { _, _ -> deleteBackupSelectedSubject.onNext(item) }
                .setNegativeButton(R.string.button_cancel, null)
                .create()
                .themeButtons(colors.theme().theme)
                .show()
    }

    override fun showAutoBackupFrequencyPicker(current: Int) {
        showNumberPicker(
                title = R.string.backup_auto_title,
                presets = listOf(
                        Preferences.BACKUP_FREQUENCY_NEVER,
                        Preferences.BACKUP_FREQUENCY_DAILY,
                        Preferences.BACKUP_FREQUENCY_WEEKLY),
                label = ::autoBackupFrequencyLabel,
                current = current,
                customTitle = R.string.backup_auto_custom_title,
                customHint = R.string.backup_auto_custom_hint,
                selected = autoBackupFrequencySelectedSubject)
    }

    override fun showBackupKeepPicker(current: Int) {
        showNumberPicker(
                title = R.string.backup_keep_title,
                presets = listOf(3, 5, 10, Preferences.BACKUP_KEEP_ALL),
                label = ::backupKeepLabel,
                current = current,
                customTitle = R.string.backup_keep_title,
                customHint = R.string.backup_keep_hint,
                selected = backupKeepSelectedSubject)
    }

    /** Lets the user pick a number among [presets], or type any other from 1 to 365 */
    private fun showNumberPicker(
        @StringRes title: Int,
        presets: List<Int>,
        label: (Int) -> String,
        current: Int,
        @StringRes customTitle: Int,
        @StringRes customHint: Int,
        selected: Subject<Int>
    ) {
        val labels = presets.map(label) + activity!!.getString(R.string.backup_auto_custom)
        // "Custom" comes last, and is the one ticked for a number that isn't among the presets
        val checked = presets.indexOf(current).takeIf { it >= 0 } ?: presets.size

        AlertDialog.Builder(activity!!)
                .setTitle(title)
                .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                    dialog.dismiss()
                    presets.getOrNull(which)?.let(selected::onNext)
                            ?: showCustomNumberDialog(customTitle, customHint, current, selected)
                }
                .setNegativeButton(R.string.button_cancel, null)
                .create()
                .themeButtons(colors.theme().theme)
                .also { dialog ->
                    dialog.show()
                    dialog.themeChoiceItems(colors.theme().theme)
                }
    }

    private fun showCustomNumberDialog(
        @StringRes title: Int,
        @StringRes hint: Int,
        current: Int,
        selected: Subject<Int>
    ) {
        TextInputDialog(activity!!, colors, colors.theme().theme,
                activity!!.getString(title), clearable = false) { text ->
            text.toIntOrNull()?.coerceIn(1, 365)?.let(selected::onNext)
        }
                .setInput(InputType.TYPE_CLASS_NUMBER, hint)
                .setText(current.takeIf { it > 1 }?.toString().orEmpty())
                .show()
    }

    override fun showBackupCategoryPicker() {
        val categories = BackupCategory.values()
        val labels = categories.map { activity!!.getString(categoryLabel(it)) }.toTypedArray()
        val checked = BooleanArray(categories.size) { true }

        AlertDialog.Builder(activity!!)
                .setTitle(R.string.backup_categories_title)
                .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
                .setPositiveButton(R.string.backup_now) { _, _ ->
                    val selected = categories.filterIndexed { index, _ -> checked[index] }.toSet()
                    if (selected.isNotEmpty()) backupCategoriesSelectedSubject.onNext(selected)
                }
                .setNegativeButton(R.string.button_cancel, null)
                .create()
                .themeButtons(colors.theme().theme)
                .also { dialog ->
                    dialog.show()
                    dialog.themeChoiceItems(colors.theme().theme)
                }
    }

    override fun showRestoreSourcePicker(folder: Uri, backups: List<BackupFolder>, labels: List<String>) {
        if (backups.isEmpty()) return

        AlertDialog.Builder(activity!!)
                .setTitle(R.string.backup_restore_source_title)
                .setItems(labels.toTypedArray()) { _, which ->
                    restoreSourceSelectedSubject.onNext(folder to backups[which])
                }
                .setNegativeButton(R.string.button_cancel, null)
                .create()
                .themeButtons(colors.theme().theme)
                .show()
    }

    override fun showRestoreCategoryPicker(folder: Uri, folderName: String, available: Set<BackupCategory>, dateLabel: String) {
        val categories = BackupCategory.values().filter { it in available }
        if (categories.isEmpty()) {
            note { "nothing to restore: the backup holds no known category" }
            return
        }

        val labels = categories.map { activity!!.getString(categoryLabel(it)) }.toTypedArray()
        val checked = BooleanArray(categories.size) { true }

        AlertDialog.Builder(activity!!)
                .setTitle(activity!!.getString(R.string.backup_restore_categories_title, dateLabel))
                .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
                .setPositiveButton(R.string.backup_restore_title) { _, _ ->
                    val selected = categories.filterIndexed { index, _ -> checked[index] }.toSet()
                    if (selected.isNotEmpty()) restoreCategoriesSelectedSubject.onNext(Triple(folder, folderName, selected))
                }
                .setNegativeButton(R.string.button_cancel, null)
                .create()
                .themeButtons(colors.theme().theme)
                .also { dialog ->
                    dialog.show()
                    dialog.themeChoiceItems(colors.theme().theme)
                }
    }

    /** Maps an automatic-backup interval (in days) to its localized summary label. */
    private fun autoBackupFrequencyLabel(days: Int): String = when (days) {
        Preferences.BACKUP_FREQUENCY_NEVER -> activity!!.getString(R.string.backup_auto_never)
        Preferences.BACKUP_FREQUENCY_DAILY -> activity!!.getString(R.string.backup_auto_daily)
        Preferences.BACKUP_FREQUENCY_WEEKLY -> activity!!.getString(R.string.backup_auto_weekly)
        else -> activity!!.resources.getQuantityString(R.plurals.backup_auto_every_days, days, days)
    }

    /** Maps the number of automatic backups to keep to its localized label. */
    private fun backupKeepLabel(count: Int): String = when (count) {
        Preferences.BACKUP_KEEP_ALL -> activity!!.getString(R.string.backup_keep_all)
        else -> activity!!.resources.getQuantityString(R.plurals.backup_keep_latest, count, count)
    }

    /** Maps each backup category to its localized checkbox label. */
    private fun categoryLabel(category: BackupCategory): Int = when (category) {
        BackupCategory.MESSAGES -> R.string.backup_category_messages
        BackupCategory.SETTINGS -> R.string.backup_category_settings
        BackupCategory.BLOCKING -> R.string.backup_category_blocking
        BackupCategory.CONVERSATIONS -> R.string.backup_category_conversations
        BackupCategory.SCHEDULED -> R.string.backup_category_scheduled
    }

    /**
     * A dialog shown for as long as the state asks for it. The controller outlives the activity when
     * the phone is turned, which a dialog can't, so it is let go of with the view and built again.
     */
    private class StateDialog(private val build: () -> AlertDialog) {
        private var dialog: AlertDialog? = null

        fun setShowing(show: Boolean) {
            if (show && dialog == null) dialog = build()
            dialog?.setShowing(show)
            if (!show) dialog = null
        }

        fun release() = setShowing(false)
    }

    /**
     * Picks one backup file, starting from the given folder. Any file is accepted: third-party file
     * managers report .zip under inconsistent MIME types, so the archive is validated when read.
     */
    private class OpenBackupFile : ActivityResultContract<Uri?, Uri?>() {
        private val openDocument = ActivityResultContracts.OpenDocument()

        override fun createIntent(context: Context, input: Uri?): Intent =
            openDocument.createIntent(context, arrayOf("*/*"))
                .putExtra(DocumentsContract.EXTRA_INITIAL_URI, input)

        override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
            openDocument.parseResult(resultCode, intent)
    }

}
