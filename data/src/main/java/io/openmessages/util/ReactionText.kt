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

import java.text.BreakIterator

/**
 * How Google Messages writes a reaction in a plain SMS: a sentence anyone can read, marked with
 * spaces nobody sees so that it can also be told from an ordinary message. Those around the emoji
 * say whether it is added or removed.
 */
object ReactionText {

    val ADDED = Regex(
        "(?s)^\u200a[^\u200b\u200a]*\u200b([^\u200b]*)\u200b[^\u200b\u200a]*\u200a(.*)\u200a[^\u200b\u200a]*\u200a\\Z"
    )
    val REMOVED = Regex(
        "(?s)^\u200a[^\u200c\u200a]*\u200c([^\u200c]*)\u200c[^\u200c\u200a]*\u200a(.*)\u200a[^\u200c\u200a]*\u200a\\Z"
    )

    /** What an SMS holds once there is an emoji in it */
    const val SMS_LENGTH = 70
    private const val ELLIPSIS = "\u2026"

    /** The reaction [wording] says, the emoji then the text reacted to, short enough for a single SMS */
    fun added(wording: String, emoji: String, text: String) = write(wording, "\u200b$emoji\u200b", text)

    /** The same for a reaction taken back */
    fun removed(wording: String, emoji: String, text: String) = write(wording, "\u200c$emoji\u200c", text)

    private fun write(wording: String, emoji: String, text: String): String {
        fun with(quote: String) = "\u200a${wording.format(emoji, "\u200a$quote\u200a")}\u200a"
        val quote = text.trim()
        val room = SMS_LENGTH - with("").length
        return with(if (quote.length <= room) quote else quote.startWithin(room - ELLIPSIS.length) + ELLIPSIS)
    }

    /** The start of the text that holds in [length], without cutting an emoji or an accented letter in two */
    private fun String.startWithin(length: Int): String {
        val characters = BreakIterator.getCharacterInstance().also { it.setText(this) }
        val end = if (characters.isBoundary(length)) length else characters.preceding(length)
        return take(end)
    }
}
