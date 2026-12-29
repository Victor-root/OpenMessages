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

import io.openmessages.manager.AlarmManager
import io.openmessages.repository.ScheduledMessageRepository
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Flowable
import javax.inject.Inject

class UpdateScheduledMessageAlarms @Inject constructor(
    private val alarmManager: AlarmManager,
    private val scheduledMessageRepo: ScheduledMessageRepository,
    private val sendScheduledMessage: SendScheduledMessage
) : Interactor<Unit>() {

    override fun buildObservable(params: Unit): Flowable<*> {
        return Flowable.just(params)
                .map { scheduledMessageRepo.getScheduledMessagesSnapshot() } // Get all the scheduled messages
                .map { it.map { message -> Pair(message.id, message.date) } } // Keep only what the alarms need
                .doOnNext { messages -> note { "${messages.size} scheduled message alarms to set" } }
                .flatMap { messages -> Flowable.fromIterable(messages) } // Turn the list into a stream
                .doOnNext { (id, date) ->
                    alarmManager.setAlarm(date, alarmManager.getScheduledMessageIntent(id)) // Create alarm
                }
                .filter { (_, date) -> date < System.currentTimeMillis() } // Filter messages that should have already been sent
                .doOnNext { (id, _) -> note { "scheduled message $id is overdue, sending it now" } }
                .flatMap { (id, _) -> sendScheduledMessage.buildObservable(id) } // Send them
    }

}