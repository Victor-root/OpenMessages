/*
 * Copyright (C) 2026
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
import android.telephony.SmsManager

/**
 * Names the code the platform answered a send or a download with. SMS and MMS report through two
 * separate sets of constants that happen to share the same small integers, so which set to read a
 * code against is decided by whether an MMS was sent or downloaded.
 */
internal fun describeSmsResult(resultCode: Int, isMms: Boolean): String {
    val name = when {
        resultCode == Activity.RESULT_OK -> "RESULT_OK"

        isMms -> when (resultCode) {
            SmsManager.MMS_ERROR_UNSPECIFIED -> "MMS_ERROR_UNSPECIFIED"
            SmsManager.MMS_ERROR_INVALID_APN -> "MMS_ERROR_INVALID_APN"
            SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS -> "MMS_ERROR_UNABLE_CONNECT_MMS"
            SmsManager.MMS_ERROR_HTTP_FAILURE -> "MMS_ERROR_HTTP_FAILURE"
            SmsManager.MMS_ERROR_IO_ERROR -> "MMS_ERROR_IO_ERROR"
            SmsManager.MMS_ERROR_RETRY -> "MMS_ERROR_RETRY"
            SmsManager.MMS_ERROR_CONFIGURATION_ERROR -> "MMS_ERROR_CONFIGURATION_ERROR"
            SmsManager.MMS_ERROR_NO_DATA_NETWORK -> "MMS_ERROR_NO_DATA_NETWORK"
            // Spelled out by value rather than by constant: these postdate this project's
            // minimum Android version, so naming them cannot depend on the SDK the build
            // happens to compile against. The values are fixed platform API.
            9 -> "MMS_ERROR_INVALID_SUBSCRIPTION_ID"
            10 -> "MMS_ERROR_INACTIVE_SUBSCRIPTION"
            11 -> "MMS_ERROR_DATA_DISABLED"
            12 -> "MMS_ERROR_MMS_DISABLED_BY_CARRIER"
            else -> "unrecognised MMS error"
        }

        else -> when (resultCode) {
            SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "RESULT_ERROR_GENERIC_FAILURE"
            SmsManager.RESULT_ERROR_RADIO_OFF -> "RESULT_ERROR_RADIO_OFF"
            SmsManager.RESULT_ERROR_NULL_PDU -> "RESULT_ERROR_NULL_PDU"
            SmsManager.RESULT_ERROR_NO_SERVICE -> "RESULT_ERROR_NO_SERVICE"
            SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "RESULT_ERROR_LIMIT_EXCEEDED"
            else -> "unrecognised SMS error"
        }
    }

    return "$name ($resultCode)"
}
