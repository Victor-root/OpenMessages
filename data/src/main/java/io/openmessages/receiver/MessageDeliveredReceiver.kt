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

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Sms
import android.telephony.SmsMessage
import dagger.android.AndroidInjection
import io.openmessages.data.BuildConfig
import io.openmessages.interactor.MarkDelivered
import io.openmessages.interactor.MarkDeliveryFailed
import io.openmessages.util.tryOrNull
import timber.log.Timber
import javax.inject.Inject

class MessageDeliveredReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_OPENMESSAGES_MESSAGE_ID = "messageId"
    }

    @Inject lateinit var markDelivered: MarkDelivered
    @Inject lateinit var markDeliveryFailed: MarkDeliveryFailed

    override fun onReceive(context: Context, intent: Intent) {
        AndroidInjection.inject(this, context)

        Timber.v("received")

        intent.extras?.getLong(EXTRA_OPENMESSAGES_MESSAGE_ID)?.takeIf { it > 0 }
            ?.let { messageId ->
                val pendingResult = goAsync()

                Timber.v("resultcode: ${pendingResult.resultCode}")

                // Android passes every report on as a success, so what became of the message is only
                // told by the report itself
                val status = tryOrNull(false) {
                    intent.getByteArrayExtra("pdu")?.let { pdu ->
                        SmsMessage.createFromPdu(pdu, intent.getStringExtra("format")).status
                    }
                } ?: if (resultCode == Activity.RESULT_OK) Sms.STATUS_COMPLETE else Sms.STATUS_FAILED

                if (BuildConfig.DEBUG) Timber.v("delivery report of message $messageId: status $status")

                when {
                    status < Sms.STATUS_PENDING -> markDelivered.execute(messageId) { pendingResult.finish() }

                    // The carrier is still trying, and will report again
                    status < Sms.STATUS_FAILED -> pendingResult.finish()

                    else -> markDeliveryFailed.execute(MarkDeliveryFailed.Params(messageId, status)) {
                        pendingResult.finish()
                    }
                }
            } ?: let { Timber.e("couldn't get message id") }
    }

}
