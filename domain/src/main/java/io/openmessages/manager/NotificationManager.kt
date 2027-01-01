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
package io.openmessages.manager

import android.app.Notification
import androidx.core.app.NotificationCompat

interface NotificationManager {

    fun getForegroundNotificationForWorkersOnOlderAndroids(): Notification

    fun update(threadId: Long)

    fun notifyFailed(messageId: Long)

    fun createNotificationChannel(threadId: Long = 0L)

    fun buildNotificationChannelId(threadId: Long): String

    /** Removes the notification channel of [threadId], a conversation that no longer exists */
    fun deleteNotificationChannel(threadId: Long)

    /** Keeps the notification settings of a conversation that goes on under another id */
    fun moveSettings(fromThreadId: Long, toThreadId: Long)

    /** Removes every notification of [threadId], and its channel, which carries its name in the system's settings */
    fun removeAll(threadId: Long)

    /** Removes the notification that tells of messages in hidden conversations */
    fun cancelHidden()

    fun getNotificationForBackup(): NotificationCompat.Builder

    /** Removes the notification of a message of [threadId] that failed */
    fun cancelFailed(threadId: Long)

    /**
     * Removes the notification of [threadId] once the user has replied to it from its Reply action
     */
    fun dismissReplied(threadId: Long)

}
