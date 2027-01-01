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
import android.os.Build
import android.provider.Telephony
import androidx.annotation.RequiresApi
import dagger.android.AndroidInjection
import io.openmessages.interactor.SyncMessages
import io.openmessages.interactor.UpdateScheduledMessageAlarms
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.openmessages.worker.RetryMmsDownloadWorker
import io.reactivex.rxjava3.schedulers.Schedulers
import javax.inject.Inject

class DefaultSmsChangedReceiver : BroadcastReceiver() {

    @Inject lateinit var prefs: Preferences
    @Inject lateinit var syncMessages: SyncMessages
    @Inject lateinit var updateScheduledMessageAlarms: UpdateScheduledMessageAlarms

    @RequiresApi(Build.VERSION_CODES.N)
    override fun onReceive(context: Context, intent: Intent) {
        AndroidInjection.inject(this, context)

        if (intent.getBooleanExtra(Telephony.Sms.Intents.EXTRA_IS_DEFAULT_SMS_APP, false)) {
            val pendingResult = goAsync()
            Schedulers.io().scheduleDirect { RetryMmsDownloadWorker.scheduleWaiting(context) }
            note { "became the default messaging app: syncing, looking for mms to download" }
            syncMessages.execute(Unit) { pendingResult.finish() }
            // Those that came due while another app was in charge
            updateScheduledMessageAlarms.execute(Unit)
        } else {
            note { "no longer the default messaging app" }
        }
    }

}