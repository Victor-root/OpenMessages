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
package io.openmessages.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A reaction has to read back as one, and fit in a single SMS, in every language of the app */
class ReactionTextTest {

    private val texts = listOf(
        "Ok", "See you\ntomorrow", "a".repeat(200), "👨‍👩‍👧".repeat(30), "e\u0301".repeat(100), "Wait… ".repeat(30)
    )

    private fun wordings(name: String) = File("src/main/res").walk()
        .filter { file -> file.name == "strings.xml" }
        .map { file -> Regex("name=\"$name\">(.*?)</string>").find(file.readText()) to file.parentFile.name }
        .onEach { (wording, language) -> checkNotNull(wording) { "$name missing in $language" } }
        .map { (wording, _) -> wording!!.groupValues[1] }
        .toList()

    private fun check(written: String, pattern: Regex, other: Regex, text: String) {
        assertTrue(written, written.length <= ReactionText.SMS_LENGTH)
        assertTrue(written, !other.matches(written))
        val (emoji, quote) = checkNotNull(pattern.find(written)) { written }.destructured
        assertEquals("❤️", emoji)
        if (quote != text) {
            assertTrue(written, quote.endsWith("…") && text.startsWith(quote.dropLast(1)))
            // No character cut in two
            assertTrue(written, !quote.dropLast(1).last().isHighSurrogate())
        }
    }

    @Test
    fun readsBackInEveryLanguage() {
        val added = wordings("snippet_reaction")
        val removed = wordings("reaction_removed")
        assertEquals(46, added.size)
        assertEquals(46, removed.size)
        texts.forEach { text ->
            added.forEach { check(ReactionText.added(it, "❤️", text), ReactionText.ADDED, ReactionText.REMOVED, text) }
            removed.forEach { check(ReactionText.removed(it, "❤️", text), ReactionText.REMOVED, ReactionText.ADDED, text) }
        }
    }

    @Test
    fun readsBackTheMessageWithoutText() {
        val patterns = with(ReactionText) { listOf(ADDED, REMOVED, ADDED_TO_MEDIA, REMOVED_FROM_MEDIA) }
        fun checkMedia(written: String, pattern: Regex, name: String, marks: Int) {
            assertTrue(written, written.length <= ReactionText.SMS_LENGTH)
            // Read by its own pattern alone
            assertEquals(written, listOf(pattern), patterns.filter { it.matches(written) })
            assertEquals(listOf("❤️", "\u2060".repeat(marks), name), pattern.find(written)!!.groupValues.drop(1))
        }
        val names = listOf("snippet_picture", "snippet_video", "snippet_audio", "snippet_contact_card").map(::wordings)
        mapOf(null to 1, 1 to 2, 10 to 11, 11 to 1).forEach { (place, marks) ->
            wordings("snippet_reaction").forEachIndexed { language, wording ->
                names.map { it[language] }.forEach { name ->
                    checkMedia(ReactionText.addedToMedia(wording, "❤️", name, place), ReactionText.ADDED_TO_MEDIA, name, marks)
                }
            }
            wordings("reaction_removed").forEachIndexed { language, wording ->
                names.map { it[language] }.forEach { name ->
                    checkMedia(ReactionText.removedFromMedia(wording, "❤️", name, place), ReactionText.REMOVED_FROM_MEDIA, name, marks)
                }
            }
        }
    }
}
