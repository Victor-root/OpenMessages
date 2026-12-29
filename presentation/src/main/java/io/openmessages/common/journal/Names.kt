/*
 * Copyright (C) 2026 OpenMessages contributors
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
package io.openmessages.common.journal

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.res.Configuration
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.telephony.ServiceState
import android.view.Display
import androidx.core.os.ConfigurationCompat
import java.text.SimpleDateFormat
import java.util.Locale

// Android's codes in words, so that a journal reads by itself. One unknown here keeps its number.

// The month in letters, or the whole would look like a phone number and be masked
internal fun moment(at: Long): String = SimpleDateFormat("d MMMM yyyy, HH:mm:ss", Locale.ENGLISH).format(at)

internal fun yes(yes: Boolean) = if (yes) "yes" else "NO"

internal fun onOff(on: Boolean) = if (on) "on" else "off"

internal fun displayState(state: Int?) = when (state) {
    Display.STATE_ON -> "on"
    Display.STATE_OFF -> "off"
    Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> "always-on"
    else -> "in state $state"
}

/** How much the phone cares to keep the app running, from the screen in front to a process it may freeze */
internal fun importance(importance: Int) = when (importance) {
    RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "foreground"
    RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "foreground service"
    RunningAppProcessInfo.IMPORTANCE_TOP_SLEEPING -> "in front, asleep"
    RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "visible"
    RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "perceptible"
    RunningAppProcessInfo.IMPORTANCE_SERVICE -> "service"
    RunningAppProcessInfo.IMPORTANCE_CACHED -> "cached (may be frozen)"
    else -> importance.toString()
}

/** How often the phone lets the app work in the background, by how much it is used */
internal fun standby(bucket: Int?) = when (bucket) {
    EXEMPTED -> "exempted"
    UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "active"
    UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "working set"
    UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "frequent"
    UsageStatsManager.STANDBY_BUCKET_RARE -> "rare"
    UsageStatsManager.STANDBY_BUCKET_RESTRICTED -> "RESTRICTED"
    else -> bucket.toString()
}

// Android's own number for an app its battery limits spare, hidden from apps
private const val EXEMPTED = 5

internal fun ringer(mode: Int?) = when (mode) {
    AudioManager.RINGER_MODE_SILENT -> "silent"
    AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
    AudioManager.RINGER_MODE_NORMAL -> "sound"
    else -> mode.toString()
}

internal fun doNotDisturb(filter: Int?) = when (filter) {
    NotificationManager.INTERRUPTION_FILTER_ALL -> "off"
    NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "on, priority only"
    NotificationManager.INTERRUPTION_FILTER_ALARMS -> "on, alarms only"
    NotificationManager.INTERRUPTION_FILTER_NONE -> "on, nothing gets through"
    else -> filter.toString()
}

/** The kind of [device], never its name, which often holds its owner's */
internal fun audioDevice(device: AudioDeviceInfo) = when (device.type) {
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "earpiece"
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
    AudioDeviceInfo.TYPE_BUILTIN_MIC -> "microphone"
    AudioDeviceInfo.TYPE_TELEPHONY -> "telephony line"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired headset"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired headphones"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth calls"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth media"
    AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE headset"
    AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE speaker"
    AudioDeviceInfo.TYPE_HEARING_AID -> "hearing aid"
    AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
    AudioDeviceInfo.TYPE_USB_DEVICE -> "USB device"
    else -> "device of type ${device.type}"
}

internal fun exitReason(reason: Int) = when (reason) {
    ApplicationExitInfo.REASON_EXIT_SELF -> "it left by itself"
    ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "the phone was short of memory"
    ApplicationExitInfo.REASON_CRASH -> "it crashed"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "it crashed in native code"
    ApplicationExitInfo.REASON_ANR -> "it did not answer (ANR)"
    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "it could not start"
    ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "a permission changed"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "it used too much"
    ApplicationExitInfo.REASON_USER_REQUESTED -> "the user or an update stopped it"
    ApplicationExitInfo.REASON_USER_STOPPED -> "the user's session stopped"
    ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "something it depends on died"
    ApplicationExitInfo.REASON_OTHER -> "the phone ended it"
    ApplicationExitInfo.REASON_FREEZER -> "it was frozen in the background"
    ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "it was turned off or on"
    ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "it was updated"
    else -> "reason $reason"
}

/** What of [configuration] shapes the screens */
internal fun display(configuration: Configuration): String = listOf(
    "${configuration.screenWidthDp}x${configuration.screenHeightDp} dp",
    if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait",
    "density ${configuration.densityDpi}",
    "text x${configuration.fontScale}",
    if (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) "dark" else "light",
    "language ${ConfigurationCompat.getLocales(configuration)[0]?.toLanguageTag()}"
).joinToString()

internal fun serviceState(state: Int?) = when (state) {
    ServiceState.STATE_IN_SERVICE -> "in service"
    ServiceState.STATE_OUT_OF_SERVICE -> "WITHOUT SERVICE"
    ServiceState.STATE_EMERGENCY_ONLY -> "for emergency calls only"
    ServiceState.STATE_POWER_OFF -> "off"
    else -> "unknown"
}
