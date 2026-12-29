/*
 * Copyright (C) 2015 Jacob Klinker
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 *
 * modifications from original:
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
package io.openmessages.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.telephony.SmsManager
import androidx.core.content.IntentCompat
import com.klinker.android.send_message.MmsIntents.EXTRA_FILE_PATH
import com.klinker.android.send_message.MmsIntents.EXTRA_LOCATION_URL
import com.klinker.android.send_message.MmsIntents.EXTRA_SUBSCRIPTION_ID
import com.klinker.android.send_message.MmsIntents.EXTRA_URI
import com.klinker.android.send_message.Utils
import io.openmessages.util.kb
import io.openmessages.util.note
import io.openmessages.worker.ReceiveMmsWorker
import java.io.File

class MmsReceivedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val size = intent.getStringExtra(EXTRA_FILE_PATH)?.let { path -> File(path).length() }
        note {
            "mms download answered: ${describeSmsResult(resultCode, true)}, " +
                    "http status ${intent.getIntExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 0)}, " +
                    "written ${size?.let { kb(it) }}"
        }

        ReceiveMmsWorker.start(
            context,
            IntentCompat.getParcelableExtra(intent, EXTRA_URI, Uri::class.java),
            intent.getStringExtra(EXTRA_LOCATION_URL),
            intent.getStringExtra(EXTRA_FILE_PATH),
            intent.getIntExtra(EXTRA_SUBSCRIPTION_ID, Utils.getDefaultSubscriptionId()),
            intent.getIntExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 0)
        )
    }

}
