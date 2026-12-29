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
import android.telephony.SmsManager
import com.klinker.android.send_message.MmsIntents.EXTRA_FILE_PATH
import dagger.android.AndroidInjection
import io.openmessages.interactor.MarkFailed
import io.openmessages.interactor.MarkSent
import io.openmessages.repository.MessageRepository
import io.openmessages.util.note
import timber.log.Timber
import java.io.File
import javax.inject.Inject

class MessageSentReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_OPENMESSAGES_MESSAGE_ID = "messageId"
        const val EXTRA_IS_NOTIFY = "isNotify"
    }

    @Inject lateinit var markSent: MarkSent
    @Inject lateinit var markFailed: MarkFailed
    @Inject lateinit var messageRepo: MessageRepository

    override fun onReceive(context: Context?, intent: Intent) {
        AndroidInjection.inject(this, context)

        // if have EXTRA_FILE_PATH then need to delete mms cache file
        val mmsFilePath = intent.extras?.getString(EXTRA_FILE_PATH)
        mmsFilePath?.let { filePath ->
            note { "delete mms temp file" }
            File(filePath).delete()
        }

        if (intent.extras?.getInt(EXTRA_IS_NOTIFY, -1) != -1) {
            note { "answer to the carrier about a received mms sent, result code $resultCode" }
            return
        }

        intent.extras?.getLong(EXTRA_OPENMESSAGES_MESSAGE_ID)?.takeIf { it > 0 }
            ?.let { messageId ->
                // The bare number this recorded says neither what went wrong nor whether the
                // carrier was even reached, and a send that failed is what this line gets read
                // for.
                val httpStatus = intent.getIntExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 0)
                val httpStatusText = if (httpStatus != 0) ", http status $httpStatus" else ""
                note {
                    "send report of message $messageId: " +
                            "${describeSmsResult(resultCode, mmsFilePath != null)}$httpStatusText"
                }

                val pendingResult = goAsync()

                when (pendingResult.resultCode) {
                    Activity.RESULT_OK ->
                        markSent.execute(messageId) { pendingResult.finish() }

                    else ->
                        markFailed.execute(
                            MarkFailed.Params(messageId, pendingResult.resultCode)
                        ) {
                            pendingResult.finish()
                        }
                }
            } ?: let { Timber.e("couldn't get message id") }
    }

}
