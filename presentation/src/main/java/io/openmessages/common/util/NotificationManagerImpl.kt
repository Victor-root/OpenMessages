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
package io.openmessages.common.util

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.app.TaskStackBuilder
import androidx.core.content.getSystemService
import com.bumptech.glide.Glide
import io.openmessages.R
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.fromRecipient
import io.openmessages.common.util.extensions.listIntent
import io.openmessages.common.util.extensions.localiseSummary
import io.openmessages.common.util.extensions.toPerson
import io.openmessages.extensions.isImage
import io.openmessages.feature.compose.ComposeActivity
import io.openmessages.feature.main.MainActivity
import io.openmessages.feature.quickreply.QuickReplyActivity
import io.openmessages.manager.ActiveConversationManager
import io.openmessages.manager.PermissionManager
import io.openmessages.manager.ShortcutManager
import io.openmessages.mapper.CursorToPartImpl
import io.openmessages.receiver.BlockThreadReceiver
import io.openmessages.receiver.CopyCodeReceiver
import io.openmessages.receiver.DeleteMessagesReceiver
import io.openmessages.receiver.MessageMarkReceiver
import io.openmessages.receiver.RemoteMessagingReceiver
import io.openmessages.receiver.SpeakThreadsReceiver
import io.openmessages.repository.ContactRepository
import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.MessageRepository
import io.openmessages.util.DisplayNames
import io.openmessages.util.OtpCodeExtractor
import io.openmessages.util.PhoneNumberUtils
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.openmessages.util.tryOrNull
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import androidx.core.net.toUri
import io.openmessages.receiver.ResendMessageReceiver

