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
import android.provider.Telephony.Sms
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.android.AndroidInjection
import io.openmessages.repository.MessageRepository
import io.openmessages.util.note
import io.openmessages.worker.ReceiveSmsWorker
import io.openmessages.worker.ReceiveSmsWorker.Companion.INPUT_DATA_KEY_CONTENT_ID
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.schedulers.Schedulers
import timber.log.Timber
import javax.inject.Inject

class SmsReceivedReceiver : BroadcastReceiver() {
    @Inject lateinit var messageRepo: MessageRepository

    override fun onReceive(context: Context, intent: Intent) {
        AndroidInjection.inject(this, context)

        Sms.Intents.getMessagesFromIntent(intent)?.let { messages ->
            val pendingResult = goAsync()
            // What cannot wait is putting the message in the system's: the rest, the app's own
            // database, is the worker's, which a sync running just now can make wait for as long as
            // it needs, where a receiver is cut off after ten seconds
            Single.just(messages)
                .observeOn(Schedulers.io())
                .map {
                    note { "sms received, subscription ${intent.extras?.getInt("subscription", -1)}" }

                    messageRepo.insertReceivedSms(
                        intent.extras?.getInt("subscription", -1) ?: -1,
                        messages[0].displayOriginatingAddress,
                        // an SMS with no text at all is still kept, empty
                        messages.mapNotNull { it.displayMessageBody }.joinToString(""),
                        messages[0].timestampMillis
                    )
                }
                .subscribe({ contentId ->
                    if (contentId == 0L) {
                        Timber.e("the system refused the sms")
                    } else {
                        note { "content://sms/$contentId written, handed to the worker" }
                        WorkManager.getInstance(context).enqueue(
                            OneTimeWorkRequestBuilder<ReceiveSmsWorker>()
                                .setInputData(workDataOf(INPUT_DATA_KEY_CONTENT_ID to contentId))
                                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                                .build()
                        )
                    }
                    pendingResult.finish()
                }, { error ->
                    Timber.e(error, "error receiving new sms")
                    pendingResult.finish()
                })
        } ?: note { "sms broadcast ignored: it holds no message" }
    }

}