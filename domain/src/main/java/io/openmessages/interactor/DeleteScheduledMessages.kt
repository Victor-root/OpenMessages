/*
 * Copyright (C) 2025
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
import io.openmessages.repository.ScheduledMessageRepository
import io.openmessages.util.Constants
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Flowable
import timber.log.Timber
import java.io.File
import javax.inject.Inject

class DeleteScheduledMessages @Inject constructor(
    private val scheduledMessageRepo: ScheduledMessageRepository,
    private val context: Context,
) : Interactor<List<Long>>() {

    override fun buildObservable(params: List<Long>): Flowable<*> {
        return Flowable.just(Unit)
            .doOnNext {
                note { "deleting ${params.size} scheduled messages" }
                try {
                    // for each message id to delete
                    params.forEach { scheduledMessageId ->
                        // recursively delete scheduled message top level dir
                        val topDir = File(context.filesDir, "${Constants.SCHEDULED_MESSAGE_FILE_PREFIX}$scheduledMessageId")
                        topDir.exists() && topDir.deleteRecursively()
                    }
                } catch (e: Exception) {
                    Timber.e("Unable to delete scheduled messages.")
                }

                // delete the db entries
                scheduledMessageRepo.deleteScheduledMessages(params)
            }
    }
}
