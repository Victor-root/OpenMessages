/*
 * Copyright (C) 2026 OpenMessages contributors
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
package io.openmessages.common.hidden

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.openmessages.common.journal.Journal
import io.openmessages.manager.NotificationManager
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.BehaviorSubject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether the hidden conversations can be seen: from the moment the user unlocks them until they
 * leave them, or leave the app, whose lifecycle this follows
 */
@Singleton
class HiddenAccess @Inject constructor(
    private val notificationManager: NotificationManager
) : DefaultLifecycleObserver {

    private val access = BehaviorSubject.createDefault(false)
    private val changes: Observable<Boolean> = access.distinctUntilChanged()

    val isOpen: Boolean get() = access.value == true
    val opened: Observable<Boolean> = changes.filter { open -> open }
    val closed: Observable<Boolean> = changes.filter { open -> !open }

    private var awaitsResult = false
    private var leftAt: Long? = null

    fun open() {
        Journal.isHushed = true
        access.onNext(true)
        notificationManager.cancelHidden()
    }

    fun close() {
        access.onNext(false)
        Journal.isHushed = false
    }

    /** A screen is leaving for another app to bring something back, such as a photo to send */
    fun onAwaitingResult() {
        awaitsResult = true
    }

    fun onScreenResumed() {
        awaitsResult = false
        leftAt = null
    }

    override fun onStop(owner: LifecycleOwner) {
        if (awaitsResult) {
            leftAt = SystemClock.elapsedRealtime()
        } else {
            close()
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        leftAt?.let { left ->
            if (SystemClock.elapsedRealtime() - left > MAX_WAIT_MILLIS) {
                close()
            }
        }
    }

    private companion object {
        /** Past this, whoever comes back may not be who left */
        val MAX_WAIT_MILLIS = TimeUnit.MINUTES.toMillis(5)
    }
}
