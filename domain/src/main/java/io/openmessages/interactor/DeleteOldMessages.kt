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

import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.MessageRepository
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Flowable
import javax.inject.Inject

class DeleteOldMessages @Inject constructor(
    private val conversationRepo: ConversationRepository,
    private val messageRepo: MessageRepository,
    private val prefs: Preferences
) : Interactor<Unit>() {

    override fun buildObservable(params: Unit): Flowable<*> = Flowable.fromCallable {
        val maxAge = prefs.autoDelete.get().takeIf { it > 0 } ?: run {
            note { "no old message deleted: automatic deletion is off" }
            return@fromCallable
        }
        val counts = messageRepo.getOldMessageCounts(maxAge)

        note {
            "Deleting ${counts.values.sum()} messages older than $maxAge days " +
                    "from ${counts.keys.size} conversations"
        }
        messageRepo.deleteOldMessages(maxAge)
        conversationRepo.updateConversations(counts.keys)
    }

}
