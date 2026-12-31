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
package io.openmessages.common

import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.Telephony
import io.openmessages.BuildConfig
import io.openmessages.compat.TelephonyCompat
import io.openmessages.extensions.resourceExists
import io.openmessages.feature.settings.about.AboutActivity
import io.openmessages.feature.backup.BackupActivity
import io.openmessages.feature.blocking.BlockingActivity
import io.openmessages.feature.compose.ComposeActivity
import io.openmessages.feature.conversationmedia.ConversationMediaActivity
import io.openmessages.feature.gallery.GalleryActivity
import io.openmessages.feature.main.MainActivity
import io.openmessages.feature.messageutils.MessageUtilsActivity
import io.openmessages.feature.notificationprefs.NotificationPrefsActivity
import io.openmessages.feature.scheduled.ScheduledActivity
import io.openmessages.feature.settings.SettingsActivity
import io.openmessages.feature.templates.TemplatesActivity
import io.openmessages.manager.NotificationManager
import io.openmessages.manager.PermissionManager
import io.openmessages.model.Recipient
import io.openmessages.model.ScheduledMessage
import javax.inject.Inject
import javax.inject.Singleton
import io.openmessages.util.mime
import io.openmessages.util.note
import io.openmessages.util.noteFailure

@Singleton
class Navigator @Inject constructor(
    private val context: Context,
    private val notificationManager: NotificationManager,
    private val permissions: PermissionManager
) {

    private fun startActivity(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Only the intents meant for other apps or the system have an action
        intent.action?.let { action -> note { "opening outside the app: $action" } }
        context.startActivity(intent)
    }

    private fun startActivityExternal(intent: Intent) {
        if (intent.resolveActivity(context.packageManager) != null) {
            startActivity(intent)
        } else {
            note { "no app found for ${intent.action}, showing the chooser" }
            startActivity(Intent.createChooser(intent, null))
        }
    }

    /**
     * This won't work unless we use startActivityForResult
     */
    fun showDefaultSmsDialog(context: Activity) {
        note { "asking to become the default SMS app, Android ${Build.VERSION.SDK_INT}" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = context.getSystemService(RoleManager::class.java) as RoleManager
            val intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
            context.startActivityForResult(intent, 42389)
        } else {
            val intent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
            intent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
            context.startActivity(intent)
        }
    }

    fun showMainActivity() {
        val intent = Intent(context, MainActivity::class.java)
        startActivity(intent)
    }

    fun showCompose(
        body: String? = null,
        attachments: List<Uri>? = null,
        mode: String? = null,
        addresses: List<String>? = null
    ) {
        val intent = Intent(context, ComposeActivity::class.java)
        // Pre-fill recipients through the standard smsto: entry point (the same path external
        // "send SMS" intents use), so the composer opens straight on the conversation rather than the
        // recipient picker.
        addresses?.takeIf { it.isNotEmpty() }
            ?.let { intent.data = Uri.fromParts("smsto", it.joinToString(","), null) }
        intent.putExtra(Intent.EXTRA_TEXT, body)
        intent.putExtra("mode", mode)

        attachments
            ?.takeIf { it.isNotEmpty() }
            ?.mapNotNull {
                if (it.resourceExists(context)) it
                else null
            }
            ?.also { kept ->
                note { "new message: ${kept.size} of ${attachments.orEmpty().size} attachments still readable" }
            }
            ?.let { intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(it)) }

        startActivity(intent)
    }

    fun showCompose(scheduledMessage: ScheduledMessage) {
        val scheduledThreadId = TelephonyCompat.getOrCreateThreadId(
            context,
            scheduledMessage.recipients
        )

        val intent = Intent(context, ComposeActivity::class.java)
        intent.putExtra(Intent.EXTRA_TEXT, scheduledMessage.body)
        intent.putExtra("threadId", scheduledThreadId)
        intent.putExtra("subscriptionId", scheduledMessage.subId)
        intent.putExtra("sendAsGroup", scheduledMessage.sendAsGroup)
        intent.putExtra("scheduleDateTime", scheduledMessage.date)

        scheduledMessage.recipients
            .takeIf { it.isNotEmpty() }
            ?.let { intent.putStringArrayListExtra("addresses", ArrayList(it)) }

        scheduledMessage.attachments
            .takeIf { it.isNotEmpty() }
            ?.mapNotNull {
                val uri = Uri.parse(it)
                if (uri.resourceExists(context)) uri
                else null
            }
            ?.also { kept ->
                note {
                    "scheduled message opened: ${kept.size} of ${scheduledMessage.attachments.size} " +
                            "attachments still readable"
                }
            }
            ?.let { intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(it)) }

        startActivity(intent)
    }

    fun showConversation(threadId: Long, query: String? = null) {
        val intent = Intent(context, ComposeActivity::class.java)
                .putExtra("threadId", threadId)
                .putExtra("query", query)
        startActivity(intent)
    }

    fun showConversationMedia(threadId: Long) {
        val intent = Intent(context, ConversationMediaActivity::class.java)
        intent.putExtra("threadId", threadId)
        startActivity(intent)
    }

    fun showMedia(partId: Long) {
        val intent = Intent(context, GalleryActivity::class.java)
        intent.putExtra("partId", partId)
        startActivity(intent)
    }

    fun showBackup() {
        startActivity(Intent(context, BackupActivity::class.java))
    }

    fun showScheduled(conversationId: Long?) {
        val intent = Intent(context, ScheduledActivity::class.java)
        conversationId?.let { intent.putExtra("conversationId", it) }
        startActivity(intent)
    }

    fun showMessageUtils() {
        val intent = Intent(context, MessageUtilsActivity::class.java)
        startActivity(intent)
    }

    fun showTemplates() {
        startActivity(Intent(context, TemplatesActivity::class.java))
    }

    fun showSettings() {
        val intent = Intent(context, SettingsActivity::class.java)
        startActivity(intent)
    }

    fun showAbout() {
        val intent = Intent(context, AboutActivity::class.java)
        startActivity(intent)
    }

    fun showDeveloper() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/victor-root"))
        startActivityExternal(intent)
    }

    fun showSourceCode() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/victor-root/openmessages"))
        startActivityExternal(intent)
    }

    fun showChangelog() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/victor-root/openmessages/releases"))
        startActivityExternal(intent)
    }

    fun showLicense() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/victor-root/openmessages/blob/main/LICENSE"))
        startActivityExternal(intent)
    }

    fun showBlockedConversations() {
        val intent = Intent(context, BlockingActivity::class.java)
        startActivity(intent)
    }

    fun makePhoneCall(address: String) {
        val action = if (permissions.hasCalling()) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:$address"))
        startActivityExternal(intent)
    }

    fun showDonation() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/victor-root/openmessages"))
        startActivityExternal(intent)
    }

    fun showRating() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/victor-root/openmessages"))
                .addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY
                        or Intent.FLAG_ACTIVITY_NEW_DOCUMENT
                        or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)

        try {
            startActivityExternal(intent)
        } catch (e: ActivityNotFoundException) {
            noteFailure(e) { "opening the rating page" }
            val url = "https://github.com/victor-root/openmessages"
            startActivityExternal(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    /**
     * Launch the Play Store and display the Call Blocker listing
     */
    fun installCallBlocker() {
        val url = "https://play.google.com/store/apps/details?id=com.cuiet.blockCalls"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        startActivityExternal(intent)
    }

    /**
     * Launch the Play Store and display the Call Control listing
     */
    fun installCallControl() {
        val url = "https://play.google.com/store/apps/details?id=com.flexaspect.android.everycallcontrol"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        startActivityExternal(intent)
    }

    /**
     * Launch the Play Store and display the Should I Answer? listing
     */
    fun installSia() {
        val url = "https://play.google.com/store/apps/details?id=org.mistergroup.shouldianswer"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        startActivityExternal(intent)
    }

    fun showSupport() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/victor-root/openmessages/issues"))
        startActivityExternal(intent)
    }

    fun showInvite() = shareText("https://github.com/victor-root/openmessages/releases/latest")

    fun shareText(text: String) {
        note { "sharing a text" }
        Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text)
                .let { Intent.createChooser(it, null) }
                .let(::startActivityExternal)
    }

    /** Opens the contact of [recipient], or the form to add them */
    fun showContact(recipient: Recipient) {
        val lookupKey = recipient.contact?.lookupKey
        note { "opening a recipient: saved contact=${lookupKey != null}" }
        if (lookupKey != null) showContact(lookupKey) else addContact(recipient.address)
    }

    fun addContact(address: String) {
        val intent = Intent(Intent.ACTION_INSERT)
                .setType(ContactsContract.Contacts.CONTENT_TYPE)
                .putExtra(ContactsContract.Intents.Insert.PHONE, address)

        startActivityExternal(intent)
    }

    private fun showContact(lookupKey: String) {
        val intent = Intent(Intent.ACTION_VIEW)
                .setData(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookupKey))

        startActivityExternal(intent)
    }

    fun viewFile(uri: Uri, mimeType: String) {
        note { "opening a file of type ${mime(mimeType)}" }
        val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mimeType.lowercase())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .let { Intent.createChooser(it, null) }

        startActivityExternal(intent)
    }

    fun shareFile(uri: Uri, mimeType: String) {
        note { "sharing a file of type ${mime(mimeType)}" }
        val intent = Intent(Intent.ACTION_SEND)
                .setType(mimeType.lowercase())
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .let { Intent.createChooser(it, null) }

        startActivityExternal(intent)
    }

    fun showNotificationSettings(threadId: Long = 0) {
        val intent = Intent(context, NotificationPrefsActivity::class.java)
        intent.putExtra("threadId", threadId)
        startActivity(intent)
    }

    /**
     * Opens the system settings of the notification channel of [threadId], which must exist by then
     */
    fun showNotificationChannel(threadId: Long = 0) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelId = notificationManager.buildNotificationChannelId(threadId)
            val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            startActivity(intent)
        }
    }

    fun showExactAlarmsSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    .setData(Uri.parse("package:${context.packageName}"))
            startActivity(intent)
        }
    }

    /** Opens the system notification settings for this app, where the OS notification toggle lives. */
    fun showAppNotificationSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            startActivity(intent)
        }
    }

}
