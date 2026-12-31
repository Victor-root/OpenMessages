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
package io.openmessages.feature.settings

import android.animation.ObjectAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.allViews
import androidx.core.view.isVisible
import com.bluelinelabs.conductor.RouterTransaction
import com.jakewharton.rxbinding4.view.clicks
import com.jakewharton.rxbinding4.view.longClicks
import io.openmessages.BuildConfig
import io.openmessages.R
import io.openmessages.common.MenuItem
import io.openmessages.common.ScreenChangeHandler
import io.openmessages.common.MenuDialog
import io.openmessages.common.base.BaseController
import io.openmessages.common.glass.isGlassPossible
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.animateLayoutChanges
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.util.extensions.setVisible
import io.openmessages.common.util.sendSoundAudioAttributes
import io.openmessages.common.util.sendSoundRes
import io.openmessages.common.widget.PreferenceView
import io.openmessages.common.widget.TextInputDialog
import io.openmessages.common.widget.TimeDialog
import io.openmessages.databinding.SendSoundVolumeBinding
import io.openmessages.databinding.SettingsControllerBinding
import io.openmessages.feature.settings.about.AboutController
import io.openmessages.feature.settings.swipe.SwipeActionsController
import io.openmessages.injection.appComponent
import io.openmessages.repository.SyncRepository
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import java.util.Locale
import javax.inject.Inject

class SettingsController : BaseController<SettingsControllerBinding, SettingsView, SettingsState, SettingsPresenter>(), SettingsView {

    override fun inflateBinding(inflater: LayoutInflater, container: ViewGroup): SettingsControllerBinding =
        SettingsControllerBinding.inflate(inflater, container, false)

    @Inject lateinit var context: Context
    @Inject lateinit var colors: Colors
    @Inject lateinit var nightModeDialog: MenuDialog
    @Inject lateinit var textSizeDialog: MenuDialog
    @Inject lateinit var sendingSimDialog: MenuDialog
    @Inject lateinit var sendDelayDialog: MenuDialog
    @Inject lateinit var sendSoundDialog: MenuDialog
    @Inject lateinit var headerQuickActionDialog: MenuDialog
    @Inject lateinit var mmsSizeDialog: MenuDialog
    @Inject lateinit var messageLinkHandlingDialog: MenuDialog

    @Inject override lateinit var presenter: SettingsPresenter

    private val sendSoundVolumeBinding: SendSoundVolumeBinding by lazy {
        SendSoundVolumeBinding.inflate(LayoutInflater.from(activity!!))
    }

    private val startTimeSelectedSubject: Subject<Pair<Int, Int>> = PublishSubject.create()
    private val endTimeSelectedSubject: Subject<Pair<Int, Int>> = PublishSubject.create()
    private val signatureSubject: Subject<String> = PublishSubject.create()
    private val glassColorSubject: Subject<Int> = PublishSubject.create()
    private val sendSoundVolumeSubject: Subject<Int> = PublishSubject.create()
    private val sendSoundVolumeCommittedSubject: Subject<Int> = PublishSubject.create()

    private val progressAnimator by lazy { ObjectAnimator.ofInt(binding.syncingProgress, "progress", 0, 0) }

    init {
        appComponent.inject(this)
        retainViewMode = RetainViewMode.RETAIN_DETACH
    }

