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
package io.openmessages.extensions

import com.google.android.mms.pdu_alt.ContentType
import io.openmessages.model.Message
import io.openmessages.model.MmsPart

fun MmsPart.isSmil() = ContentType.APP_SMIL.lowercase() == type.lowercase()

fun MmsPart.isImage() = ContentType.isImageType(type.lowercase())

fun MmsPart.isVideo() = ContentType.isVideoType(type.lowercase())

fun MmsPart.isAudio() = ContentType.isAudioType(type.lowercase())

fun MmsPart.isText() = ContentType.TEXT_PLAIN.lowercase() == type.lowercase()

/** What the message holds besides its text */
fun Message.getAttachments() = parts.filter { part -> !part.isSmil() && !part.isText() }

/** Whether the message went out or came in with attachments and no text */
fun Message.isOnlyMedia() = !isFailedMessage() && getAttachments().isNotEmpty() && getText(false).isBlank()

fun MmsPart.isVCard() = ContentType.TEXT_VCARD.lowercase() == type.lowercase()
