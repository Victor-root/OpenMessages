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
package io.openmessages.interactor

import io.openmessages.manager.NotificationManager
import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.MessageRepository
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Flowable
import javax.inject.Inject

class SendExistingMessage @Inject constructor(
    private val conversationRepo: ConversationRepository,
    private val messageRepo: MessageRepository,
    private val notificationManager: NotificationManager
) : Interactor<Long>() {
    override fun buildObservable(params: Long): Flowable<Long> =
        Flowable.just(params)
            .doOnNext { messageId ->
                // Sent to several people separately, it failed in the conversation of each of them
                (listOfNotNull(messageRepo.getMessage(messageId)) + messageRepo.getCopies(messageId))
                    .forEach { message -> notificationManager.cancelFailed(message.threadId) }

                // An MMS is sent again as a new message in place of the failed one, which its
                // conversation has to be pointed at to stay in the list
                val sent = messageRepo.sendMessage(messageId)
                note { "message $messageId sent again as ${sent.map { message -> message.id }}" }
                conversationRepo.updateConversations(sent.map { message -> message.threadId }.distinct())
            }
}
