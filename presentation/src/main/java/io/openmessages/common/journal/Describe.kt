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

import android.database.sqlite.SQLiteException
import android.os.Build
import android.system.ErrnoException
import android.system.OsConstants

private const val FRAMES = 5
private const val CAUSES = 4

/**
 * The kinds of [error] and of its causes, with where each came from. Their messages are left out,
 * except the [plainWords] of those Android and the libraries raise about the app itself: a file or a
 * person would be named in the others. What some quote after a colon is what they were given: it is cut.
 */
internal fun describe(error: Throwable, frames: Int = FRAMES): String =
    generateSequence(error) { it.cause }.take(CAUSES).joinToString("; caused by ") { one ->
        val message = one.message?.lineSequence()?.first()?.take(200)
        val words = when (one) {
            is ErrnoException -> OsConstants.errnoName(one.errno)
            // The rest of it may name a folder the user picked
            is SecurityException ->
                message?.let { Permission.findAll(it).joinToString(" ") { found -> found.value } }?.ifEmpty { null }
            is NullPointerException, is IndexOutOfBoundsException,
            is ClassCastException, is LinkageError -> message
            is IllegalStateException, is IllegalArgumentException, is SQLiteException -> message?.substringBefore(':')
            else -> null
        }?.let { " \"${plainWords(it)}\"" }.orEmpty()
        one.javaClass.name.substringAfterLast('.') + words + frames(one, frames).let { if (it.isEmpty()) "" else " at $it" }
    }

/** What was logged along with [error], without the error's own words and frames, which Timber puts after it or in its place */
internal fun said(message: String, error: Throwable?): String = when (error) {
    null -> message
    else -> message.lineSequence().first().takeUnless { it.startsWith(error.javaClass.name) }.orEmpty()
}

/** The first [count] frames, and past them the first one of the app's own code */
private fun frames(error: Throwable, count: Int): String {
    val first = error.stackTrace.take(count)
    val own = error.stackTrace.firstOrNull { it.className.startsWith("io.openmessages") }
    return (if (own == null || own in first) first else first + own)
        .joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
}

// The rows of the phone's own message store are told by their number, which names nobody
private val Address =
    Regex("""\b(?!content://(?:sms|mms)(?:/[a-z]+)*/?\d*(?![\w/]))(tel|sip|smsto|sms|mmsto|mailto|geo|market|content|file|ftp|https?):[^\s"',)\]}]+""")
private val Quoted = Regex(""""[^"]*"|'[^']*'|“[^”]*”""")
private val Email = Regex("""[^\s@<>()]+@[^\s@<>()]+\.[^\s@<>()]+""")
private val FilePath = Regex("""(?<![\w.])/(data|storage|sdcard|mnt|document|tree)/\S+""")
private val LongNumber = Regex("""\+?\d[\d\p{Zs}\p{Pd}()./_]{4,}\d""")
private val Website = Regex("""\bwww\.\S+""")
private val IpAddress = Regex("""\b\d{1,3}(\.\d{1,3}){3}\b|\b[0-9a-fA-F]{1,4}(:[0-9a-fA-F]{0,4}){3,7}""")
private val Permission = Regex("""\b[a-z][\w.]*\.[A-Z][A-Z_]{3,}\b""")
private val NamedFile = Regex(
    """\S+\.(jpe?g|png|gif|webp|heic|mp4|3gp|m4a|mp3|amr|ogg|pdf|vcf|txt|zip|json|smil?|docx?)\b""", RegexOption.IGNORE_CASE
)

/** [text] without what could name someone: addresses, paths and long numbers */
internal fun masked(text: String): String = text
    .replace(Address) { it.groupValues[1] + ":…" }
    .replace(Email, "…@…")
    .replace(Website, "www…")
    .replace(IpAddress, "#")
    .replace(FilePath) { "/${it.groupValues[1]}/…" }
    .replace(LongNumber) { if (it.value.count(Char::isDigit) < 7) it.value else "#" }

private val Word = Regex("""[\p{L}\p{N}]+""")

// Words of the journal itself that a contact may well be called: missing, they would tell there is one
private val OwnWords = setOf("SMS", "MMS", "SIM", "SIMs", "Android", "Wi", "Fi", "Bluetooth", "Open", "Messages",
    "Do", "Not", "Disturb", "Call", "Blocker", "Control", "Should", "Answer", "phone", "mobile", "app") +
        Word.findAll("${Build.MANUFACTURER} ${Build.MODEL}").map { it.value }

/** [text] without any word of the names in [people]: contacts, titles and senders, in capitals or not */
internal fun withoutPeople(text: String, people: List<String>): String {
    val words = people.flatMap { name -> Word.findAll(name).map { it.value } }
        .filter { word -> word.length > 1 && !(word.length < 4 && word.all(Char::isDigit)) }
        .flatMap { word -> if (word.length < 3) listOf(word) else listOf(word, word.lowercase(), word.uppercase()) }
        .toSet() - OwnWords
    return if (words.isEmpty()) text else text.replace(Word) { if (it.value in words) "…" else it.value }
}

/**
 * Of [message], which the app did not write, only what cannot be a name: common words, short numbers
 * and the names Android and the code give to things. The rest is left out.
 */
internal fun plainWords(message: String): String =
    masked(message).replace(Quoted, "…").replace(NamedFile, "…").split(' ').filter(String::isNotEmpty)
        .mapIndexed { index, word ->
            if (PlainWord.matches(word) || index == 0 && FirstWord.matches(word)) word else "…"
        }
        .joinToString(" ").replace(Repeated, "…")

private val PlainWord = Regex(
    """\(?([a-z]+|[a-z]+(_[a-z]+)+|[A-Z]+(_[A-Z]+)+|-?\d{1,4}|[A-Za-z]*[a-z][A-Z][A-Za-z]*(\.\w+)?|(android|androidx|io\.openmessages|com\.android|java|kotlin)\.[\w.$]+|content://(sms|mms)(/[a-z]+)*(/\d+)?|…)[.,;:)]*"""
)

// A message of Android starts with one of these. Any other capital may be a name's.
private val FirstWord = Regex(
    """(Activity|Already|Attempt|Can|Cannot|Column|Couldn|Cursor|Empty|Expected|Failed|Fragment|Index|Invalid|Length|""" +
            """Missing|Must|Neither|No|Not|Only|Package|Permission|Process|Required|Service|Unable|Unexpected|Unknown|View)"""
)
private val Repeated = Regex("""…( …)+""")

/**
 * A setting as the journal tells it: its value when that is a switch or a choice, else only that
 * there is one. The settings of one conversation are told without which it is.
 */
internal fun setting(key: String, value: Any?): String {
    val shown = when (value) {
        null -> "removed"
        is Boolean, is Number -> value.toString()
        is String -> if (value.isEmpty()) "empty" else "set"
        is Collection<*> -> "${value.size} of them"
        else -> "set"
    }
    return "${key.replace(Regex("""_\d+$"""), "_…")}=$shown"
}

private val OfHiding = Regex("""(un)?hide|hidden_.*""")

/** Whether [name], of a button or of a text of the app, would tell which conversations are hidden */
internal fun tellsHiding(name: String): Boolean = OfHiding.matches(name)
