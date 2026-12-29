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
package io.openmessages.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.openmessages.model.Conversation
import io.openmessages.model.Recipient
import io.reactivex.rxjava3.core.Flowable

/** The conversations a list can show: those with an id, recipients and either a message or a draft */
private const val LISTABLE = """
    FROM conversation
    LEFT JOIN message AS lastMessage ON lastMessage.id = conversation.lastMessageId
    WHERE conversation.id != 0
    AND EXISTS (SELECT 1 FROM conversation_recipient WHERE conversationId = conversation.id)
    AND (lastMessage.id IS NOT NULL OR conversation.draft != '')
"""

/** The conversations of the inbox or of the archive, neither blocked nor hidden */
private const val LISTED = """
    $LISTABLE
    AND conversation.archived = :archived AND conversation.blocked = 0 AND conversation.hidden = 0
"""

/**
 * The order of the inbox: pinned first, then drafts, the latest written first rather than by their
 * text, then the most recent
 */
private const val LISTED_ORDER = "conversation.pinned DESC, conversation.draft != '' DESC, " +
        "CASE WHEN conversation.draft != '' THEN conversation.draftDate END DESC, lastMessage.date DESC"

/** Those with an unread last message first; one holding nothing but a draft has none, and is read */
private const val UNREAD_FIRST = "COALESCE(lastMessage.read, 1) ASC"

/** The conversations that have recipients and a last message, blocked or archived or not, unless hidden */
private const val WITH_MESSAGE = """
    FROM conversation
    INNER JOIN message AS lastMessage ON lastMessage.id = conversation.lastMessageId
    WHERE conversation.id != 0 AND conversation.hidden = 0
    AND EXISTS (SELECT 1 FROM conversation_recipient WHERE conversationId = conversation.id)
"""

@Dao
abstract class ConversationDao {

    @Transaction
    @Query("SELECT conversation.* $LISTED ORDER BY $LISTED_ORDER")
    abstract fun observeListed(archived: Boolean): Flowable<List<ConversationWithRelations>>

    @Transaction
    @Query("SELECT conversation.* $LISTED ORDER BY $UNREAD_FIRST, $LISTED_ORDER")
    abstract fun observeListedUnreadFirst(archived: Boolean): Flowable<List<ConversationWithRelations>>

    @Transaction
    @Query("SELECT conversation.* $LISTED ORDER BY $LISTED_ORDER")
    abstract fun getListed(archived: Boolean): List<ConversationWithRelations>

    @Transaction
    @Query("SELECT conversation.* $LISTED ORDER BY $UNREAD_FIRST, $LISTED_ORDER")
    abstract fun getListedUnreadFirst(archived: Boolean): List<ConversationWithRelations>

    /** The hidden conversations, archived and blocked ones included, as no other list has them */
    @Transaction
    @Query("""
        SELECT conversation.* $LISTABLE AND conversation.hidden = 1
        ORDER BY CASE WHEN :unreadFirst THEN COALESCE(lastMessage.read, 1) END, $LISTED_ORDER
    """)
    abstract fun observeHidden(unreadFirst: Boolean): Flowable<List<ConversationWithRelations>>

    /** The conversations that are pinned or had a message since [since], outside the archive */
    @Transaction
    @Query("""
        SELECT conversation.* $WITH_MESSAGE
        AND conversation.archived = 0 AND conversation.blocked = 0
        AND (conversation.pinned = 1 OR lastMessage.date > :since)
    """)
    abstract fun getRecent(since: Long): List<ConversationWithRelations>

    /** The conversations a search looks through */
    @Transaction
    @Query("""
        SELECT conversation.* $WITH_MESSAGE
        AND conversation.blocked = 0
        ORDER BY conversation.pinned DESC, lastMessage.date DESC
    """)
    abstract fun getSearchable(): List<ConversationWithRelations>

    /** The five conversations with the most recent messages, outside the archive */
    @Transaction
    @Query("""
        SELECT conversation.* $WITH_MESSAGE
        AND conversation.archived = 0 AND conversation.blocked = 0
        ORDER BY lastMessage.date DESC
        LIMIT 5
    """)
    abstract fun observeLatest(): Flowable<List<ConversationWithRelations>>

    @Transaction
    @Query("""
        SELECT conversation.* FROM conversation
        LEFT JOIN message AS lastMessage ON lastMessage.id = conversation.lastMessageId
        WHERE conversation.blocked = 1
        ORDER BY lastMessage.date DESC
    """)
    abstract fun getBlocked(): List<ConversationWithRelations>

    @Transaction
    @Query("""
        SELECT conversation.* FROM conversation
        LEFT JOIN message AS lastMessage ON lastMessage.id = conversation.lastMessageId
        WHERE conversation.blocked = 1 AND conversation.hidden = 0
        ORDER BY lastMessage.date DESC
    """)
    abstract fun observeBlocked(): Flowable<List<ConversationWithRelations>>

