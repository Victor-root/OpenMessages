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

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.provider.Telephony
import android.provider.Telephony.Mms
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import com.google.android.mms.pdu_alt.PduHeaders
import com.klinker.android.send_message.SmsManagerFactory
import io.openmessages.BuildConfig
import io.openmessages.common.hidden.hasScreenLock
import java.util.Locale
import java.util.concurrent.TimeUnit

/** The phone and the app as they stand when the journal is copied: what it lets the app do, and what waits */
internal object PhoneReport {
    private const val WAITING_SHOWN = 8

    // Names of the carrier's settings that decide how an MMS travels
    private val MmsSettings = listOf(
        SmsManager.MMS_CONFIG_MMS_ENABLED,
        SmsManager.MMS_CONFIG_APPEND_TRANSACTION_ID,
        SmsManager.MMS_CONFIG_NOTIFY_WAP_MMSC_ENABLED,
        SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE,
        SmsManager.MMS_CONFIG_HTTP_SOCKET_TIMEOUT
    )

    // The login of whoever built the system, on a homemade one
    private val Builder = Regex("""\beng\.[^.\s]+""")

    fun build(context: Context): String = buildString {
        // Each part by itself: a phone that refuses one still gives the others
        fun part(name: String, content: () -> String) {
            append(name).append(": ").append(runCatching(content).getOrElse { "not told, ${describe(it)}" }).append('\n')
        }
        part("copied") { moment(System.currentTimeMillis()) }
        part("app") {
            "${BuildConfig.APPLICATION_ID} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), ${installed(context)}"
        }
        part("phone") {
            "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), " +
                    "${Build.DISPLAY.replace(Builder, "eng.…")}, security ${Build.VERSION.SECURITY_PATCH}"
        }
        part("display") { display(context.resources.configuration) }
        part("allowed") {
            rights(context).entries.joinToString { (what, given) -> "$what ${yes(given)}" } + channelsOff(context)
        }
        part("permissions") { permissions(context) }
        part("battery") { battery(context) }
        part("sound") { sound(context) }
        part("network") { network(context) }
        part("sims") { sims(context) }
        part("mms settings") { mmsSettings(context) }
        part("messages in the phone") { "${stored(context, Telephony.Sms.CONTENT_URI, "SMS")}; ${stored(context, Mms.CONTENT_URI, "MMS", 1000)}" }
        part("mms announced, not downloaded") { waitingMms(context) }
        part("work not over") { work(context) }
        part("settings changed from the start") {
            settings(context).all.toSortedMap().map { (key, value) -> setting(key, value) }.distinct().joinToString(" ")
        }
    }

