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

import io.openmessages.common.base.ControllerView
import io.openmessages.common.widget.PreferenceView
import io.reactivex.rxjava3.core.Observable

interface SettingsView : ControllerView<SettingsState> {
    fun preferenceClicks(): Observable<PreferenceView>
    fun aboutLongClicks(): Observable<*>
    fun nightModeSelected(): Observable<Int>
    fun nightStartSelected(): Observable<Pair<Int, Int>>
    fun nightEndSelected(): Observable<Pair<Int, Int>>
    fun glassColorSelected(): Observable<Int>
    fun textSizeSelected(): Observable<Int>
    fun sendingSimSelected(): Observable<Int>
    fun sendDelaySelected(): Observable<Int>
    fun headerQuickActionSelected(): Observable<Int>
    fun sendSoundSelected(): Observable<Int>
    fun sendSoundConfirmed(): Observable<Int>
    fun sendSoundVolumeChanged(): Observable<Int>
    fun sendSoundVolumeCommitted(): Observable<Int>
    fun signatureChanged(): Observable<String>
    fun mmsSizeSelected(): Observable<Int>
    fun messageLinkHandlingSelected(): Observable<Int>

    fun showNightModeDialog()
    fun showStartTimePicker(hour: Int, minute: Int)
    fun showEndTimePicker(hour: Int, minute: Int)
    fun showTextSizePicker()
    fun showSendingSimDialog()
    fun showDelayDurationDialog()
    fun showHeaderQuickActionDialog()
    fun showSendSoundDialog(id: Int, volume: Int)
    fun previewSendSound(id: Int, volume: Int)
    fun showSignatureDialog(signature: String)
    fun showMmsSizePicker()
    fun showMessageLinkHandlingDialogPicker()
    fun showSwipeActions()
    fun showThemePicker()
    fun showAbout()
}
