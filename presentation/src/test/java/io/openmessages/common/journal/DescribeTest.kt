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

    @Test
    fun linesOfLibrariesKeepNoNames() {
        val told = plainWords("Parsing part Holidays with Alice.jpg from Zebulon Quirrel at 0600000000 failed with code 12")
        listOf("Holidays", "Alice", "Zebulon", "Quirrel", "0600").forEach { word -> assertFalse(told, word in told) }
        assertEquals(true, told.endsWith("failed with code 12"))
    }

    @Test
    fun peopleAreTakenOutWhereverTheyStand() {
        val journal = "MainActivity: tapped Zebulon (text zebulon), written to 36179 by Orange, SMS 1234 of thread 12"
        assertEquals(
            "MainActivity: tapped … (text …), written to … by …, SMS 1234 of thread 12",
            withoutPeople(journal, listOf("Zebulon Main", "36179", "Orange", "SMS", "12"))
        )
    }

    @Test
    fun wordsOfTheJournalStayEvenIfAContactBearsThem() {
        assertEquals("Do Not Disturb off, … in", withoutPeople("Do Not Disturb off, Linh in", listOf("Linh Do")))
    }

    @Test
    fun addressesOfMachinesAreMasked() {
        assertEquals("through # and rmnet0", masked("through 10.123.45.67 and rmnet0"))
        assertEquals("through # and", masked("through 2a01:cb00:1234:5678:9abc:def0:1234:5678 and"))
        assertEquals("14:28:31 at www…", masked("14:28:31 at www.example.com/page"))
    }

    @Test
    fun aRefusedFolderIsNotNamed() {
        val refused = SecurityException("Document holidays/with alice is not a descendant of holidays")
        assertFalse(describe(refused), "holidays" in describe(refused) || "alice" in describe(refused))
        assertEquals(true, "android.permission.SEND_SMS" in describe(SecurityException("requires android.permission.SEND_SMS")))
    }

    @Test
    fun libraryLinesKeepTheRowTheySpeakOf() {
        assertEquals("content://mms/inbox/145 … deleted", plainWords("content://mms/inbox/145 Photo.jpg deleted"))
    }

    @Test
    fun hidingIsNotTold() {
        assertEquals(listOf(true, true, true, false), listOf("hide", "unhide", "hidden_hide", "archive").map(::tellsHiding))
    }
}
