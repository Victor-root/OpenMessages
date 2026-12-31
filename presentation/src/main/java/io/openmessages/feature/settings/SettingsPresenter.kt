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

import android.content.Context
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import io.openmessages.R
import io.openmessages.common.MenuItem
import io.openmessages.common.Navigator
import io.openmessages.common.base.BasePresenter
import io.openmessages.common.util.Colors
import io.openmessages.common.util.DateFormatter
import io.openmessages.common.util.extensions.labelFor
import io.openmessages.common.util.extensions.makeToast
import io.openmessages.compat.SubscriptionInfoCompat
import io.openmessages.compat.SubscriptionManagerCompat
import io.openmessages.interactor.SyncMessages
import io.openmessages.repository.SyncRepository
import io.openmessages.util.ActiveSubscriptionObservable
import io.openmessages.util.NightModeManager
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.kotlin.Observables
import io.reactivex.rxjava3.kotlin.plusAssign
import java.util.Calendar
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class SettingsPresenter @Inject constructor(
    colors: Colors,
    syncRepo: SyncRepository,
    private val context: Context,
    private val dateFormatter: DateFormatter,
    private val navigator: Navigator,
    private val nightModeManager: NightModeManager,
    private val prefs: Preferences,
    private val subscriptionManager: SubscriptionManagerCompat,
    private val syncMessages: SyncMessages
) : BasePresenter<SettingsView, SettingsState>(SettingsState(
        nightModeId = prefs.nightMode.get()
)) {

    // The tone and volume as they stand in the sound dialog, which may not be confirmed yet. Both
    // are reset to the real preferences each time the dialog is (re)opened, in the R.id.sendSound
    // click handler below, and only written back when OK is pressed. Kept here rather than in the
    // preferences so that cancelling really cancels, volume included.
    private var sendSoundPreviewId: Int = prefs.sendSoundId.get()
    private var sendSoundPreviewVolume: Int = prefs.sendSoundVolume.get()

    init {
        disposables += colors.themeObservable()
                .subscribe { theme -> newState { copy(theme = theme.theme) } }

        val nightModeLabels = context.resources.getStringArray(R.array.night_modes)
        disposables += prefs.nightMode.asObservable()
                .subscribe { nightMode ->
                    val summary = nightModeLabels.labelFor(nightMode, prefs.nightMode.defaultValue)
                    newState { copy(nightModeSummary = summary, nightModeId = nightMode) }
                }

        disposables += prefs.nightStart.asObservable()
                .map { time -> nightModeManager.parseTime(time) }
                .map { calendar -> calendar.timeInMillis }
                .map { millis -> dateFormatter.getTimestamp(millis) }
                .subscribe { nightStart -> newState { copy(nightStart = nightStart) } }

        disposables += prefs.nightEnd.asObservable()
                .map { time -> nightModeManager.parseTime(time) }
                .map { calendar -> calendar.timeInMillis }
                .map { millis -> dateFormatter.getTimestamp(millis) }
                .subscribe { nightEnd -> newState { copy(nightEnd = nightEnd) } }

        disposables += prefs.black.asObservable()
                .subscribe { black -> newState { copy(black = black) } }

        disposables += prefs.notifications().asObservable()
                .subscribe { enabled -> newState { copy(notificationsEnabled = enabled) } }

        disposables += prefs.autoEmoji.asObservable()
                .subscribe { enabled -> newState { copy(autoEmojiEnabled = enabled) } }

        disposables += Observables.combineLatest(
            ActiveSubscriptionObservable(subscriptionManager),
            prefs.sendingSim.asObservable()
        ).subscribe { (sims, id) ->
            newState { copy(sendingSims = sendingSimChoices(sims), sendingSimId = id) }
        }

        val delayedSendingLabels = context.resources.getStringArray(R.array.delayed_sending_labels)
        disposables += prefs.sendDelay.asObservable()
                .subscribe { id ->
                    val summary = delayedSendingLabels.labelFor(id, prefs.sendDelay.defaultValue)
                    newState { copy(sendDelaySummary = summary, sendDelayId = id) }
                }

        disposables += prefs.delivery.asObservable()
            .subscribe { enabled -> newState { copy(deliveryEnabled = enabled) } }

        disposables += prefs.reactions.asObservable()
            .subscribe { enabled -> newState { copy(reactionsEnabled = enabled) } }

        val sendSoundLabels = context.resources.getStringArray(R.array.send_sound_labels)
        val sendSoundIds = context.resources.getIntArray(R.array.send_sound_ids)
        disposables += prefs.sendSoundId.asObservable()
            .subscribe { id ->
                val summary = sendSoundLabels.labelFor(id, prefs.sendSoundId.defaultValue, sendSoundIds)
                newState { copy(sendSoundSummary = summary) }
            }

        val headerQuickActionLabels = context.resources.getStringArray(R.array.header_quick_action_labels)
        disposables += prefs.headerQuickAction.asObservable()
            .subscribe { id ->
                val summary = headerQuickActionLabels.labelFor(id, prefs.headerQuickAction.defaultValue)
                newState { copy(headerQuickActionSummary = summary, headerQuickActionId = id) }
            }

        disposables += prefs.unreadAtTop.asObservable()
            .subscribe { enabled -> newState { copy(unreadAtTopEnabled = enabled) } }

        disposables += prefs.signature.asObservable()
                .subscribe { signature -> newState { copy(signature = signature) } }

        val textSizeLabels = context.resources.getStringArray(R.array.text_sizes)
        disposables += prefs.textSize.asObservable()
                .subscribe { textSize ->
                    val summary = textSizeLabels.labelFor(textSize, prefs.textSize.defaultValue)
                    newState { copy(textSizeSummary = summary, textSizeId = textSize) }
                }

        disposables += prefs.autoColor.asObservable()
                .subscribe { autoColor -> newState { copy(autoColor = autoColor) } }

        disposables += prefs.systemFont.asObservable()
            .subscribe { enabled -> newState { copy(systemFontEnabled = enabled) } }

        disposables += prefs.showAvatar.asObservable()
            .subscribe { enabled -> newState { copy(showAvatarEnabled = enabled) } }

        disposables += prefs.hideCountryCode.asObservable()
            .subscribe { enabled -> newState { copy(hideCountryCodeEnabled = enabled) } }

        disposables += prefs.edgeToEdge.asObservable()
            .subscribe { enabled -> newState { copy(edgeToEdgeEnabled = enabled) } }

        disposables += prefs.glassEffect.asObservable()
            .subscribe { enabled -> newState { copy(glassEffectEnabled = enabled) } }

        disposables += prefs.glassColor.asObservable()
            .subscribe { amount -> newState { copy(glassColor = amount) } }

        disposables += prefs.showStt.asObservable()
            .subscribe { enabled -> newState { copy(showStt = enabled) } }

        disposables += prefs.drawerSwipe.asObservable()
            .subscribe { enabled -> newState { copy(drawerSwipe = enabled) } }

        disposables += prefs.unicode.asObservable()
                .subscribe { enabled -> newState { copy(stripUnicodeEnabled = enabled) } }

        disposables += prefs.mobileOnly.asObservable()
                .subscribe { enabled -> newState { copy(mobileOnly = enabled) } }

        disposables += prefs.longAsMms.asObservable()
                .subscribe { enabled -> newState { copy(longAsMms = enabled) } }

        val mmsSizeLabels = context.resources.getStringArray(R.array.mms_sizes)
        val mmsSizeIds = context.resources.getIntArray(R.array.mms_sizes_ids)
        disposables += prefs.mmsSize.asObservable()
                .subscribe { maxMmsSize ->
                    val summary = mmsSizeLabels.labelFor(maxMmsSize, prefs.mmsSize.defaultValue, mmsSizeIds)
                    newState { copy(maxMmsSizeSummary = summary, maxMmsSizeId = maxMmsSize) }
                }

        val messageLinkHandlingLabels = context.resources.getStringArray(R.array.messageLinkHandlings)
        val messageLinkHandlingIds = context.resources.getIntArray(R.array.messageLinkHandling_ids)
        disposables += prefs.messageLinkHandling.asObservable()
            .subscribe { messageLinkHandlingId ->
                val summary = messageLinkHandlingLabels.labelFor(
                    messageLinkHandlingId, prefs.messageLinkHandling.defaultValue, messageLinkHandlingIds)
                newState {
                    copy(
                        messageLinkHandlingSummary = summary,
                        messageLinkHandlingId = messageLinkHandlingId
                    )
                }
            }
        disposables += prefs.disableScreenshots.asObservable()
            .subscribe { enabled -> newState { copy(disableScreenshotsEnabled = enabled) } }

        disposables += syncRepo.syncProgress
                .sample(16, TimeUnit.MILLISECONDS)
                .distinctUntilChanged()
                .subscribe { syncProgress -> newState { copy(syncProgress = syncProgress) } }

        disposables += syncMessages
    }

    override fun bindIntents(view: SettingsView) {
        super.bindIntents(view)

        view.preferenceClicks()
                .autoDispose(view.scope())
                .subscribe {
                    note { "settings entry ${context.resources.getResourceEntryName(it.id)} picked" }

                    when (it.id) {
                        R.id.theme -> view.showThemePicker()

                        R.id.night -> view.showNightModeDialog()

                        R.id.nightStart -> {
                            val date = nightModeManager.parseTime(prefs.nightStart.get())
                            view.showStartTimePicker(date.get(Calendar.HOUR_OF_DAY), date.get(Calendar.MINUTE))
                        }

                        R.id.nightEnd -> {
                            val date = nightModeManager.parseTime(prefs.nightEnd.get())
                            view.showEndTimePicker(date.get(Calendar.HOUR_OF_DAY), date.get(Calendar.MINUTE))
                        }

                        R.id.black -> nightModeManager.updateBlack(!prefs.black.get())

                        R.id.autoEmoji -> prefs.autoEmoji.set(!prefs.autoEmoji.get())

                        R.id.notifications -> navigator.showNotificationSettings()

                        R.id.swipeActions -> view.showSwipeActions()

                        R.id.sendingSim -> view.showSendingSimDialog()

                        R.id.delayed -> view.showDelayDurationDialog()

                        R.id.delivery -> prefs.delivery.set(!prefs.delivery.get())

                        R.id.reactions -> prefs.reactions.set(!prefs.reactions.get())

                        R.id.sendSound -> {
                            sendSoundPreviewId = prefs.sendSoundId.get()
                            sendSoundPreviewVolume = prefs.sendSoundVolume.get()
                            view.showSendSoundDialog(sendSoundPreviewId, sendSoundPreviewVolume)
                        }

                        R.id.headerQuickAction -> view.showHeaderQuickActionDialog()

                        R.id.unreadAtTop -> prefs.unreadAtTop.set(!prefs.unreadAtTop.get())

                        R.id.signature -> view.showSignatureDialog(prefs.signature.get())

                        R.id.textSize -> view.showTextSizePicker()

                        R.id.autoColor -> {
                            prefs.autoColor.set(!prefs.autoColor.get())
                        }

                        R.id.systemFont -> prefs.systemFont.set(!prefs.systemFont.get())

                        R.id.showAvatar -> prefs.showAvatar.set(!prefs.showAvatar.get())

                        R.id.hideCountryCode -> prefs.hideCountryCode.set(!prefs.hideCountryCode.get())

                        R.id.edgeToEdge -> prefs.edgeToEdge.set(!prefs.edgeToEdge.get())
                        R.id.glassEffect -> prefs.glassEffect.set(!prefs.glassEffect.get())

                        R.id.drawerSwipe -> prefs.drawerSwipe.set(!prefs.drawerSwipe.get())

                        R.id.showStt -> {
                            prefs.showStt.set(!prefs.showStt.get())
                            prefs.showSttOffsetX.set(Float.MIN_VALUE)
                            prefs.showSttOffsetY.set(Float.MIN_VALUE)
                        }

                        R.id.unicode -> prefs.unicode.set(!prefs.unicode.get())

                        R.id.mobileOnly -> prefs.mobileOnly.set(!prefs.mobileOnly.get())

                        R.id.longAsMms -> prefs.longAsMms.set(!prefs.longAsMms.get())

                        R.id.mmsSize -> view.showMmsSizePicker()

                        R.id.messsageLinkHandling -> view.showMessageLinkHandlingDialogPicker()

                        R.id.disableScreenshots -> prefs.disableScreenshots.set(!prefs.disableScreenshots.get())

                        R.id.sync -> syncMessages.execute(Unit)

                        R.id.about -> view.showAbout()
                    }
                }

        view.aboutLongClicks()
                .map { !prefs.logging.get() }
                .doOnNext { enabled -> prefs.logging.set(enabled) }
                .doOnNext { enabled -> note { "log file in Downloads: on=$enabled" } }
                .autoDispose(view.scope())
                .subscribe { enabled ->
                    context.makeToast(when (enabled) {
                        true -> R.string.settings_logging_enabled
                        false -> R.string.settings_logging_disabled
                    })
                }

        view.nightModeSelected()
                .autoDispose(view.scope())
                .subscribe { mode -> nightModeManager.updateNightMode(mode) }

        view.nightStartSelected()
                .autoDispose(view.scope())
                .subscribe { nightModeManager.setNightStart(it.first, it.second) }

        view.nightEndSelected()
                .autoDispose(view.scope())
                .subscribe { nightModeManager.setNightEnd(it.first, it.second) }

        view.textSizeSelected()
                .autoDispose(view.scope())
                .subscribe(prefs.textSize::set)

        view.sendingSimSelected()
                .autoDispose(view.scope())
                .subscribe(prefs.sendingSim::set)

        view.sendDelaySelected()
                .autoDispose(view.scope())
                .subscribe(prefs.sendDelay::set)

        view.headerQuickActionSelected()
                .autoDispose(view.scope())
                .subscribe(prefs.headerQuickAction::set)

        view.sendSoundSelected()
                .autoDispose(view.scope())
                .subscribe { id ->
                    sendSoundPreviewId = id
                    if (id != Preferences.SEND_SOUND_OFF) view.previewSendSound(id, sendSoundPreviewVolume)
                }

        view.sendSoundConfirmed()
                .autoDispose(view.scope())
                .subscribe { id ->
                    prefs.sendSoundId.set(id)
                    prefs.sendSoundVolume.set(sendSoundPreviewVolume)
                }

        view.glassColorSelected()
                .autoDispose(view.scope())
                .subscribe(prefs.glassColor::set)

        view.sendSoundVolumeChanged()
                .autoDispose(view.scope())
                .subscribe { volume -> sendSoundPreviewVolume = volume }

        view.sendSoundVolumeCommitted()
                .autoDispose(view.scope())
                .subscribe { volume ->
                    if (sendSoundPreviewId != Preferences.SEND_SOUND_OFF) view.previewSendSound(sendSoundPreviewId, volume)
                }

        view.signatureChanged()
                .doOnNext(prefs.signature::set)
                .autoDispose(view.scope())
                .subscribe()

        view.mmsSizeSelected()
                .autoDispose(view.scope())
                .subscribe(prefs.mmsSize::set)

        view.messageLinkHandlingSelected()
            .autoDispose(view.scope())
            .subscribe(prefs.messageLinkHandling::set)
    }

    private fun sendingSimChoices(sims: List<SubscriptionInfoCompat>): List<MenuItem> {
        if (sims.size < 2) return emptyList()
        return listOf(
            MenuItem(context.getString(R.string.settings_sending_sim_phone), Preferences.SENDING_SIM_PHONE),
            MenuItem(context.getString(R.string.settings_sending_sim_last), Preferences.SENDING_SIM_LAST_MESSAGE)
        ) + sims.map { sim ->
            val label = context.getString(R.string.settings_sending_sim_slot, sim.simSlotIndex + 1, sim.displayName)
            MenuItem(label, sim.simSlotIndex)
        }
    }

}