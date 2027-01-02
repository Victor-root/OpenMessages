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
package io.openmessages.feature.compose

import io.openmessages.compat.SubscriptionInfoCompat
import io.openmessages.extensions.isOnlyMedia
import io.openmessages.model.Attachment
import io.openmessages.model.Conversation
import io.openmessages.model.Message
import io.openmessages.model.Recipient
import io.openmessages.model.ScheduledMessage

/** A message that can be reacted to, and the emoji I reacted to it with if I did */
data class ReactableMessage(val id: Long, val isMe: Boolean, val reaction: String?)

data class ComposeState(
    val hasError: Boolean = false,
    val editingMode: Boolean = false,
    val threadId: Long = 0,
    val selectedChips: List<Recipient> = ArrayList(),
    val sendAsGroup: Boolean = true,
    val conversationtitle: String = "",
    val loading: Boolean = false,
    val query: String = "",
    val searchSelectionId: Long = -1,
    val searchSelectionPosition: Int = 0,
    val searchResults: Int = 0,
    val messages: Pair<Conversation, List<Message>>? = null,
    /** Waiting for their send time, shown after [messages] since they are always in the future. */
    val scheduledMessages: List<ScheduledMessage>? = null,
    val selectedMessages: Int = 0,
    /** The only message selected */
    val selectedMessage: Long? = null,
    val selectedMessagesHaveText: Boolean = false,
    /** Whether messages can be reacted to, an option */
    val reactions: Boolean = false,
    val scheduled: Long = 0,
    val attachments: List<Attachment> = listOf(),
    val attaching: Boolean = false,
    val scheduling: Boolean = false,
    val remaining: String = "",
    val subscription: SubscriptionInfoCompat? = null,
    val canSend: Boolean = false,
    val hasScheduledMessages: Boolean = false,
    val validRecipientNumbers: Int = 1,
    val recipientCount: Int = 1,
    val audioMsgRecording: Boolean = false,
    val saveDraft: Boolean = true,
    val dialog: ComposeDialog? = null,
) {

    /** The message selected the emojis are offered for, if any */
    val reactable get() = selectedMessage?.let(::reactable)

    /** [messageId] to react to, if it can be: one that has gone out, with a text to quote or attachments to name */
    fun reactable(messageId: Long): ReactableMessage? {
        if (!reactions || validRecipientNumbers == 0) return null
        val message = messages?.second?.find { it.id == messageId }
            ?.takeUnless { it.isSending() || it.isFailedMessage() }
            ?.takeIf { it.getText(false).isNotBlank() || it.isOnlyMedia() }
            ?: return null
        val reaction = message.emojiReactions.firstOrNull { it.senderAddress.isEmpty() }
        return ReactableMessage(message.id, message.isMe(), reaction?.emoji)
    }
}
