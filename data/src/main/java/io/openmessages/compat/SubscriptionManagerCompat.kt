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
package io.openmessages.compat

import android.content.Context
import android.os.Build
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import io.openmessages.manager.PermissionManager
import io.openmessages.util.note
import io.openmessages.util.noteFailure
import javax.inject.Inject

class SubscriptionManagerCompat @Inject constructor(
    private val context: Context,
    private val permissions: PermissionManager
) {

    private val subscriptionManager: SubscriptionManager?
        get() = field?.takeIf { permissions.hasPhone() }

    val activeSubscriptionInfoList: List<SubscriptionInfoCompat>
        get() {
            return if (permissions.hasPhone()) {
                try {
                    subscriptionManager?.activeSubscriptionInfoList?.map {
                        SubscriptionInfoCompat(it)
                    } ?: run {
                        note { "no SIM listed: the system gave none" }
                        listOf()
                    }
                } catch (e: SecurityException) {
                    // Handle exception if permission is not granted
                    noteFailure(e) { "listing the SIMs" }
                    listOf()
                }
            } else {
                note { "no SIM listed: phone permission not granted" }
                listOf()
            }
        }

    init {
        subscriptionManager = context.getSystemService(SubscriptionManager::class.java)
    }

    fun addOnSubscriptionsChangedListener(listener: OnSubscriptionsChangedListener) {
        val subscriptionManager = subscriptionManager ?: run {
            note { "SIM changes not watched: phone permission not granted, or no SIM service" }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            subscriptionManager.addOnSubscriptionsChangedListener(ContextCompat.getMainExecutor(context), listener.listener)
        } else {
            // Before Android 11, the listener can only be called back on the caller's thread
            @Suppress("DEPRECATION")
            subscriptionManager.addOnSubscriptionsChangedListener(listener.listener)
        }
    }

    fun removeOnSubscriptionsChangedListener(listener: OnSubscriptionsChangedListener) {
        subscriptionManager?.removeOnSubscriptionsChangedListener(listener.listener)
    }

    abstract class OnSubscriptionsChangedListener {

        val listener: SubscriptionManager.OnSubscriptionsChangedListener =
            object : SubscriptionManager.OnSubscriptionsChangedListener() {
                override fun onSubscriptionsChanged() {
                    this@OnSubscriptionsChangedListener.onSubscriptionsChanged()
                }
            }

        abstract fun onSubscriptionsChanged()

    }

}