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

import android.content.Context
import android.net.Uri
import io.openmessages.compat.TelephonyCompat
import io.openmessages.extensions.mapNotNull
import io.openmessages.model.Attachment
import io.openmessages.repository.ScheduledMessageRepository
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Flowable
import io.reactivex.rxjava3.kotlin.toFlowable
import javax.inject.Inject

class SendScheduledMessage @Inject constructor(
    private val context: Context,
    private val scheduledMessageRepo: ScheduledMessageRepository,
    private val deleteScheduledMessagesInteractor: DeleteScheduledMessages,
    private val sendNewMessage: SendNewMessage
) : Interactor<Long>() {

    override fun buildObservable(params: Long): Flowable<*> {
        return Flowable.just(params)
            .mapNotNull { id ->
                scheduledMessageRepo.getScheduledMessage(id).also { message ->
                    if (message == null) note { "scheduled message $id not sent: it is not in the database" }
                }
            }
            .flatMap { message ->
                note {
                    "scheduled message $params: ${message.recipients.size} recipient(s), " +
                            "${message.attachments.size} attachment(s), group ${message.sendAsGroup}"
                }
                if (message.sendAsGroup) {
                    listOf(message)
                } else {
                    message.recipients.map { recipient -> message.copy(recipients = listOf(recipient)) }
                }.toFlowable()
            }
            .map { message ->
                val threadId = TelephonyCompat.getOrCreateThreadId(context, message.recipients)
                val attachments = message.attachments.mapNotNull(Uri::parse).map { Attachment(context, it) }
                // The files are the scheduled message's own, removed with it once every copy is sent
                SendNewMessage.Params(
                    message.subId, threadId, message.recipients, message.body,
                    message.sendAsGroup, attachments, removeAttachmentFiles = false
                )
            }
            .concatMap(sendNewMessage::buildObservable)
            // Once every recipient has had their copy, not after the first: its files go with it
            .doOnComplete { deleteScheduledMessagesInteractor.execute(listOf(params)) }
    }

}
