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
package io.openmessages.util

import io.openmessages.common.BuildConfig
import timber.log.Timber

/**
 * Notes [event] in the journal of the debug and test builds: what the app does, or why it does
 * nothing. Left out of release, [event] included.
 *
 * The journal ends up in public: never a name, a number, the text of a message, a file name or what
 * was typed, only what kind of thing it is.
 */
inline fun note(event: () -> String) {
    if (BuildConfig.DEBUG) Timber.d(event())
}

/** Notes that [what] failed, by the kind of [error] and where it came from. Its own words are left out. */
inline fun noteFailure(error: Throwable, what: () -> String) {
    if (BuildConfig.DEBUG) Timber.w(error, what())
}

/** Notes why [what] failed, if it did */
inline fun <T> Result<T>.noted(what: () -> String): Result<T> = onFailure { error -> noteFailure(error, what) }

private val MimeType = Regex("""[\w.+*-]+/[\w.+*-]+""")

/** The kind of a file as the journal tells it: what follows a mime type may hold the name of the file */
fun mime(type: String?): String =
    type?.substringBefore(';')?.trim()?.takeIf(MimeType::matches) ?: "of unknown type"

/** A size as the journal tells it: in bytes, a longer one would look like a phone number and be masked */
fun kb(bytes: Number): String = "${(bytes.toLong() + 1023) / 1024} KB"
