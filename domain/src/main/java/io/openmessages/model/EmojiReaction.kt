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
package io.openmessages.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "emoji_reaction",
    indices = [Index("reactionMessageId"), Index("targetMessageId"), Index("threadId")]
)
data class EmojiReaction(
    /** Numbered by the database, apart from the ids handed out to messages */
    @PrimaryKey(autoGenerate = true) var id: Long = 0,

    /** The reaction message ID itself */
    var reactionMessageId: Long = 0,

    /** The ID of the message reacted to, null when it could not be found */
    var targetMessageId: Long? = null,

    /** The sender's address (phone number), empty for a reaction of mine */
    var senderAddress: String = "",

    /** The emoji used in the reaction */
    var emoji: String = "",

    /** The original message text that was reacted to */
    var originalMessageText: String = "",

    /** Thread ID for easier querying */
    var threadId: Long = 0
)
