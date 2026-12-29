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
package io.openmessages.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import dagger.android.AndroidInjection
import io.openmessages.compat.SubscriptionManagerCompat
import io.openmessages.interactor.MarkRead
import io.openmessages.interactor.SendNewMessage
import io.openmessages.manager.NotificationManager
import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.MessageRepository
import io.openmessages.util.note
import io.reactivex.rxjava3.schedulers.Schedulers
import javax.inject.Inject

class RemoteMessagingReceiver : BroadcastReceiver() {
    @Inject lateinit var conversationRepo: ConversationRepository
    @Inject lateinit var markRead: MarkRead
    @Inject lateinit var messageRepo: MessageRepository
    @Inject lateinit var notificationManager: NotificationManager
    @Inject lateinit var sendNewMessage: SendNewMessage
    @Inject lateinit var subscriptionManager: SubscriptionManagerCompat

    override fun onReceive(context: Context, intent: Intent) {
        AndroidInjection.inject(this, context)

        val remoteInput = RemoteInput.getResultsFromIntent(intent) ?: run {
            note { "reply from the notification ignored: nothing was typed in" }
            return
        }
        val bundle = intent.extras ?: run {
            note { "reply from the notification ignored: no extras" }
            return
        }

        val threadId = bundle.getLong("threadId")
        val body = remoteInput.getCharSequence("body").toString()
        note { "reply from the notification of thread $threadId" }

        // Marking it read cancels the notification, which the system refuses after a reply
        markRead.execute(listOf(threadId)) { notificationManager.dismissReplied(threadId) }

        val pendingResult = goAsync()

        // The conversation is read off the main thread, which the database does not allow
        Schedulers.io().scheduleDirect {
            val lastMessage = messageRepo.getMessagesSync(threadId).lastOrNull()
            val conversation = conversationRepo.getConversation(threadId)
            if (conversation == null) {
                note { "reply not sent: no conversation for thread $threadId" }
                pendingResult.finish()
                return@scheduleDirect
            }

            sendNewMessage.execute(
                SendNewMessage.Params(
                    subscriptionManager.activeSubscriptionInfoList
                        .firstOrNull { it.subscriptionId == lastMessage?.subId }
                        ?.subscriptionId ?: -1,
                    0,
                    conversation.recipients.map { it.address },
                    body,
                    conversation.sendAsGroup
                )
            ) { pendingResult.finish() }
        }
    }
}
