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
package io.openmessages.common.journal

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.telephony.ServiceState
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.getSystemService
import io.openmessages.BuildConfig
import io.openmessages.util.noted
import io.openmessages.util.tryOrNull
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.Locale

/** Notes what the phone does around the app: its screen, its networks, its power, its sound, and whether it lets the app run */
internal object PhoneWatch {
    private const val SEEN_UNTIL = "seenUntil"
    private const val KEPT_ENDS = 8
    private const val STUCK_FRAMES = 25

    private lateinit var app: Application

    // Asking the phone takes a call to it each time: never on the main thread
    private val handler by lazy { Handler(HandlerThread("OpenMessagesWatch").apply { start() }.looper) }
    private var lastAllowed: Map<String, Boolean>? = null

    fun start(application: Application) {
        app = application
        Journal.write("=== app started, ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ===")
        handler.post {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) noteEarlierEnds()
            Journal.write("phone: network ${PhoneReport.network(app)}")
            noteAllowed()
            noteState()
        }
        app.registerActivityLifecycleCallbacks(Activities)
        app.registerComponentCallbacks(Components)
        PhoneReport.settings(app).registerOnSharedPreferenceChangeListener(Settings)
        watchBroadcasts()
        watchTelephony()
        app.getSystemService<AudioManager>()?.registerAudioDeviceCallback(AudioDevices, handler)
        app.getSystemService<ConnectivityManager>()?.registerNetworkCallback(
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED).build(), Networks)
    }

    private var lastState = ""

    /** The phone's screen, its lock and how much it lets the app run, if any of it changed since last noted */
    private fun noteState() {
        val display = app.getSystemService<DisplayManager>()?.getDisplay(Display.DEFAULT_DISPLAY)?.state
        val locked = app.getSystemService<KeyguardManager>()?.isKeyguardLocked == true
        val process = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        val state = "screen ${displayState(display)}, ${if (locked) "locked" else "unlocked"}, " +
                "app importance ${importance(process.importance)}"
        if (state == lastState) return
        lastState = state
        Journal.write("phone: $state")
    }

    /** What the app is given, then what of it changed since: a page of the phone's settings does not say */
    private fun noteAllowed() {
        val now = PhoneReport.rights(app) + PhoneReport.permissionsAsked(app)
        lastAllowed?.let { before ->
            now.filter { (what, given) -> before[what] != given }
                .forEach { (what, given) -> Journal.write("phone: $what ${if (given) "allowed" else "REFUSED"} from now on") }
        }
        lastAllowed = now
    }

    // Kept here, as the phone only holds on to it weakly
    private object Settings : SharedPreferences.OnSharedPreferenceChangeListener {
        override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) =
            Journal.write(if (key == null) "setting: all cleared" else "setting: ${setting(key, prefs.all[key])}")
    }

    /** An MMS travels on a network of its own, which this tells the coming and going of */
    private object Networks : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = Journal.write("phone: network $network available, ${kind(network)}")
        override fun onLost(network: Network) = Journal.write("phone: network $network gone")

        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) {
            val mtu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ", packets of ${link.mtu}" else ""
            Journal.write("phone: network $network through ${link.interfaceName}, " +
                    "IPv4 ${yes(link.linkAddresses.any { it.address is Inet4Address })}, " +
                    "IPv6 ${yes(link.linkAddresses.any { it.address is Inet6Address && !it.address.isLinkLocalAddress })}, " +
                    "${link.dnsServers.size} DNS, proxy ${onOff(link.httpProxy != null)}$mtu")
        }

        private fun kind(network: Network): String {
            val capabilities = app.getSystemService<ConnectivityManager>()?.getNetworkCapabilities(network)
                ?: return "unknown"
            val mms = if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_MMS)) ", carries MMS" else ""
            return PhoneReport.through(capabilities) + mms
        }
    }

    private fun watchBroadcasts() {
        val filter = IntentFilter()
        listOf(
            Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT, Intent.ACTION_SHUTDOWN,
            Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED, Intent.ACTION_BATTERY_LOW,
            Intent.ACTION_BATTERY_OKAY, Intent.ACTION_AIRPLANE_MODE_CHANGED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_HEADSET_PLUG, PowerManager.ACTION_POWER_SAVE_MODE_CHANGED,
            PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED, AudioManager.RINGER_MODE_CHANGED_ACTION,
            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED
        ).forEach(filter::addAction)
        ContextCompat.registerReceiver(app, Broadcasts, filter, null, handler, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private object Broadcasts : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // What these held before the app started watching, told as it registers
            if (isInitialStickyBroadcast) return
            val power = app.getSystemService<PowerManager>()
            Journal.write("phone: " + when (intent.action) {
                Intent.ACTION_USER_PRESENT -> "unlocked by the user"
                Intent.ACTION_HEADSET_PLUG -> "wired headset ${if (intent.getIntExtra("state", 0) == 1) "plugged in" else "unplugged"}"
                AudioManager.RINGER_MODE_CHANGED_ACTION -> "ringer now ${ringer(app.getSystemService<AudioManager>()?.ringerMode)}"
                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED ->
                    "Do Not Disturb now ${doNotDisturb(app.getSystemService<NotificationManager>()?.currentInterruptionFilter)}"
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> "airplane mode ${onOff(intent.getBooleanExtra("state", false))}"
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> "battery saver ${onOff(power?.isPowerSaveMode == true)}"
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> "deep sleep ${onOff(power?.isDeviceIdleMode == true)}"
                else -> intent.action.orEmpty().substringAfterLast('.').lowercase(Locale.ROOT).replace('_', ' ')
            })
            noteState()
        }
    }

    private object Activities : Application.ActivityLifecycleCallbacks {
        private fun note(activity: Activity, event: String) {
            Journal.write("${activity.javaClass.simpleName}: $event")
            handler.post(::noteState)
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            // The action alone: the rest may hold a number
            val action = activity.intent?.action?.substringAfterLast('.') ?: "no action"
            note(activity, "created for $action${if (savedInstanceState != null) ", rebuilt" else ""}")
            TouchWatch.watch(activity.window, activity.javaClass.simpleName)
        }

        override fun onActivityStarted(activity: Activity) = note(activity, "started")
        override fun onActivityResumed(activity: Activity) {
            note(activity, "resumed")
            handler.post(::noteAllowed)
        }

        override fun onActivityPaused(activity: Activity) = note(activity, "paused")
        override fun onActivityStopped(activity: Activity) = note(activity, "stopped")
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = note(activity, when {
            activity.isChangingConfigurations -> "destroyed to be rebuilt"
            activity.isFinishing -> "destroyed, finished"
            else -> "destroyed by the phone"
        })
    }

    private object Components : ComponentCallbacks2 {
        private var last: Configuration? = null

        override fun onConfigurationChanged(newConfig: Configuration) {
            val before = last
            last = Configuration(newConfig)
            if (before != null && before.diff(newConfig) == 0) return
            Journal.write("phone: display settings now ${display(newConfig)}")
        }

        override fun onTrimMemory(level: Int) = Journal.write("phone: asks the app to free memory, level $level")

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = Journal.write("phone: short of memory")
    }

    private object AudioDevices : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(devices: Array<out AudioDeviceInfo>) = note("available", devices)
        override fun onAudioDevicesRemoved(devices: Array<out AudioDeviceInfo>) = note("gone", devices)

        private fun note(what: String, devices: Array<out AudioDeviceInfo>) {
            if (devices.isNotEmpty()) Journal.write("audio: ${devices.map(::audioDevice).distinct().sorted().joinToString()} $what")
        }
    }

    private object Sims : SubscriptionManager.OnSubscriptionsChangedListener() {
        private var last = -1

        override fun onSubscriptionsChanged() {
            // Told once on registering, maybe before the user gives access to the phone's state
            val count = tryOrNull(false) { app.getSystemService<SubscriptionManager>()?.activeSubscriptionInfoCount } ?: return
            if (count == last) return
            last = count
            Journal.write("phone: $count SIMs in use")
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private object MobileNetwork : TelephonyCallback(), TelephonyCallback.ServiceStateListener {
        private var last = -1

        override fun onServiceStateChanged(state: ServiceState) {
            if (state.state == last) return
            last = state.state
            Journal.write("phone: mobile network ${serviceState(state.state)}")
        }
    }

    private fun watchTelephony() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                app.getSystemService<TelephonyManager>()?.registerTelephonyCallback(handler::post, MobileNetwork)
        }.noted { "watching the mobile network" }
        // The listener is called on the thread it is made on
        handler.post {
            runCatching {
                @Suppress("DEPRECATION")
                app.getSystemService<SubscriptionManager>()?.addOnSubscriptionsChangedListener(Sims)
            }.noted { "watching the SIMs" }
        }
    }

    /** Why the app last ended, which the phone tells only the next time */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun noteEarlierEnds() {
        val seen = app.getSharedPreferences("journal", Context.MODE_PRIVATE)
        val seenUntil = seen.getLong(SEEN_UNTIL, 0)
        val ends = app.getSystemService<ActivityManager>()
            ?.getHistoricalProcessExitReasons(null, 0, KEPT_ENDS).orEmpty()
            .filter { it.timestamp > seenUntil }.sortedBy { it.timestamp }
        ends.forEach { end ->
            Journal.write("earlier: the app ended on ${moment(end.timestamp)}: ${exitReason(end.reason)}, " +
                    "importance ${importance(end.importance)}, " +
                    (end.description?.takeIf(String::isNotBlank)?.let(::plainWords) ?: "nothing more said"))
            if (end.reason == ApplicationExitInfo.REASON_ANR)
                stuckAt(end)?.let { frames -> Journal.write("earlier: it was stuck at $frames") }
        }
        ends.lastOrNull()?.let { last -> seen.edit { putLong(SEEN_UNTIL, last.timestamp) } }
    }

    /** Where the main thread stood when the phone found the app stuck */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun stuckAt(end: ApplicationExitInfo): String? = tryOrNull {
        end.traceInputStream?.bufferedReader()?.useLines { lines ->
            lines.dropWhile { !it.startsWith("\"main\"") }.takeWhile(String::isNotBlank)
                .map(String::trim).filter { it.startsWith("at ") }.map { it.removePrefix("at ") }
                .take(STUCK_FRAMES).joinToString(" < ")
        }
    }
}