    override fun onViewCreated() {
        binding.preferences.postDelayed({ binding.preferences.animateLayoutChanges = true }, 100)

        when (Build.VERSION.SDK_INT >= 29) {
            true -> nightModeDialog.adapter.setData(R.array.night_modes)
            false -> nightModeDialog.adapter.data = context.resources.getStringArray(R.array.night_modes)
                    .mapIndexed { index, title -> MenuItem(title, index) }
                    .drop(1)
        }
        // The sync bar takes colorAccent otherwise, which is the static brand violet.
        val accent = colors.readableOnBackground(activity!!, colors.theme().theme)
        binding.syncingProgress.setTint(accent)

        textSizeDialog.adapter.setData(R.array.text_sizes)
        sendDelayDialog.adapter.setData(R.array.delayed_sending_labels)
        sendSoundDialog.adapter.setData(R.array.send_sound_labels, R.array.send_sound_ids)
        sendSoundDialog.confirmWithButtons = true
        sendSoundDialog.setTitle(R.string.settings_send_sound_title)
        sendSoundDialog.extraView = sendSoundVolumeBinding.root
        sendSoundVolumeBinding.volume.apply {
            val themeColor = ColorStateList.valueOf(accent)
            progressTintList = themeColor
            thumbTintList = themeColor
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) sendSoundVolumeSubject.onNext(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) { /* nothing */ }
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    sendSoundVolumeCommittedSubject.onNext(seekBar?.progress ?: return)
                }
            })
        }
        binding.glassColorBar.apply {
            max = Preferences.GLASS_COLOR_MAX
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) glassColorSubject.onNext(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        headerQuickActionDialog.adapter.setData(R.array.header_quick_action_labels)
        mmsSizeDialog.adapter.setData(R.array.mms_sizes, R.array.mms_sizes_ids)
        messageLinkHandlingDialog.adapter.setData(R.array.messageLinkHandlings, R.array.messageLinkHandling_ids)

        binding.about.summary = context.getString(R.string.settings_version, BuildConfig.VERSION_NAME)
    }

    override fun onAttach(view: View) {
        super.onAttach(view)
        // Treat the first render after each (re)attach as a silent population, so the switches don't
        // replay their slide — notably after the activity is recreated for a theme change such as
        // toggling pure-black mode. bindIntents() emits state synchronously, so reset before it.
        switchesPopulated = false
        presenter.bindIntents(this)
        setTitle(R.string.title_settings)
        showBackButton(true)
    }

    override fun preferenceClicks(): Observable<PreferenceView> = binding.preferences.allViews
            .filterIsInstance<PreferenceView>()
            // Set with the slider under it, a tap does nothing
            .filter { preference -> preference.id != R.id.glassColor }
            .toList()
            .map { preference -> preference.clicks().map { preference } }
            .let { preferences -> Observable.merge(preferences) }

    override fun aboutLongClicks(): Observable<*> = binding.about.longClicks()

    override fun nightModeSelected(): Observable<Int> = nightModeDialog.adapter.menuItemClicks

    override fun nightStartSelected(): Observable<Pair<Int, Int>> = startTimeSelectedSubject

    override fun nightEndSelected(): Observable<Pair<Int, Int>> = endTimeSelectedSubject

    override fun glassColorSelected(): Observable<Int> = glassColorSubject

    override fun textSizeSelected(): Observable<Int> = textSizeDialog.adapter.menuItemClicks

    override fun sendingSimSelected(): Observable<Int> = sendingSimDialog.adapter.menuItemClicks

    override fun sendDelaySelected(): Observable<Int> = sendDelayDialog.adapter.menuItemClicks

    override fun headerQuickActionSelected(): Observable<Int> = headerQuickActionDialog.adapter.menuItemClicks

    override fun sendSoundSelected(): Observable<Int> = sendSoundDialog.adapter.menuItemClicks

    override fun sendSoundConfirmed(): Observable<Int> = sendSoundDialog.confirmClicks

    override fun sendSoundVolumeChanged(): Observable<Int> = sendSoundVolumeSubject

    override fun sendSoundVolumeCommitted(): Observable<Int> = sendSoundVolumeCommittedSubject

    override fun signatureChanged(): Observable<String> = signatureSubject

    override fun mmsSizeSelected(): Observable<Int> = mmsSizeDialog.adapter.menuItemClicks

    override fun messageLinkHandlingSelected(): Observable<Int> = messageLinkHandlingDialog.adapter.menuItemClicks

    // Becomes true after the switches have been populated once, so only later renders animate.
    private var switchesPopulated = false

    override fun render(state: SettingsState) {
        // The first render (including the one when the activity is recreated for a theme change,
        // e.g. toggling pure-black mode) populates the switches without animating, so they appear
        // already in position instead of replaying their on/off slide. Later renders animate, so a
        // genuine user toggle still slides.
        val animate = switchesPopulated

        binding.theme.findViewById<View>(R.id.themePreview)?.setBackgroundTint(state.theme)
        binding.night.summary = state.nightModeSummary
        nightModeDialog.adapter.selectedItem = state.nightModeId
        binding.nightStart.setVisible(state.nightModeId == Preferences.NIGHT_MODE_AUTO)
        binding.nightStart.summary = state.nightStart
        binding.nightEnd.setVisible(state.nightModeId == Preferences.NIGHT_MODE_AUTO)
        binding.nightEnd.summary = state.nightEnd

        binding.black.setVisible(state.nightModeId != Preferences.NIGHT_MODE_OFF)
        binding.black.checkbox?.setChecked(state.black, animate)

        binding.autoEmoji.checkbox?.setChecked(state.autoEmojiEnabled, animate)

        binding.sendingSim.setVisible(state.sendingSims.isNotEmpty())
        binding.sendingSim.summary = state.sendingSims
            .run { firstOrNull { it.actionId == state.sendingSimId } ?: firstOrNull() }
            ?.title
        sendingSimDialog.adapter.data = state.sendingSims
        sendingSimDialog.adapter.selectedItem = state.sendingSimId

        binding.delayed.summary = state.sendDelaySummary
        sendDelayDialog.adapter.selectedItem = state.sendDelayId

        binding.delivery.checkbox?.setChecked(state.deliveryEnabled, animate)
        binding.reactions.checkbox?.setChecked(state.reactionsEnabled, animate)

        binding.sendSound.summary = state.sendSoundSummary
        // The sound dialog's tone and volume are deliberately not synced here; see showSendSoundDialog().

        binding.headerQuickAction.summary = state.headerQuickActionSummary
        headerQuickActionDialog.adapter.selectedItem = state.headerQuickActionId

        binding.unreadAtTop.checkbox?.setChecked(state.unreadAtTopEnabled, animate)

        binding.signature.summary = state.signature.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.settings_signature_summary)

        binding.textSize.summary = state.textSizeSummary
        textSizeDialog.adapter.selectedItem = state.textSizeId

        binding.autoColor.checkbox?.setChecked(state.autoColor, animate)

        binding.systemFont.checkbox?.setChecked(state.systemFontEnabled, animate)

        binding.showAvatar.checkbox?.setChecked(state.showAvatarEnabled, animate)

        binding.hideCountryCode.checkbox?.setChecked(state.hideCountryCodeEnabled, animate)

        binding.edgeToEdge.checkbox?.setChecked(state.edgeToEdgeEnabled, animate)
        binding.glassEffect.setVisible(isGlassPossible)
        binding.glassEffect.checkbox?.setChecked(state.glassEffectEnabled, animate)
        binding.glassColorRow.setVisible(isGlassPossible && state.glassEffectEnabled)
        binding.glassColorBar.progress = state.glassColor
        (binding.glassColor.widget as? TextView)?.text = when (state.glassColor) {
            0 -> context.getString(R.string.settings_glass_color_none)
            else -> String.format(Locale.getDefault(), "%d", state.glassColor)
        }

        binding.showStt.checkbox?.setChecked(state.showStt, animate)
        binding.drawerSwipe.checkbox?.setChecked(state.drawerSwipe, animate)

        binding.unicode.checkbox?.setChecked(state.stripUnicodeEnabled, animate)
        binding.mobileOnly.checkbox?.setChecked(state.mobileOnly, animate)

        binding.longAsMms.checkbox?.setChecked(state.longAsMms, animate)

        binding.mmsSize.summary = state.maxMmsSizeSummary
        mmsSizeDialog.adapter.selectedItem = state.maxMmsSizeId

        binding.messsageLinkHandling.summary = state.messageLinkHandlingSummary
        messageLinkHandlingDialog.adapter.selectedItem = state.messageLinkHandlingId

        binding.disableScreenshots.checkbox?.setChecked(state.disableScreenshotsEnabled, animate)

        switchesPopulated = true

        when (state.syncProgress) {
            is SyncRepository.SyncProgress.Idle -> binding.syncingProgress.isVisible = false

            is SyncRepository.SyncProgress.Running -> {
                binding.syncingProgress.isVisible = true
                binding.syncingProgress.max = state.syncProgress.max
                progressAnimator.apply { setIntValues(binding.syncingProgress.progress, state.syncProgress.progress) }.start()
                binding.syncingProgress.isIndeterminate = state.syncProgress.indeterminate
            }

            is SyncRepository.SyncProgress.ParsingEmojis -> {
                binding.syncingProgress.isVisible = true
                binding.syncingProgress.max = state.syncProgress.max
                progressAnimator.apply { setIntValues(binding.syncingProgress.progress, state.syncProgress.progress) }.start()
                binding.syncingProgress.isIndeterminate = state.syncProgress.indeterminate
            }
        }
    }

    // TODO change this to a PopupWindow
    override fun showNightModeDialog() = nightModeDialog.show(activity!!)

    override fun showStartTimePicker(hour: Int, minute: Int) {
        TimeDialog(activity!!, colors, R.string.settings_night_start_title, hour, minute) { newHour, newMinute ->
            startTimeSelectedSubject.onNext(Pair(newHour, newMinute))
        }.show()
    }

    override fun showEndTimePicker(hour: Int, minute: Int) {
        TimeDialog(activity!!, colors, R.string.settings_night_end_title, hour, minute) { newHour, newMinute ->
            endTimeSelectedSubject.onNext(Pair(newHour, newMinute))
        }.show()
    }

    override fun showTextSizePicker() = textSizeDialog.show(activity!!)

    override fun showSendingSimDialog() = sendingSimDialog.show(activity!!)

    override fun showDelayDurationDialog() = sendDelayDialog.show(activity!!)

    override fun showHeaderQuickActionDialog() = headerQuickActionDialog.show(activity!!)

    override fun showSendSoundDialog(id: Int, volume: Int) {
        // Both are set only when the dialog is about to open, not from render(): the sound dialog
        // stays open while the user taps around previewing tones and drags the slider (see
        // confirmWithButtons on MenuDialog), and neither preference updates until OK is pressed, so
        // syncing on every render would snap the checkmark and the slider back to the stored values
        // as soon as anything else re-rendered the screen.
        sendSoundDialog.adapter.selectedItem = id
        sendSoundVolumeBinding.volume.progress = volume
        sendSoundDialog.show(activity!!)
    }

    override fun previewSendSound(id: Int, volume: Int) {
        MediaPlayer.create(activity!!, sendSoundRes(id), sendSoundAudioAttributes, AudioManager.AUDIO_SESSION_ID_GENERATE)?.apply {
            setVolume(volume / 100f, volume / 100f)
            setOnCompletionListener { release() }
            start()
        } ?: note { "send sound preview: tone $id could not be played" }
    }

    override fun showSignatureDialog(signature: String) =
        TextInputDialog(activity!!, colors, colors.theme().theme, context.getString(R.string.settings_signature_title),
            listener = signatureSubject::onNext).setText(signature).show()

    override fun showMmsSizePicker() = mmsSizeDialog.show(activity!!)

    override fun showMessageLinkHandlingDialogPicker() = messageLinkHandlingDialog.show(activity!!)

    override fun showSwipeActions() {
        router.pushController(RouterTransaction.with(SwipeActionsController())
                .pushChangeHandler(ScreenChangeHandler())
                .popChangeHandler(ScreenChangeHandler()))
    }

    override fun showThemePicker() {
        val fm = themedActivity?.supportFragmentManager ?: return
        ThemePickerDialog.newInstance().show(fm, "theme_picker")
    }

    override fun showAbout() {
        router.pushController(RouterTransaction.with(AboutController())
                .pushChangeHandler(ScreenChangeHandler())
                .popChangeHandler(ScreenChangeHandler()))
    }

}
