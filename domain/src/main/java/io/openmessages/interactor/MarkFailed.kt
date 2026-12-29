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
import io.openmessages.repository.MessageRepository
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Flowable
import javax.inject.Inject

class MarkFailed @Inject constructor(
    private val messageRepo: MessageRepository,
    private val notificationManager: NotificationManager
) : Interactor<MarkFailed.Params>() {
    data class Params(val messageId: Long, val resultCode: Int)

    override fun buildObservable(params: Params): Flowable<Unit> =
        Flowable.just(Unit)
            .doOnNext {
                if (messageRepo.markFailed(params.messageId, params.resultCode))
                    notificationManager.notifyFailed(params.messageId)
                else
                    note { "no failure notification for message ${params.messageId}: nothing newly failed" }
            }

}