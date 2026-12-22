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
package io.openmessages.manager

import io.openmessages.database.AppDatabase
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class KeyManagerImpl @Inject constructor(private val db: AppDatabase) : KeyManager {

    private var initialized = false
    private var maxValue: Long = 0

    @Synchronized
    override fun reset() {
        maxValue = maxOf(maxValue, db.messageDao().getMaxId() ?: 0L)
        initialized = true
    }

    @Synchronized
    override fun newId(): Long {
        if (!initialized) {
            maxValue = db.messageDao().getMaxId() ?: 0L
            initialized = true
        }

        maxValue++
        return maxValue
    }

}