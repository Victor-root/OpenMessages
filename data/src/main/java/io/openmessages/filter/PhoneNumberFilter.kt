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
package io.openmessages.filter

import io.openmessages.util.PhoneNumberUtils
import javax.inject.Inject

class PhoneNumberFilter @Inject constructor(
    private val phoneNumberUtils: PhoneNumberUtils
) : Filter<String>() {

    override fun filter(item: String, query: CharSequence): Boolean {
        // Typed as numbers are written, with spaces, dots, hyphens or brackets
        val isNumber = query.all { phoneNumberUtils.isReallyDialable(it) || it.isWhitespace() || it in ".-()" }
        if (!isNumber) return false

        val normalizedQuery = phoneNumberUtils.normalizeNumber(query.toString())
        if (normalizedQuery.isEmpty()) return false

        return phoneNumberUtils.compare(item, query.toString()) ||
                phoneNumberUtils.normalizeNumber(item).contains(normalizedQuery) ||
                // The start of a number as it is dialled at home, "06 12" for +33 6 12 34 56 78
                phoneNumberUtils.normalizeNumber(phoneNumberUtils.formatNumberNational(item)).contains(normalizedQuery)
    }

}