    fun settings(context: Context) =
        context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)

    private fun installed(context: Context): String {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return "installed ${moment(info.firstInstallTime)}, updated ${moment(info.lastUpdateTime)}"
    }

    /** What the user or the phone may give the app and take back */
    fun rights(context: Context): Map<String, Boolean> = mapOf(
        "default SMS app" to (Telephony.Sms.getDefaultSmsPackage(context) == context.packageName),
        "notifications" to (context.getSystemService<NotificationManager>()
            ?.let { Build.VERSION.SDK_INT < Build.VERSION_CODES.N || it.areNotificationsEnabled() } ?: false),
        "exact alarms" to (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                context.getSystemService<AlarmManager>()?.canScheduleExactAlarms() == true),
        "unrestricted in the background" to
                (context.getSystemService<PowerManager>()?.isIgnoringBatteryOptimizations(context.packageName) ?: false),
        "screen lock" to context.hasScreenLock
    )

    /** The app's channels turned off. The one of a conversation bears its number, which is left out. */
    private fun channelsOff(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return ""
        return context.getSystemService<NotificationManager>()?.notificationChannels.orEmpty()
            .filter { channel -> channel.importance == NotificationManager.IMPORTANCE_NONE }
            .map { channel -> channel.id.replace(Regex("""_\d+$"""), " of a conversation") }
            .joinToString("") { ", $it turned OFF" }
    }

    /** Those the app asks for, and whether they are given */
    fun permissionsAsked(context: Context): Map<String, Boolean> = context.packageManager
        .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        .requestedPermissions.orEmpty()
        .filter { it.startsWith("android.permission.") }
        .associate { permission ->
            permission.substringAfterLast('.') to
                    (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED)
        }

    private fun permissions(context: Context): String {
        val (given, refused) = permissionsAsked(context).entries.partition { it.value }
        fun names(list: List<Map.Entry<String, Boolean>>) = list.joinToString { it.key }.ifEmpty { "none" }
        return "given ${names(given)}; REFUSED ${names(refused)}"
    }

    /** What decides whether a notification is heard */
    private fun sound(context: Context): String {
        val audio = context.getSystemService<AudioManager>() ?: return "not told"
        val volumes = listOf(AudioManager.STREAM_NOTIFICATION to "notifications", AudioManager.STREAM_MUSIC to "media")
            .joinToString { (stream, name) -> "$name ${audio.getStreamVolume(stream)}/${audio.getStreamMaxVolume(stream)}" }
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map(::audioDevice).distinct().joinToString()
        val filter = context.getSystemService<NotificationManager>()?.currentInterruptionFilter
        return "ringer ${ringer(audio.ringerMode)}, Do Not Disturb ${doNotDisturb(filter)}, volumes: $volumes, outputs: $outputs"
    }

    private fun battery(context: Context): String {
        val told = mutableListOf(
            "${context.getSystemService<BatteryManager>()?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} %",
            "battery saver ${onOff(context.getSystemService<PowerManager>()?.isPowerSaveMode == true)}"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val restricted = context.getSystemService<ActivityManager>()?.isBackgroundRestricted == true
            told += "restricted by the user: ${if (restricted) "YES" else "no"}"
            told += "standby ${standby(context.getSystemService<UsageStatsManager>()?.appStandbyBucket)}"
        }
        return told.joinToString()
    }

    fun network(context: Context): String {
        val connectivity = context.getSystemService<ConnectivityManager>() ?: return "not told"
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        val background = when (connectivity.restrictBackgroundStatus) {
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED -> "BLOCKED by the data saver"
            else -> "allowed"
        }
        val airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        return "${through(capabilities)}, data in the background $background, airplane mode ${onOff(airplane)}"
    }

    fun through(capabilities: NetworkCapabilities?): String = when (capabilities) {
        null -> "none"
        else -> listOf(
            NetworkCapabilities.TRANSPORT_CELLULAR to "mobile data",
            NetworkCapabilities.TRANSPORT_WIFI to "Wi-Fi",
            NetworkCapabilities.TRANSPORT_VPN to "VPN"
        ).filter { (transport, _) -> capabilities.hasTransport(transport) }.joinToString(" + ") { it.second }.ifEmpty { "other" }
    }

    /** The SIMs by their place in the phone and the code of their carrier, never by a name or a number */
    @Suppress("MissingPermission")
    private fun sims(context: Context): String {
        val telephony = context.getSystemService<TelephonyManager>() ?: return "none"
        val sims = ContextCompat.getSystemService(context, SubscriptionManager::class.java)
            ?.activeSubscriptionInfoList.orEmpty()
        val defaults = "for SMS ${SubscriptionManager.getDefaultSmsSubscriptionId()}, " +
                "for data ${SubscriptionManager.getDefaultDataSubscriptionId()}"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return "${sims.size} in use, by default $defaults"
        return sims.joinToString("; ") { sim -> sim(telephony.createForSubscriptionId(sim.subscriptionId), sim) }
            .ifEmpty { "none" } + "; by default $defaults"
    }

    @Suppress("MissingPermission")
    private fun sim(line: TelephonyManager, sim: SubscriptionInfo): String {
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) onOff(line.isDataEnabled) else "not told"
        val state = when (line.dataState) {
            TelephonyManager.DATA_CONNECTED -> "connected"
            TelephonyManager.DATA_CONNECTING -> "connecting"
            TelephonyManager.DATA_SUSPENDED -> "suspended"
            else -> "disconnected"
        }
        val service = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> "not told"
            else -> serviceState(line.serviceState?.state)
        }
        return "SIM ${sim.simSlotIndex + 1} is subscription ${sim.subscriptionId}, carrier ${line.simOperator}, " +
                "on network ${line.networkOperator}, $service, mobile data $data and $state, " +
                "network type ${line.dataNetworkType}, roaming ${onOff(line.isNetworkRoaming)}"
    }

    private fun mmsSettings(context: Context): String {
        val subscription = SubscriptionManager.getDefaultSmsSubscriptionId()
        val values = SmsManagerFactory.createSmsManager(context, subscription).carrierConfigValues ?: return "none given"
        @Suppress("DEPRECATION")
        return MmsSettings.joinToString { name -> "$name ${values.get(name)}" }
    }

    /** How many messages the phone holds and when the last one received came. The dates of MMS are in seconds. */
    private fun stored(context: Context, store: android.net.Uri, kind: String, unit: Int = 1): String {
        val inbox = store.buildUpon().appendPath("inbox").build()
        fun count(uri: android.net.Uri) =
            context.contentResolver.query(uri, arrayOf("_id"), null, null, null)?.use { it.count }
        val last = context.contentResolver.query(inbox, arrayOf("date"), null, null, "date DESC")
            ?.use { cursor -> if (cursor.moveToFirst()) moment(cursor.getLong(0) * unit) else "never" }
        return "$kind ${count(store)}, received ${count(inbox)}, the last one $last"
    }

    /** What an MMS leaves while it waits: its announcement, which goes once it is downloaded */
    private fun waitingMms(context: Context): String = context.contentResolver.query(
        Mms.CONTENT_URI,
        arrayOf(Mms._ID, Mms.DATE, Mms.EXPIRY, Mms.MESSAGE_SIZE, Mms.CONTENT_LOCATION, Mms.SUBSCRIPTION_ID, Mms.STATUS),
        "${Mms.MESSAGE_TYPE} = ${PduHeaders.MESSAGE_TYPE_NOTIFICATION_IND}", null, "${Mms.DATE} DESC"
    )?.use { cursor ->
        val shown = generateSequence { cursor.takeIf { it.moveToNext() } }.take(WAITING_SHOWN).map {
            "number ${it.getLong(0)} announced ${moment(it.getLong(1) * 1000)}, kept until ${moment(it.getLong(2) * 1000)}, " +
                    "${it.getLong(3)} bytes at ${it.getString(4)?.toUri()?.host ?: "NO PLACE"}, " +
                    "subscription ${it.getInt(5)}, status ${it.getInt(6)}"
        }.toList()
        "${cursor.count}${shown.joinToString("") { "\n    $it" }}"
    } ?: "not told"

    private fun work(context: Context): String = WorkManager.getInstance(context)
        .getWorkInfos(WorkQuery.fromStates(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED))
        .get(5, TimeUnit.SECONDS)
        .joinToString { info ->
            val name = info.tags.firstOrNull { '.' in it }?.substringAfterLast('.') ?: "unnamed"
            "$name ${info.state.name.lowercase(Locale.ROOT)}, attempt ${info.runAttemptCount + 1}, " +
                    "next ${if (info.nextScheduleTimeMillis == Long.MAX_VALUE) "never" else moment(info.nextScheduleTimeMillis)}"
        }.ifEmpty { "none" }
}
