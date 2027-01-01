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
package io.openmessages.util

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.openmessages.common.util.extensions.versionCode
import io.reactivex.rxjava3.core.Observable
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Preferences @Inject constructor(
    context: Context,
    private val rxPrefs: RxSharedPreferences
) {

    companion object {
        const val NIGHT_MODE_SYSTEM = 0
        const val NIGHT_MODE_OFF = 1
        const val NIGHT_MODE_ON = 2
        const val NIGHT_MODE_AUTO = 3

        const val TEXT_SIZE_SMALL = 0
        const val TEXT_SIZE_NORMAL = 1
        const val TEXT_SIZE_LARGE = 2
        const val TEXT_SIZE_LARGER = 3
        const val TEXT_SIZE_SUPER = 4

        const val NOTIFICATION_PREVIEWS_ALL = 0
        const val NOTIFICATION_PREVIEWS_NAME = 1
        const val NOTIFICATION_PREVIEWS_NONE = 2

        const val NOTIFICATION_ACTION_NONE = 0
        const val NOTIFICATION_ACTION_ARCHIVE = 1
        const val NOTIFICATION_ACTION_DELETE = 2
        const val NOTIFICATION_ACTION_BLOCK = 3
        const val NOTIFICATION_ACTION_CALL = 4
        const val NOTIFICATION_ACTION_READ = 5
        const val NOTIFICATION_ACTION_REPLY = 6
        const val NOTIFICATION_ACTION_SPEAK = 7

        const val SEND_DELAY_NONE = 0
        const val SEND_DELAY_SHORT = 1
        const val SEND_DELAY_MEDIUM = 2
        const val SEND_DELAY_LONG = 3

        const val SWIPE_ACTION_NONE = 0
        const val SWIPE_ACTION_ARCHIVE = 1
        const val SWIPE_ACTION_DELETE = 2
        const val SWIPE_ACTION_BLOCK = 3
        const val SWIPE_ACTION_CALL = 4
        const val SWIPE_ACTION_READ = 5
        const val SWIPE_ACTION_UNREAD = 6
        const val SWIPE_ACTION_SPEAK = 7
        const val SWIPE_ACTION_TOGGLE_READ = 8

        const val BLOCKING_MANAGER_DEFAULT = 0
        const val BLOCKING_MANAGER_CC = 1
        const val BLOCKING_MANAGER_SIA = 2
        const val BLOCKING_MANAGER_CB = 3

        const val GLASS_COLOR_MAX = 10

        const val HEADER_ACTION_NONE = 0
        const val HEADER_ACTION_ARCHIVE = 1
        const val HEADER_ACTION_UNREAD = 2
        const val HEADER_ACTION_BLOCK = 3
        const val HEADER_ACTION_DELETE = 4

        const val SEND_SOUND_OFF = -1
        const val SEND_SOUND_DEFAULT = 0
        const val SEND_SOUND_BRIGHT = 1
        const val SEND_SOUND_GENTLE = 2
        const val SEND_SOUND_DESCENDING = 3
        const val SEND_SOUND_TRIAD = 4

        // For sendingSim, any other value being the slot of a SIM
        const val SENDING_SIM_PHONE = -2
        const val SENDING_SIM_LAST_MESSAGE = -1

        const val MESSAGE_LINK_HANDLING_BLOCK = 0
        const val MESSAGE_LINK_HANDLING_ALLOW = 1
        const val MESSAGE_LINK_HANDLING_ASK = 2

        // Automatic-backup interval, stored directly as a number of days (0 = off). The presets below
        // are just common values; the user can pick any custom day count.
        const val BACKUP_FREQUENCY_NEVER = 0
        const val BACKUP_FREQUENCY_DAILY = 1
        const val BACKUP_FREQUENCY_WEEKLY = 7

        /** For [backupKeep]: automatic backups are never deleted */
        const val BACKUP_KEEP_ALL = 0
    }

    // Internal
    val didSetReferrer = rxPrefs.getBoolean("didSetReferrer", false)
    val night = rxPrefs.getBoolean("night", false)
    val canUseSubId = rxPrefs.getBoolean("canUseSubId", true)
    val version = rxPrefs.getInteger("version", context.versionCode)
    val hasAskedForNotificationPermission = rxPrefs.getBoolean("hasAskedForNotificationPermission", false)
    val backupDirectory = rxPrefs.getObject("backupDirectory", Uri.EMPTY, UriPreferenceConverter())
    // How many days between automatic background backups (0 = off); see BACKUP_FREQUENCY_* above
    val backupFrequency = rxPrefs.getInteger("backupFrequency", BACKUP_FREQUENCY_NEVER)
    // How many automatic backups are kept, the oldest going first, or BACKUP_KEEP_ALL
    val backupKeep = rxPrefs.getInteger("backupKeep", 5)
    // The names of the backups made automatically, the only ones the limit above may delete
    val automaticBackups = rxPrefs.getStringSet("automaticBackups")
    // Write each backup as a single .zip archive instead of a folder of files (easier to transfer)
    val backupZip = rxPrefs.getBoolean("backupZip", false)

    // User configurable
    val sendAsGroup = rxPrefs.getBoolean("sendAsGroup", true)

    /** Which tone plays when a message is sent, or SEND_SOUND_OFF for silence. */
    val sendSoundId = rxPrefs.getInteger("sendSoundId", SEND_SOUND_OFF)

    /** Volume (0-100) for the tone above. */
    val sendSoundVolume = rxPrefs.getInteger("sendSoundVolume", 100)
    val nightMode = rxPrefs.getInteger("nightMode", when (Build.VERSION.SDK_INT >= 29) {
        true -> NIGHT_MODE_SYSTEM
        false -> NIGHT_MODE_OFF
    })
    val nightStart = rxPrefs.getString("nightStart", "18:00")
    val nightEnd = rxPrefs.getString("nightEnd", "6:00")
    val black = rxPrefs.getBoolean("black", false)
    val autoColor = rxPrefs.getBoolean("autoColor", true)
    val systemFont = rxPrefs.getBoolean("systemFont", false)

    /** Show the contact's photo next to incoming messages. Off lets bubbles use the full width. */
    val showAvatar = rxPrefs.getBoolean("showAvatar", true)

    /** Show a phone-number conversation title in national format (no country code), e.g. "06 ..." instead of "+33 6 ...". */
    val hideCountryCode = rxPrefs.getBoolean("hideCountryCode", false)

    /** Which action the conversation header's quick-action button performs. See HEADER_ACTION_*. */
    val headerQuickAction = rxPrefs.getInteger("headerQuickAction", HEADER_ACTION_NONE)

    /** Draw page content behind the transparent status and navigation bars (edge-to-edge). */
    val edgeToEdge = rxPrefs.getBoolean("edgeToEdge", false)

    /** Show headers, floating buttons, the side menu and sheets as glass over the content (Android 12+). */
    val glassEffect = rxPrefs.getBoolean("glassEffect", false)

    /** How much of the theme colour a glass header takes, from none to [GLASS_COLOR_MAX]. */
    val glassColor = rxPrefs.getInteger("glassColor", 0)

    /** Whether a hidden conversation says a message came in, without a name or a text, rather than nothing. */
    val hiddenNotifications = rxPrefs.getBoolean("hiddenNotifications", false)
    val showStt = rxPrefs.getBoolean("showStt", false)
    val drawerSwipe = rxPrefs.getBoolean("drawerSwipe", false)
    val showSttOffsetX = rxPrefs.getFloat("showSttOffsetX", Float.MIN_VALUE)
    val showSttOffsetY = rxPrefs.getFloat("showSttOffsetY", Float.MIN_VALUE)
    val textSize = rxPrefs.getInteger("textSize", TEXT_SIZE_NORMAL)
    val blockingManager = rxPrefs.getInteger("blockingManager", BLOCKING_MANAGER_DEFAULT)
    // Integrated blocking source (additive, on top of the manual blocklist and any external app)
    val blockSourcePhishing = rxPrefs.getBoolean("blockSourcePhishing", false)
    // Number of entries in the downloaded list, kept only to show a status without re-parsing
    val blockPhishingCount = rxPrefs.getInteger("blockPhishingCount", 0)
    val drop = rxPrefs.getBoolean("drop", false)
    val silentNotContact = rxPrefs.getBoolean("silentNotContact", false)
    // Offer a "copy code" action on notifications for SMS that carry a one-time / verification code
    val copyCodeFromNotification = rxPrefs.getBoolean("copyCodeFromNotification", true)
    val notifAction1 = rxPrefs.getInteger("notifAction1", NOTIFICATION_ACTION_READ)
    val notifAction2 = rxPrefs.getInteger("notifAction2", NOTIFICATION_ACTION_REPLY)
    val notifAction3 = rxPrefs.getInteger("notifAction3", NOTIFICATION_ACTION_NONE)
    // Stored under the keys they always had, which settings already saved and backups still carry
    val quickReply = rxPrefs.getBoolean("qkreply", Build.VERSION.SDK_INT < Build.VERSION_CODES.N)
    val quickReplyTapDismiss = rxPrefs.getBoolean("qkreplyTapDismiss", true)

    /** The SIM messages go out on in a conversation where none was picked. See SENDING_SIM_*. */
    val sendingSim = rxPrefs.getInteger("sendingSim", SENDING_SIM_PHONE)

    /** Whether a message held offers to react to it, which sends a message */
    val reactions = rxPrefs.getBoolean("reactions", false)
    val sendDelay = rxPrefs.getInteger("sendDelay", SEND_DELAY_NONE)
    val swipeRight = rxPrefs.getInteger("swipeRight", SWIPE_ACTION_READ)
    val swipeLeft = rxPrefs.getInteger("swipeLeft", SWIPE_ACTION_ARCHIVE)
    val autoEmoji = rxPrefs.getBoolean("autoEmoji", true)
    val delivery = rxPrefs.getBoolean("delivery", false)
    val signature = rxPrefs.getString("signature", "")
    val unicode = rxPrefs.getBoolean("unicode", false)
    val mobileOnly = rxPrefs.getBoolean("mobileOnly", false)
    val autoDelete = rxPrefs.getInteger("autoDelete", 0)
    val longAsMms = rxPrefs.getBoolean("longAsMms", false)
    // Automatic, meaning whatever the carrier says it accepts. A fixed figure was guesswork about
    // someone else's network: too high and the carrier refuses the message outright, too low and
    // the picture is cut down further than it ever needed to be. Where a carrier states nothing,
    // the automatic setting falls back to the same figure this used to name.
    val mmsSize = rxPrefs.getInteger("mmsSize", -1)
    val messageLinkHandling = rxPrefs.getInteger("messageLinkHandling", MESSAGE_LINK_HANDLING_ASK)
    val disableScreenshots = rxPrefs.getBoolean("disableScreenshots", false)
    val logging = rxPrefs.getBoolean("logging", false)
    val unreadAtTop = rxPrefs.getBoolean("unreadAtTop", false)

    val autoDeduplicate = rxPrefs.getBoolean("autoDeduplicateMessages", false)
    val linkIconToTheme = rxPrefs.getBoolean("linkIconToTheme", false)
    val appIconColor = rxPrefs.getInteger("appIconColor", 0xFF6A2CD0.toInt())

    /** Saved message templates, stored as a JSON array (see feature.templates.Template). */
    val templates = rxPrefs.getString("templates", "[]")

    init {
        // Migrate from old night mode preference to new one, now that we support android Q night mode
        val nightModeSummary = rxPrefs.getInteger("nightModeSummary")
        if (nightModeSummary.isSet) {
            nightMode.set(when (nightModeSummary.get()) {
                0 -> NIGHT_MODE_OFF
                1 -> NIGHT_MODE_ON
                2 -> NIGHT_MODE_AUTO
                else -> NIGHT_MODE_OFF
            })
            nightModeSummary.delete()
        }

        // Migrate from the old separate on/off toggle now that it's merged into sendSoundId itself
        val oldSendSoundEnabled = rxPrefs.getBoolean("sendSound")
        if (oldSendSoundEnabled.isSet) {
            if (!oldSendSoundEnabled.get()) sendSoundId.set(SEND_SOUND_OFF)
            oldSendSoundEnabled.delete()
        }
    }

    /** Hands the notification settings of a conversation over to the one it goes on as */
    fun moveNotificationSettings(fromThreadId: Long, toThreadId: Long) {
        fun <T : Any> move(setting: (Long) -> Preference<T>) {
            val from = setting(fromThreadId)
            if (from.isSet) setting(toThreadId).set(from.get())
            from.delete()
        }

        move(::notifications)
        move(::notificationPreviews)
        move(::wakeScreen)
        move(::vibration)
        move(::ringtone)
    }

    /**
     * Returns a stream of preference keys for changing preferences
     */
    val keyChanges: Observable<String> = rxPrefs.keyChanges

    fun theme(
        recipientId: Long = 0,
        default: Int = rxPrefs.getInteger("theme", 0xFF6A2CD0.toInt()).get()
    ): Preference<Int> {
        return when (recipientId) {
            0L -> rxPrefs.getInteger("theme", 0xFF6A2CD0.toInt())
            else -> rxPrefs.getInteger("theme_$recipientId", default)
        }
    }

    fun notifications(threadId: Long = 0): Preference<Boolean> {
        val default = rxPrefs.getBoolean("notifications", true)

        return when (threadId) {
            0L -> default
            else -> rxPrefs.getBoolean("notifications_$threadId", default.get())
        }
    }

    fun notificationPreviews(threadId: Long = 0): Preference<Int> {
        val default = rxPrefs.getInteger("notification_previews", 0)

        return when (threadId) {
            0L -> default
            else -> rxPrefs.getInteger("notification_previews_$threadId", default.get())
        }
    }

    fun wakeScreen(threadId: Long = 0): Preference<Boolean> {
        val default = rxPrefs.getBoolean("wake", false)

        return when (threadId) {
            0L -> default
            else -> rxPrefs.getBoolean("wake_$threadId", default.get())
        }
    }

    fun vibration(threadId: Long = 0): Preference<Boolean> {
        val default = rxPrefs.getBoolean("vibration", true)

        return when (threadId) {
            0L -> default
            else -> rxPrefs.getBoolean("vibration$threadId", default.get())
        }
    }

    fun ringtone(threadId: Long = 0): Preference<String> {
        val default = rxPrefs.getString("ringtone", Settings.System.DEFAULT_NOTIFICATION_URI.toString())

        return when (threadId) {
            0L -> default
            else -> rxPrefs.getString("ringtone_$threadId", default.get())
        }
    }
}
