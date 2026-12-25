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
package io.openmessages.common.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Nothing that names someone or quotes a message may reach the journal */
class DescribeTest {
    @Test
    fun addressesPathsAndNumbersAreMasked() {
        assertEquals("to # and #", masked("to +33 6 00 00 00 00 and 0600000000"))
        assertEquals("from …@… at https:…", masked("from someone@example.com at https://example.com/a?b=c"))
        assertEquals("kept in /storage/…", masked("kept in /storage/emulated/0/Holidays.jpg"))
        assertEquals("smsto:…", masked("smsto:0600000000"))
    }

    @Test
    fun rowsOfTheMessageStoreAreKept() {
        assertEquals("kept as content://mms/inbox/145", masked("kept as content://mms/inbox/145"))
        assertEquals("content:…", masked("content://com.android.contacts/lookup/Alice"))
    }

    @Test
    fun errorsNeverQuoteWhatTheyWereGiven() {
        val told = listOf(
            IllegalArgumentException("Invalid URI: see you tomorrow"),
            NumberFormatException("For input string: \"tomorrow\""),
            IllegalStateException("no row for Alice", RuntimeException("see you tomorrow")),
            NullPointerException("Alice"),
            SecurityException("ALICE is not allowed")
        ).joinToString { describe(it) }
        assertFalse(told, "tomorrow" in told || "alice" in told.lowercase())
    }

    @Test
    fun whatAndroidRefusesIsStillTold() {
        assertEquals(
            "Permission … requires android.permission.SEND_SMS",
            plainWords("Permission Denial: requires android.permission.SEND_SMS")
        )
    }

    @Test
    fun textSettingsAreOnlyToldToBeSet() {
        assertEquals("signature=set", setting("signature", "Alice"))
        assertEquals("theme_…=3", setting("theme_12", 3))
    }
}