    /** The conversation, as a list of at most one */
    @Transaction
    @Query("SELECT * FROM conversation WHERE id = :id")
    abstract fun observe(id: Long): Flowable<List<ConversationWithRelations>>

    @Transaction
    @Query("SELECT * FROM conversation WHERE id = :id")
    abstract fun get(id: Long): ConversationWithRelations?

    @Transaction
    @Query("SELECT * FROM conversation WHERE id IN (:ids)")
    protected abstract fun getIn(ids: List<Long>): List<ConversationWithRelations>

    @Transaction
    open fun get(ids: Collection<Long>): List<ConversationWithRelations> {
        return ids.chunked(MAX_IN_LIST).flatMap(::getIn)
    }

    @Transaction
    @Query("SELECT * FROM conversation")
    abstract fun getAll(): List<ConversationWithRelations>

    @Transaction
    @Query("SELECT * FROM conversation WHERE NOT EXISTS (SELECT 1 FROM message WHERE threadId = conversation.id)")
    abstract fun getEmpty(): List<ConversationWithRelations>

    /** The ids of the conversations whose last message has not been seen, newest first */
    @Query("""
        SELECT conversation.id FROM conversation
        INNER JOIN message AS lastMessage ON lastMessage.id = conversation.lastMessageId
        WHERE conversation.id != 0 AND conversation.archived = :archived AND conversation.blocked = 0
        AND conversation.hidden = 0
        AND lastMessage.seen = 0
        ORDER BY lastMessage.date DESC
    """)
    abstract fun getUnseenIds(archived: Boolean): List<Long>

    /** The ids of the conversations whose last message has not been read, newest first */
    @Query("""
        SELECT conversation.id FROM conversation
        INNER JOIN message AS lastMessage ON lastMessage.id = conversation.lastMessageId
        WHERE conversation.id != 0 AND conversation.archived = :archived AND conversation.blocked = 0
        AND conversation.hidden = 0
        AND lastMessage.read = 0
        ORDER BY lastMessage.date DESC
    """)
    abstract fun getUnreadIds(archived: Boolean): List<Long>

    /** How many conversations in the inbox have an unread last message */
    @Query("""
        SELECT COUNT(*) FROM conversation
        INNER JOIN message AS lastMessage ON lastMessage.id = conversation.lastMessageId
        WHERE conversation.archived = 0 AND conversation.blocked = 0 AND conversation.hidden = 0
        AND lastMessage.read = 0
    """)
    abstract fun getUnreadCount(): Long

    @Transaction
    @Query("SELECT * FROM recipient")
    abstract fun getRecipients(): List<RecipientWithContact>

    @Transaction
    @Query("SELECT * FROM recipient WHERE contactLookupKey IN (SELECT lookupKey FROM contact)")
    abstract fun observeRecipientsWithContact(): Flowable<List<RecipientWithContact>>

    @Transaction
    @Query("SELECT * FROM recipient WHERE id = :id")
    abstract fun getRecipient(id: Long): RecipientWithContact?

    @Query("SELECT name FROM conversation WHERE name != ''")
    abstract fun getNames(): List<String>

    @Query("UPDATE conversation SET name = :name WHERE id = :id")
    abstract fun setName(id: Long, name: String)

    @Query("UPDATE conversation SET sendAsGroup = :sendAsGroup WHERE id = :id")
    abstract fun setSendAsGroup(id: Long, sendAsGroup: Boolean)

    @Query("UPDATE conversation SET subId = :subId WHERE id = :id")
    abstract fun setSubscription(id: Long, subId: Int?)

    @Query("UPDATE conversation SET draft = :draft, draftDate = :draftDate WHERE id = :id")
    abstract fun setDraft(id: Long, draft: String, draftDate: Long)

    /** Points each of these conversations at its newest message, or at none when it has none */
    @Query("""
        UPDATE conversation
        SET lastMessageId = (SELECT id FROM message WHERE threadId = conversation.id ORDER BY date DESC LIMIT 1)
        WHERE id IN (:ids)
    """)
    protected abstract fun updateLastMessageIn(ids: List<Long>)

    @Transaction
    open fun updateLastMessage(ids: Collection<Long>) {
        ids.chunked(MAX_IN_LIST).forEach(::updateLastMessageIn)
    }

    /** Points every conversation at its newest message, or at none when it has none */
    @Query("""
        UPDATE conversation
        SET lastMessageId = (SELECT id FROM message WHERE threadId = conversation.id ORDER BY date DESC LIMIT 1)
    """)
    abstract fun updateAllLastMessages()

    @Query("UPDATE conversation SET archived = :archived WHERE id IN (:ids)")
    protected abstract fun setArchivedIn(ids: List<Long>, archived: Boolean)

    @Transaction
    open fun setArchived(ids: Collection<Long>, archived: Boolean) {
        ids.chunked(MAX_IN_LIST).forEach { chunk -> setArchivedIn(chunk, archived) }
    }

