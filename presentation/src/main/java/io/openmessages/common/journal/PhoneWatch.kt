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
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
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
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.getSystemService
import androidx.core.view.children
import io.openmessages.BuildConfig
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.Locale
import kotlin.math.hypot

/** Notes what the phone does around the app: its network, its power, its settings, and what is touched */
internal object PhoneWatch {
    private const val SEEN_UNTIL = "seenUntil"
    private const val KEPT_ENDS = 8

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
        }
        app.registerActivityLifecycleCallbacks(Activities)
        PhoneReport.settings(app).registerOnSharedPreferenceChangeListener(Settings)
        watchBroadcasts()
        app.getSystemService<ConnectivityManager>()?.registerNetworkCallback(
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED).build(), Networks)
    }

    /** What the app is given, then what of it changed since it was last seen */
    private fun noteAllowed() {
        val now = PhoneReport.rights(app)
        now.filter { (what, given) -> lastAllowed?.get(what) != given }
            .forEach { (what, given) -> Journal.write("phone: $what ${yes(given)}") }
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
            Intent.ACTION_USER_PRESENT, Intent.ACTION_SHUTDOWN, Intent.ACTION_AIRPLANE_MODE_CHANGED,
            Intent.ACTION_TIME_CHANGED, PowerManager.ACTION_POWER_SAVE_MODE_CHANGED,
            PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED
        ).forEach(filter::addAction)
        ContextCompat.registerReceiver(app, Broadcasts, filter, null, handler, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private object Broadcasts : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val power = app.getSystemService<PowerManager>()
            Journal.write("phone: " + when (intent.action) {
                Intent.ACTION_USER_PRESENT -> "unlocked"
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> "airplane mode ${onOff(intent.getBooleanExtra("state", false))}"
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> "battery saver ${onOff(power?.isPowerSaveMode == true)}"
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> "deep sleep ${onOff(power?.isDeviceIdleMode == true)}"
                else -> intent.action.orEmpty().substringAfterLast('.').lowercase(Locale.ROOT).replace('_', ' ')
            })
        }
    }

    private object Activities : Application.ActivityLifecycleCallbacks {
        private fun note(activity: Activity, event: String) = Journal.write("${activity.javaClass.simpleName}: $event")

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            // The action alone: the rest may hold a number
            val action = activity.intent?.action?.substringAfterLast('.') ?: "no action"
            note(activity, "created for $action${if (savedInstanceState != null) ", rebuilt" else ""}")
            activity.window.callback?.let { callback ->
                activity.window.callback = WatchedWindow(callback, activity.window, activity.javaClass.simpleName)
            }
        }

        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) {
            note(activity, "resumed")
            handler.post(::noteAllowed)
        }

        override fun onActivityPaused(activity: Activity) = note(activity, "paused")
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) =
            note(activity, if (activity.isFinishing) "finished" else "destroyed by the phone or to be rebuilt")
    }

    /** Lets what the window receives through, noting which of the app's buttons was touched, by its name in the code */
    private class WatchedWindow(
        private val original: Window.Callback,
        private val window: Window,
        private val name: String
    ) : Window.Callback by original {
        private var fromX = 0f
        private var fromY = 0f

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fromX = event.x
                    fromY = event.y
                }

                MotionEvent.ACTION_UP -> noteTouch(event)
            }
            return original.dispatchTouchEvent(event)
        }

        private fun noteTouch(event: MotionEvent) {
            val decor = window.decorView
            val moved = hypot(event.x - fromX, event.y - fromY) > ViewConfiguration.get(decor.context).scaledTouchSlop
            val held = event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
            val touched = decor.clickableAt(fromX.toInt(), fromY.toInt())?.let(::nameOf) ?: "nothing"
            Journal.write("$name: ${if (moved) "swiped from" else if (held) "held" else "tapped"} $touched")
        }

        private fun nameOf(view: View): String = when (view.id) {
            View.NO_ID -> view.javaClass.simpleName
            else -> runCatching { view.resources.getResourceEntryName(view.id) }.getOrDefault(view.javaClass.simpleName)
        }

        /** The innermost view that can be clicked at that place of the window */
        private fun View.clickableAt(x: Int, y: Int): View? {
            if (visibility != View.VISIBLE) return null
            val at = IntArray(2).also(::getLocationInWindow)
            if (x !in at[0]..at[0] + width || y !in at[1]..at[1] + height) return null
            val inside = (this as? ViewGroup)?.children?.toList()?.asReversed()
                ?.firstNotNullOfOrNull { child -> child.clickableAt(x, y) }
            return inside ?: takeIf { isClickable || isLongClickable }
        }

        // Kotlin's delegation leaves out the methods an interface already gives a body to
        override fun onPointerCaptureChanged(hasCapture: Boolean) = original.onPointerCaptureChanged(hasCapture)

        override fun onProvideKeyboardShortcuts(data: List<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) =
            original.onProvideKeyboardShortcuts(data, menu, deviceId)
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
            val why = when (end.reason) {
                ApplicationExitInfo.REASON_LOW_MEMORY -> "the phone was short of memory"
                ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "it crashed"
                ApplicationExitInfo.REASON_ANR -> "it did not answer"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "the user or an update stopped it"
                else -> "reason ${end.reason}"
            }
            Journal.write("earlier: the app ended on ${PhoneReport.moment(end.timestamp)}, $why, " +
                    end.description?.let(::plainWords).orEmpty())
        }
        ends.lastOrNull()?.let { last -> seen.edit { putLong(SEEN_UNTIL, last.timestamp) } }
    }
}
