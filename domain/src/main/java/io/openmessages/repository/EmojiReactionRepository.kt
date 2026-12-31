/*
 * Copyright (C) 2025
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
package io.openmessages.repository

import io.openmessages.model.Message

interface EmojiReactionRepository {
    /**
     * Where [message] reads as a reaction, puts it on the message it is about: [target], or the one
     * its text quotes. One that failed to be sent stays a message, to be sent again.
     */
    fun applyReaction(message: Message, target: Message? = null)

    /** Reads the reactions of a conversation again, as when one of them turns out not to have been sent */
    fun reparseEmojiReactions(threadId: Long)

    fun deleteAndReparseAllEmojiReactions(onProgress: (SyncRepository.SyncProgress) -> Unit)
}
