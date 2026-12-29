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
import io.openmessages.interactor.ActionDelayedMessage
import io.openmessages.util.note
import javax.inject.Inject

class SendDelayedMessageReceiver : BroadcastReceiver() {
    companion object {
        const val MESSAGE_ID_EXTRA = "messageId"
    }

    @Inject lateinit var actionDelayedMessage: ActionDelayedMessage

    override fun onReceive(context: Context, intent: Intent) {
        AndroidInjection.inject(this, context)

        intent.extras?.getLong(MESSAGE_ID_EXTRA)?.takeIf { it > 0 }
            ?.let { messageId ->
                note { "delayed send of message $messageId is due" }
                val result = goAsync()
                actionDelayedMessage.execute(
                    ActionDelayedMessage.Params(messageId, ActionDelayedMessage.Action.Send)
                ) { result.finish() }

            } ?: note { "delayed send alarm ignored: it names no message" }
    }

}
