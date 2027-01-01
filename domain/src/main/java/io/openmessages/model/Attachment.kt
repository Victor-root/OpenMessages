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
package io.openmessages.model

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.net.toFile
import io.openmessages.extensions.contactToVCard
import io.openmessages.extensions.getDuration
import io.openmessages.extensions.getName
import io.openmessages.extensions.getResourceBytes
import io.openmessages.extensions.getSize
import io.openmessages.extensions.getType
import io.openmessages.extensions.isAudio
import io.openmessages.extensions.isContact
import io.openmessages.extensions.isImage
import io.openmessages.extensions.isVCard
import io.openmessages.extensions.isVideo
import io.openmessages.util.tryOrNull


class Attachment (
    context: Context,
    var uri: Uri = Uri.EMPTY
) {
    private var resourceBytes: ByteArray? = null

    init {
        // if constructed with a uri to a contact, convert uri to associated vcard uri
        if (uri.isContact(context))
            uri = uri.contactToVCard(context)
    }

    fun isVCard(context: Context): Boolean = uri.isVCard(context)

    fun isAudio(context: Context): Boolean = uri.isAudio(context)

    fun isImage(context: Context): Boolean = uri.isImage(context)

    fun isVideo(context: Context): Boolean = uri.isVideo(context)

    fun getType(context: Context): String = uri.getType(context)

    fun getName(context: Context): String = uri.getName(context) ?: "unknown"

    fun getSize(context: Context): Long = uri.getSize(context)

    fun getDuration(context: Context): Long? = uri.getDuration(context)

    fun hasDisplayableImage(context: Context): Boolean {
        val mimeType = getType(context)
        return (mimeType.startsWith("image/") || mimeType.startsWith("video/"))
    }

    fun getResourceBytes(context: Context): ByteArray {
        // cache resource bytes by loading first time only
        if (resourceBytes != null)
            return resourceBytes!!

        resourceBytes = uri.getResourceBytes(context)

        return resourceBytes!!
    }

    fun releaseResourceBytes() {
        resourceBytes = null
    }

    /** Deletes the file if it is a copy of the app's own: another app may share the user's file itself */
    fun removeCacheFile(context: Context): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_FILE) return false

        return tryOrNull {
            val file = uri.toFile().canonicalFile
            listOf(context.cacheDir, context.filesDir).any { dir -> file.startsWith(dir.canonicalFile) } && file.delete()
        } ?: false
    }
}

