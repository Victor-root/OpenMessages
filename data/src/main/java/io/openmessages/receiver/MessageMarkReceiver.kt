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
import dagger.android.AndroidInjection
import io.openmessages.interactor.MarkArchived
import io.openmessages.interactor.MarkSeen
import io.openmessages.interactor.MarkRead
import io.openmessages.util.note
import timber.log.Timber
import javax.inject.Inject

class MessageMarkReceiver : BroadcastReceiver() {
    enum class MarkType {
        Seen,
        Read,
        Archived
    }

    @Inject lateinit var markSeen: MarkSeen
    @Inject lateinit var markRead: MarkRead
    @Inject lateinit var markArchived: MarkArchived

    override fun onReceive(context: Context, intent: Intent) {
        AndroidInjection.inject(this, context)

        note { "mark asked from a notification" }

        intent.getLongExtra("threadId", 0).takeIf { it > 0 }?.let { threadId ->
            intent.getIntExtra("type", -1).takeIf { it >= 0 }?.let { type ->
                val pendingResult = goAsync()
                note { "marking thread $threadId: ${MarkType.values().getOrNull(type)}" }
                when (type) {
                    MarkType.Seen.ordinal -> markSeen.execute(threadId) {
                        pendingResult.finish()
                    }

                    MarkType.Read.ordinal -> markRead.execute(listOf(threadId)) {
                        pendingResult.finish()
                    }

                    MarkType.Archived.ordinal -> markArchived.execute(listOf(threadId)) {
                        pendingResult.finish()
                    }
                }
            } ?:let { Timber.e("didn't get a valid type") }
        } ?:let { Timber.e("didn't get a valid thread id") }
    }

}