    @Query("UPDATE conversation SET pinned = :pinned WHERE id IN (:ids)")
    protected abstract fun setPinnedIn(ids: List<Long>, pinned: Boolean)

    @Transaction
    open fun setPinned(ids: Collection<Long>, pinned: Boolean) {
        ids.chunked(MAX_IN_LIST).forEach { chunk -> setPinnedIn(chunk, pinned) }
    }

    @Query("UPDATE conversation SET hidden = :hidden WHERE id IN (:ids)")
    protected abstract fun setHiddenIn(ids: List<Long>, hidden: Boolean)

    @Transaction
    open fun setHidden(ids: Collection<Long>, hidden: Boolean) {
        ids.chunked(MAX_IN_LIST).forEach { chunk -> setHiddenIn(chunk, hidden) }
    }

    @Query("""
        UPDATE conversation
        SET blocked = 1, blockingClient = :blockingClient, blockReason = :blockReason
        WHERE blocked = 0 AND id IN (:ids)
    """)
    protected abstract fun markBlockedIn(ids: List<Long>, blockingClient: Int, blockReason: String?)

    @Transaction
    open fun markBlocked(ids: Collection<Long>, blockingClient: Int, blockReason: String?) {
        ids.chunked(MAX_IN_LIST).forEach { chunk -> markBlockedIn(chunk, blockingClient, blockReason) }
    }

    @Query("UPDATE conversation SET blocked = 0, blockingClient = NULL, blockReason = NULL WHERE id IN (:ids)")
    protected abstract fun markUnblockedIn(ids: List<Long>)

    @Transaction
    open fun markUnblocked(ids: Collection<Long>) {
        ids.chunked(MAX_IN_LIST).forEach(::markUnblockedIn)
    }

    @Upsert
    protected abstract fun upsertConversationRows(conversations: List<Conversation>)

    @Upsert
    protected abstract fun upsertRecipientRows(recipients: List<Recipient>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract fun insertConversationRecipients(links: List<ConversationRecipient>)

    @Query("DELETE FROM conversation_recipient WHERE conversationId IN (:ids)")
    protected abstract fun deleteConversationRecipients(ids: List<Long>)

    @Query("DELETE FROM conversation WHERE id IN (:ids)")
    protected abstract fun deleteConversationRows(ids: List<Long>)

    @Query("SELECT id FROM conversation WHERE hidden = 1 AND id IN (:ids)")
    protected abstract fun getHiddenIds(ids: List<Long>): List<Long>

    /** Leaves nothing of these conversations but who they are with, and that they are hidden or blocked */
    @Query("UPDATE conversation SET name = '', draft = '', pinned = 0, archived = 0, subId = NULL WHERE id IN (:ids)")
    protected abstract fun resetConversationRows(ids: List<Long>)

    @Query("SELECT id FROM message WHERE threadId IN (:threadIds)")
    protected abstract fun getMessageIds(threadIds: List<Long>): List<Long>

    /**
     * Saves the conversations along with their recipients, replacing the recipients stored for
     * them before. The last message is referred to, not saved: it is stored on its own.
     */
    @Transaction
    open fun upsert(conversations: List<Conversation>) {
        conversations.forEach { conversation -> conversation.lastMessageId = conversation.lastMessage?.id }
        upsertConversationRows(conversations)

        conversations.map { conversation -> conversation.id }
            .chunked(MAX_IN_LIST)
            .forEach(::deleteConversationRecipients)
        upsertRecipients(conversations.flatMap { conversation -> conversation.recipients })
        insertConversationRecipients(conversations.flatMap { conversation ->
            conversation.recipients.mapIndexed { position, recipient ->
                ConversationRecipient(conversation.id, recipient.id, position)
            }
        })
    }

    fun upsert(conversation: Conversation) = upsert(listOf(conversation))

    /**
     * Saves the recipients, each linked to the contact it holds, or to none
     */
    fun upsertRecipients(recipients: List<Recipient>) {
        recipients.forEach { recipient -> recipient.contactLookupKey = recipient.contact?.lookupKey }
        upsertRecipientRows(recipients)
    }

    /**
     * Deletes the conversations with their messages. With [keepHidden], a hidden one stays, emptied:
     * the next message from its contact goes on in it, hidden too, rather than in a new conversation
     */
    @Transaction
    open fun delete(ids: Collection<Long>, messages: MessageDao, keepHidden: Boolean) {
        ids.chunked(MAX_IN_LIST).forEach { chunk ->
            messages.delete(getMessageIds(chunk))
            val kept = if (keepHidden) getHiddenIds(chunk) else emptyList()
            resetConversationRows(kept)
            deleteConversationRecipients(chunk - kept.toSet())
            deleteConversationRows(chunk - kept.toSet())
        }
    }

}
