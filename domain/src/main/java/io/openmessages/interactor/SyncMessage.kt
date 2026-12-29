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

import android.net.Uri
import io.openmessages.extensions.mapNotNull
import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.SyncRepository
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Flowable
import javax.inject.Inject

class SyncMessage @Inject constructor(
    private val conversationRepo: ConversationRepository,
    private val syncManager: SyncRepository,
    private val updateBadge: UpdateBadge
) : Interactor<SyncMessage.Params>() {

    data class Params(val uri: Uri, val messageId: Long = 0)

    override fun buildObservable(params: Params): Flowable<*> {
        return Flowable.just(params)
            .mapNotNull {
                syncManager.syncMessage(it.uri, it.messageId).also { message ->
                    if (message == null) note { "nothing taken in from the changed message" }
                    else note { "changed message taken in as ${message.id} on thread ${message.threadId}" }
                }
            }
            .doOnNext { message ->
                conversationRepo.getOrCreateConversation(message.threadId)
                conversationRepo.updateConversations(listOf(message.threadId))
            }
            .flatMap { updateBadge.buildObservable(Unit) } // Update the badge
    }

}