@Singleton
class NotificationManagerImpl @Inject constructor(
    private val displayNames: DisplayNames,
    private val context: Context,
    private val colors: Colors,
    private val conversationRepo: ConversationRepository,
    private val prefs: Preferences,
    private val messageRepo: MessageRepository,
    private val permissions: PermissionManager,
    private val phoneNumberUtils: PhoneNumberUtils,
    private val contactRepo: ContactRepository,
    private val shortcutManager: ShortcutManager,
    private val activeConversationManager: ActiveConversationManager
) : io.openmessages.manager.NotificationManager {

    companion object {
        const val DEFAULT_CHANNEL_ID = "notifications_default"
        const val BACKUP_RESTORE_CHANNEL_ID = "notifications_backup_restore"
        const val RECEIVING_WORKER_CHANNEL_ID = "notifications_receiving_worker"
        private const val DIRECT_REPLY_DISMISS_DELAY_MS = 1000L

        /** Sets the notification of a failed message apart from the one of its conversation */
        private const val FAILED_NOTIFICATION_OFFSET = 100000

        /** The one notification of all the hidden conversations, away from the ids of the others */
        private const val HIDDEN_NOTIFICATION_ID = -1

        val MARK_TYPE_COUNT = MessageMarkReceiver.MarkType.values().size

        val VIBRATE_PATTERN = longArrayOf(0, 200, 0, 200)
    }

    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        // Make sure the default channel has been initialized
        createNotificationChannel()
    }

    /**
     * In order to not have conflicting pending intents for the same receiver,
     * let's generate one for each type of marking action.
     */
    fun MessageMarkReceiver.MarkType.getRequestCode(threadId: Long): Int {
        return threadId.toInt() * MARK_TYPE_COUNT + ordinal
    }

    // Required for running workers on Android 12 and older
    override fun getForegroundNotificationForWorkersOnOlderAndroids() =
        NotificationCompat.Builder(context, RECEIVING_WORKER_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notification_foreground_worker_title))
            .setContentText(context.getString(R.string.notification_foreground_worker_text))
            .setShowWhen(false)
            .setWhen(System.currentTimeMillis())
            .setSmallIcon(R.drawable.ic_notification_worker)
            .setColor(colors.theme().theme)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .build()

    /**
     * Updates the notification for a particular conversation
     */
    override fun update(threadId: Long) {
        val messages = messageRepo.getUnreadUnseenMessages(threadId)

        // If there are no messages to be displayed, make sure that the notification is dismissed,
        // whether the conversation still notifies or not: it may have when this one was shown, and
        // a failed message is notified either way
        if (messages.isEmpty()) {
            note {
                "thread $threadId: no notification, nothing unread or unseen (conversation on screen: " +
                        "${activeConversationManager.getActiveConversation() == threadId}), any shown one cleared"
            }
            notificationManager.cancel(threadId.toInt())
            cancelFailed(threadId)
            return
        }

        // If notifications are disabled, don't show any
        if (!prefs.notifications(threadId).get()) {
            note { "thread $threadId: no notification, turned off in the settings" }
            return
        }

        if (!permissions.hasNotifications()) {
            Timber.w("Cannot update notification because we don't have the notification permission")
            return
        }

        val conversation = conversationRepo.getConversation(threadId) ?: run {
            note { "thread $threadId: no notification, no such conversation in the database" }
            return
        }
        if (conversation.hidden) {
            notifyHidden(threadId, R.drawable.ic_notification, newMessagesText(messages.size))
            return
        }

        val lastRecipient = conversation.lastMessage?.let { lastMessage ->
            conversation.recipients.find { recipient ->
                phoneNumberUtils.compare(recipient.address, lastMessage.address)
            }
        } ?: conversation.recipients.firstOrNull()

        val contentIntent = Intent(context, ComposeActivity::class.java).putExtra("threadId", threadId)
        val taskStackBuilder = TaskStackBuilder.create(context)
                .addParentStack(ComposeActivity::class.java)
                .addNextIntent(contentIntent)
        val contentPI = taskStackBuilder.getPendingIntent(threadId.toInt(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val seenIntent = Intent(context, MessageMarkReceiver::class.java)
            .putExtra("threadId", threadId)
            .putExtra("type", MessageMarkReceiver.MarkType.Seen.ordinal)
        val seenPI = PendingIntent.getBroadcast(
            context,
            MessageMarkReceiver.MarkType.Seen.getRequestCode(threadId),
            seenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val ringtone = ringtone(threadId)
                ?.also { uri ->
                    // https://commonsware.com/blog/2016/09/07/notifications-sounds-android-7p0-aggravation.html
                    context.grantUriPermission("com.android.systemui", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

        val notification = NotificationCompat.Builder(context, getChannelIdForNotification(threadId))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setColor(colors.theme(lastRecipient).theme)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setSmallIcon(R.drawable.ic_notification)
                .setNumber(messages.size)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentPI)
                .setDeleteIntent(seenPI)
                .setLights(Color.WHITE, 500, 2000)
                .setWhen(conversation.lastMessage?.date ?: System.currentTimeMillis())
                .setVibrate(if (prefs.vibration(threadId).get()) VIBRATE_PATTERN else longArrayOf(0))

        // if preference set to silence notifications if no recipients in contacts
        if (prefs.silentNotContact.get() && run {
            val msgRecipientNumbers = conversation.recipients.map { it.address }

            // true if any message recipients are in device's contacts
            !contactRepo
                .getUnmanagedAllContacts()
                .flatMap { it.numbers }
                .map { it.address }
                .any { contactNumber ->
                    msgRecipientNumbers.any { phoneNumberUtils.compare(contactNumber, it) }
                }
        }) {
            note { "thread $threadId: silent notification, nobody in it is in the contacts (setting on)" }
            notification.setSilent(true)
        } else
            notification.setSound(ringtone)

    // Tell the notification if it's a group message
        val me = Person.Builder().setName(context.getString(R.string.notification_me)).build()
        val messagingStyle = NotificationCompat.MessagingStyle(me)
        if (conversation.recipients.size >= 2) {
            messagingStyle.isGroupConversation = true
            messagingStyle.conversationTitle = displayNames.of(conversation)
        }

        // Add the messages to the notification
        messages.forEach { message ->
            val person = Person.Builder()

            if (!message.isMe()) {
                val recipient = conversation.recipients.find { recipient ->
                    phoneNumberUtils.compare(recipient.address, message.address)
                }

                if(recipient != null)
                    person.fromRecipient(recipient, context, colors, displayNames)
            }

            val summary = context.localiseSummary(message.getSummary())
            NotificationCompat.MessagingStyle.Message(summary, message.date, person.build()).apply {
                message.parts.firstOrNull { it.isImage() }?.let { part ->
                    setData(part.type, ContentUris.withAppendedId(CursorToPartImpl.CONTENT_URI, part.id))
                }
                messagingStyle.addMessage(this)
            }
        }

        // remove system generated contextual actions (they're generated from message links) unless
        // the user has explicitly set to allow message links
        notification.setAllowSystemGeneratedContextualActions(
            (prefs.messageLinkHandling.get() == Preferences.MESSAGE_LINK_HANDLING_ALLOW)
        )

        // Set the large icon
        val avatar = conversation.recipients.takeIf { it.size == 1 }
                ?.first()?.contact?.photoUri
                ?.let { photoUri ->
                    Glide.with(context)
                            .asBitmap()
                            .circleCrop()
                            .load(photoUri)
                            .submit(64.dpToPx(context), 64.dpToPx(context))
                }
                ?.let { futureGet -> tryOrNull(false) { futureGet.get() } }

        // Bind the notification contents based on the notification preview mode
        when (prefs.notificationPreviews(threadId).get()) {
            Preferences.NOTIFICATION_PREVIEWS_ALL -> {
                notification
                        .setLargeIcon(avatar)
                        .setStyle(messagingStyle)
            }

            Preferences.NOTIFICATION_PREVIEWS_NAME -> {
                notification
                        .setLargeIcon(avatar)
                        .setContentTitle(displayNames.of(conversation))
                        .setContentText(newMessagesText(messages.size))
            }

            Preferences.NOTIFICATION_PREVIEWS_NONE -> {
                notification
                        .setContentTitle(context.getString(R.string.app_name))
                        .setContentText(newMessagesText(messages.size))
            }
        }

        // Add all of the people from this conversation to the notification, so that the system can
        // appropriately bypass DND mode
        conversation.recipients.forEach { recipient ->
            notification.addPerson(recipient.toPerson(context, colors, displayNames))
        }

        // Offer to copy a one-time / verification code straight from the notification when one is
        // detected in the newest unread message and the option is on. Added first so it's the most
        // prominent action (auth codes are usually acted on immediately).
        val code = if (!prefs.copyCodeFromNotification.get()) null else
            messages.sortedByDescending { it.date }
                .mapNotNull { OtpCodeExtractor.extract(it.body) }
                .firstOrNull()
        if (code != null) {
            val intent = Intent(context, CopyCodeReceiver::class.java)
                .putExtra(CopyCodeReceiver.EXTRA_CODE, code)
            val pi = PendingIntent.getBroadcast(
                context,
                "copyCode$threadId".hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            notification.addAction(NotificationCompat.Action.Builder(
                R.drawable.ic_content_copy_black_24dp,
                context.getString(R.string.notification_copy_code),
                pi).build())
        }

        // Add the action buttons
        val actionLabels = context.resources.getStringArray(R.array.notification_actions)
        listOf(prefs.notifAction1, prefs.notifAction2, prefs.notifAction3)
                .map { preference -> preference.get() }
                .distinct()
                // A code comes from a sender nobody answers, and Reply would only crowd its buttons
                .filterNot { action -> code != null && action == Preferences.NOTIFICATION_ACTION_REPLY }
                .also { actions -> note { "thread $threadId: notification buttons ${actions.map(::actionName)}" } }
                .mapNotNull { action ->
                    when (action) {
                        Preferences.NOTIFICATION_ACTION_ARCHIVE -> {
                            val intent = Intent(context, MessageMarkReceiver::class.java)
                                .putExtra("threadId", threadId)
                                .putExtra("type", MessageMarkReceiver.MarkType.Archived.ordinal)
                            val pi = PendingIntent.getBroadcast(
                                context,
                                MessageMarkReceiver.MarkType.Archived.getRequestCode(threadId),
                                intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_archive_white_24dp, actionLabels[action], pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_ARCHIVE).build()
                        }

                        Preferences.NOTIFICATION_ACTION_DELETE -> {
                            val messageIds = messages.map { it.id }.toLongArray()
                            val intent = Intent(context, DeleteMessagesReceiver::class.java)
                                    .putExtra("threadId", threadId)
                                    .putExtra("messageIds", messageIds)
                            val pi = PendingIntent.getBroadcast(context, threadId.toInt(), intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_delete_white_24dp, actionLabels[action], pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_DELETE).build()
                        }

                        Preferences.NOTIFICATION_ACTION_BLOCK -> {
                            val intent = Intent(context, BlockThreadReceiver::class.java).putExtra("threadId", threadId)
                            val pi = PendingIntent.getBroadcast(context, threadId.toInt(), intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_block_white_24dp, actionLabels[action], pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MUTE).build()
                        }

                        Preferences.NOTIFICATION_ACTION_READ -> {
                            val intent = Intent(context, MessageMarkReceiver::class.java)
                                .putExtra("threadId", threadId)
                                .putExtra("type", MessageMarkReceiver.MarkType.Read.ordinal)
                            val pi = PendingIntent.getBroadcast(
                                context,
                                MessageMarkReceiver.MarkType.Read.getRequestCode(threadId),
                                intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            // Shorter than in the settings, as three buttons share a notification's width
                            NotificationCompat.Action.Builder(R.drawable.ic_check_white_24dp,
                                    context.getString(R.string.notification_action_read), pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).build()
                        }

                        Preferences.NOTIFICATION_ACTION_REPLY -> {
                            if (Build.VERSION.SDK_INT >= 24) {
                                getReplyAction(threadId)
                            } else {
                                val intent = Intent(context, QuickReplyActivity::class.java).putExtra("threadId", threadId)
                                val pi = PendingIntent.getActivity(context, threadId.toInt(), intent,
                                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                                NotificationCompat.Action
                                        .Builder(R.drawable.ic_reply_white_24dp, actionLabels[action], pi)
                                        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).build()
                            }
                        }

                        Preferences.NOTIFICATION_ACTION_CALL -> {
                            val address = conversation.recipients[0].address
                            val intentAction = if (permissions.hasCalling()) Intent.ACTION_CALL else Intent.ACTION_DIAL
                            val intent = Intent(intentAction, "tel:$address".toUri())
                            val pi = PendingIntent.getActivity(context, threadId.toInt(), intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_call_white_24dp, actionLabels[action], pi)
                                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_CALL).build()
                        }

                        Preferences.NOTIFICATION_ACTION_SPEAK -> {
                            val intent = Intent(context, SpeakThreadsReceiver::class.java).putExtra("threadId", threadId)
                            // One per conversation, or every notification and the widget would share
                            // the last conversation's, as the same intent to Android
                            val pi = PendingIntent.getBroadcast(context, threadId.toInt(), intent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                            NotificationCompat.Action.Builder(R.drawable.ic_speaker_black_24dp, actionLabels[action], pi)
                                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_NONE).build()
                        }

                        else -> null
                    }
                }
                .forEach { notification.addAction(it) }

        // From Android 10 the system refuses to open an activity from the background
        if (prefs.quickReply.get() && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            notification.priority = NotificationCompat.PRIORITY_DEFAULT

            val intent = Intent(context, QuickReplyActivity::class.java)
                    .putExtra("threadId", threadId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            context.startActivity(intent)
            note { "thread $threadId: quick reply window opened" }
        }
        val sc = shortcutManager.getOrCreateShortcut(threadId)
        notification.setShortcutInfo(sc)
        notificationManager.notify(threadId.toInt(), notification.build())
        note {
            "thread $threadId: notification posted, unread=${messages.size}, people=${conversation.recipients.size}, " +
                    "previews=${previewName(prefs.notificationPreviews(threadId).get())}, sound picked=${ringtone != null}, " +
                    "picture=${avatar != null}, copy code button=${code != null}, " +
                    notificationState(getChannelIdForNotification(threadId))
        }

        // Wake screen
        if (prefs.wakeScreen(threadId).get()) {
            context.getSystemService<PowerManager>()?.let { powerManager ->
                if (!powerManager.isInteractive) {
                    // Nothing has replaced it for lighting the screen from outside an activity
                    @Suppress("DEPRECATION")
                    val flags = PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
                    val wakeLock = powerManager.newWakeLock(flags, context.packageName)
                    wakeLock.acquire(5000)
                    note { "screen woken for the notification of thread $threadId" }
                }
            }
        }
    }

    private fun newMessagesText(count: Int): String =
        context.resources.getQuantityString(R.plurals.notification_new_messages, count, count)

    private fun previewName(preview: Int) = listOf("all", "name", "none").getOrElse(preview) { "unknown" }

    private fun actionName(action: Int) =
        listOf("none", "archive", "delete", "block", "call", "read", "reply", "speak").getOrElse(action) { "unknown" }

    /** What of the phone's own settings decides over the app's: a channel of importance 0 is blocked */
    private fun notificationState(channelId: String): String {
        val app = NotificationManagerCompat.from(context)
        val allowed = "app allowed=${app.areNotificationsEnabled()}"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return allowed
        val channel = notificationManager.getNotificationChannel(channelId)
            ?: return "$allowed, channel $channelId missing"
        return "$allowed, channel $channelId importance=${channel.importance}, sound=${channel.sound != null}, " +
                "vibrate=${channel.shouldVibrate()}, do not disturb filter=" +
                "${notificationManager.currentInterruptionFilter}"
    }

    /**
     * Says something happened in a hidden conversation, if the user wants to be told at all, without
     * anything that gives away which. It is no messaging notification either, or a car or a watch
     * would offer to read it out and answer it. The journal tells it as for any other conversation,
     * with notifications off or without previews.
     */
    private fun notifyHidden(threadId: Long, @DrawableRes icon: Int, text: String) {
        if (!prefs.hiddenNotifications.get() || !permissions.hasNotifications()) {
            note { "thread $threadId: no notification, turned off in the settings" }
            return
        }

        val contentIntent = context.listIntent(MainActivity::class.java.name)
            .putExtra("screen", "hidden")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val contentPI = PendingIntent.getActivity(context, HIDDEN_NOTIFICATION_ID, contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        notificationManager.notify(HIDDEN_NOTIFICATION_ID, NotificationCompat.Builder(context, DEFAULT_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setColor(colors.theme().theme)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setSmallIcon(icon)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPI)
            .setSound(ringtone(0))
            .setLights(Color.WHITE, 500, 2000)
            .setVibrate(if (prefs.vibration(0).get()) VIBRATE_PATTERN else longArrayOf(0))
            .build())
        note { "thread $threadId: notification posted, previews=none, " + notificationState(DEFAULT_CHANNEL_ID) }
    }

    override fun notifyFailed(messageId: Long) {
        val message = messageRepo.getMessage(messageId)

        if (message == null || !message.isFailedMessage()) {
            note { "failed message $messageId: no notification, gone or no longer failed" }
            return
        }

        // The conversation on screen already shows it failed, next to its button to send it again
        if (activeConversationManager.getActiveConversation() == message.threadId) {
            note { "failed message $messageId: no notification, its conversation is on screen" }
            return
        }

        val conversation = conversationRepo.getConversation(message.threadId) ?: run {
            note { "failed message $messageId: no notification, no such conversation in the database" }
            return
        }
        if (conversation.hidden) {
            notifyHidden(message.threadId, R.drawable.ic_notification_failed,
                context.getString(R.string.notification_message_failed_title))
            return
        }

        val lastRecipient = conversation.lastMessage?.let { lastMessage ->
            conversation.recipients.find { recipient ->
                phoneNumberUtils.compare(recipient.address, lastMessage.address)
            }
        } ?: conversation.recipients.firstOrNull()

        // Everything below identifies the *conversation*: the screen to open, the notification id,
        // its channel and its ringtone. Only the resend action uses the message id.
        val threadId = conversation.id

        val contentIntent = Intent(context, ComposeActivity::class.java).putExtra("threadId", threadId)
        val taskStackBuilder = TaskStackBuilder.create(context)
            .addParentStack(ComposeActivity::class.java)
            .addNextIntent(contentIntent)
        val contentPI = taskStackBuilder.getPendingIntent(threadId.toInt(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        //Action for resending a failed message
        val resendIntent = Intent(context, ResendMessageReceiver::class.java).apply {
            putExtra("id", message.id)
        }
        val resendPendingIntent = PendingIntent.getBroadcast(
            context,
            message.id.toInt(),
            resendIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val resendAction = NotificationCompat.Action.Builder(
            R.drawable.ic_send_black_24dp,
            context.getString(R.string.notification_message_failed_action),
            resendPendingIntent
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_NONE)
            .build()

        val notification = NotificationCompat.Builder(context, getChannelIdForNotification(threadId))
                .setContentTitle(context.getString(R.string.notification_message_failed_title))
                .setContentText(context.getString(R.string.notification_message_failed_text, displayNames.of(conversation)))
                .addAction(resendAction)
                .setColor(colors.theme(lastRecipient).theme)
                .setPriority(NotificationManagerCompat.IMPORTANCE_MAX)
                .setSmallIcon(R.drawable.ic_notification_failed)
                .setAutoCancel(true)
                .setContentIntent(contentPI)
                .setSound(ringtone(threadId))
                .setLights(Color.WHITE, 500, 2000)
                .setVibrate(if (prefs.vibration(threadId).get()) VIBRATE_PATTERN else longArrayOf(0))

        notificationManager.notify(failedNotificationId(threadId), notification.build())
        note {
            "thread $threadId: failed message $messageId notified, " +
                    notificationState(getChannelIdForNotification(threadId))
        }
    }

    /** A conversation's sound, or none if "None" was picked: as no preference can be null, it is stored empty */
    private fun ringtone(threadId: Long): Uri? = prefs.ringtone(threadId).get().takeIf { it.isNotEmpty() }?.let(Uri::parse)

    private fun getReplyAction(threadId: Long): NotificationCompat.Action {
        val replyIntent = Intent(context, RemoteMessagingReceiver::class.java).putExtra("threadId", threadId)
        val replyPI = PendingIntent.getBroadcast(context, threadId.toInt(), replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)

        val title = context.resources.getStringArray(R.array.notification_actions)[
                Preferences.NOTIFICATION_ACTION_REPLY]
        val responseSet = context.resources.getStringArray(R.array.quick_responses)
        val remoteInput = RemoteInput.Builder("body")
                .setLabel(title)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            remoteInput.setChoices(responseSet)
        }

        return NotificationCompat.Action.Builder(R.drawable.ic_reply_white_24dp, title, replyPI)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .addRemoteInput(remoteInput.build())
                .build()
    }

    /**
     * Creates a notification channel for the given conversation
     */
    override fun createNotificationChannel(threadId: Long) {

        // Only proceed if the android version supports notification channels
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }

        val channels: List<NotificationChannel> = when (threadId) {
            0L -> listOf(
                NotificationChannel(
                    DEFAULT_CHANNEL_ID,
                    context.getString(R.string.launcher_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    enableLights(true)
                    lightColor = Color.WHITE
                    enableVibration(true)
                    vibrationPattern = VIBRATE_PATTERN
                },
                NotificationChannel(
                    RECEIVING_WORKER_CHANNEL_ID,
                    context.getString(R.string.notification_foreground_worker_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    enableLights(false)
                    enableVibration(false)
                },
            )

            else -> {
                if (getNotificationChannel(threadId) != null) return
                val conversation = conversationRepo.getConversation(threadId) ?: return
                val channelId = buildNotificationChannelId(threadId)
                val title = displayNames.of(conversation)
                listOf(
                    NotificationChannel(channelId, title, NotificationManager.IMPORTANCE_HIGH).apply {
                        enableLights(true)
                        lightColor = Color.WHITE
                        enableVibration(true)
                        vibrationPattern = VIBRATE_PATTERN
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                        setSound(ringtone(0), AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build())
                    }
                )
            }
        }

        for (channel in channels)
            notificationManager.createNotificationChannel(channel)
        if (threadId != 0L) note { "thread $threadId: own notification channel created" }
    }

    /**
     * Returns the notification channel for the given conversation, or null if it doesn't exist
     */
    private fun getNotificationChannel(threadId: Long): NotificationChannel? {
        val channelId = buildNotificationChannelId(threadId)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return notificationManager.notificationChannels
                    .find { channel -> channel.id == channelId }
        }

        return null
    }

    /**
     * Returns the channel id that should be used for a notification based on the threadId
     *
     * If a notification channel for the conversation exists, use the id for that. Otherwise return
     * the default channel id
     */
    private fun getChannelIdForNotification(threadId: Long): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return getNotificationChannel(threadId)?.id ?: DEFAULT_CHANNEL_ID
        }

        return DEFAULT_CHANNEL_ID
    }

    /**
     * Formats a notification channel id for a given thread id, whether the channel exists or not
     */
    override fun deleteNotificationChannel(threadId: Long) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || threadId == 0L) return
        notificationManager.deleteNotificationChannel(buildNotificationChannelId(threadId))
    }

    override fun moveSettings(fromThreadId: Long, toThreadId: Long) {
        prefs.moveNotificationSettings(fromThreadId, toThreadId)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val previous = getNotificationChannel(fromThreadId) ?: return
        notificationManager.createNotificationChannel(
            NotificationChannel(buildNotificationChannelId(toThreadId), previous.name, previous.importance).apply {
                setSound(previous.sound, previous.audioAttributes)
                vibrationPattern = previous.vibrationPattern
                enableVibration(previous.shouldVibrate())
                lightColor = previous.lightColor
                enableLights(previous.shouldShowLights())
                lockscreenVisibility = previous.lockscreenVisibility
                setShowBadge(previous.canShowBadge())
            }
        )
        deleteNotificationChannel(fromThreadId)
        note { "notification channel of thread $fromThreadId moved to thread $toThreadId" }
    }

    override fun buildNotificationChannelId(threadId: Long): String {
        return when (threadId) {
            0L -> DEFAULT_CHANNEL_ID
            else -> "notifications_$threadId"
        }
    }

    override fun getNotificationForBackup(): NotificationCompat.Builder {
        if (Build.VERSION.SDK_INT >= 26) {
            val name = context.getString(R.string.backup_notification_channel_name)
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(BACKUP_RESTORE_CHANNEL_ID, name, importance)
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }

        return NotificationCompat.Builder(context, BACKUP_RESTORE_CHANNEL_ID)
                .setContentTitle(context.getString(R.string.backup_restoring))
                .setShowWhen(false)
                .setWhen(System.currentTimeMillis()) // Set this anyway in case it's shown
                .setSmallIcon(R.drawable.ic_file_download_black_24dp)
                .setColor(colors.theme().theme)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setProgress(0, 0, true)
                .setOngoing(true)
    }

    override fun cancelFailed(threadId: Long) {
        notificationManager.cancel(failedNotificationId(threadId))
    }

    override fun removeAll(threadId: Long) {
        notificationManager.cancel(threadId.toInt())
        cancelFailed(threadId)
        deleteNotificationChannel(threadId)
    }

    override fun cancelHidden() = notificationManager.cancel(HIDDEN_NOTIFICATION_ID)

    private fun failedNotificationId(threadId: Long) = threadId.toInt() + FAILED_NOTIFICATION_OFFSET

    /**
     * From Android 15 the system holds on to a notification the user replied to from its Reply
     * action, and refuses to let the app cancel it until the app posts it again. A cancel, or a
     * timeout, that lands before the new post is in place still meets the held one and is refused,
     * so the one shown is posted again set to time out a second later, once it has replaced the held
     * one, and the system then removes it itself.
     */
    override fun dismissReplied(threadId: Long) {
        val id = threadId.toInt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val shown = notificationManager.activeNotifications.firstOrNull { active -> active.id == id }
            if (shown != null) {
                val expiring = Notification.Builder.recoverBuilder(context, shown.notification)
                    .setOnlyAlertOnce(true)
                    .setTimeoutAfter(DIRECT_REPLY_DISMISS_DELAY_MS)
                    .build()
                notificationManager.notify(id, expiring)
                note { "thread $threadId: replied from the notification, posted again to expire" }
                return
            }
        }
        notificationManager.cancel(id)
        note { "thread $threadId: replied from the notification, cleared" }
    }

}
