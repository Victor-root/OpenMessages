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
package io.openmessages.repository

import android.content.ContentUris
import android.content.Context
import io.openmessages.compat.TelephonyCompat
import io.openmessages.database.AppDatabase
import io.openmessages.database.ContactWithNumbers
import io.openmessages.database.ConversationWithRelations
import io.openmessages.database.RecipientWithContact
import io.openmessages.extensions.Optional
import io.openmessages.extensions.map
import io.openmessages.extensions.removeAccents
import io.openmessages.filter.ConversationFilter
import io.openmessages.mapper.CursorToConversation
import io.openmessages.mapper.CursorToRecipient
import io.openmessages.model.Conversation
import io.openmessages.model.Recipient
import io.openmessages.model.SearchResult
import io.openmessages.util.PhoneNumberUtils
import io.openmessages.util.note
import io.openmessages.util.tryOrNull
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.schedulers.Schedulers
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class ConversationRepositoryImpl @Inject constructor(
    private val context: Context,
    private val db: AppDatabase,
    private val conversationFilter: ConversationFilter,
    private val cursorToConversation: CursorToConversation,
    private val cursorToRecipient: CursorToRecipient,
    private val phoneNumberUtils: PhoneNumberUtils
) : ConversationRepository {

    private val dao = db.conversationDao()
    private val messageDao = db.messageDao()

    override fun getConversations(unreadAtTop: Boolean, archived: Boolean): Observable<List<Conversation>> =
        (if (unreadAtTop) dao.observeListedUnreadFirst(archived) else dao.observeListed(archived))
            .toObservable()
            .map { conversations -> conversations.map(ConversationWithRelations::toModel) }

    override fun getHiddenConversations(unreadAtTop: Boolean): Observable<List<Conversation>> =
        dao.observeHidden(unreadAtTop)
            .toObservable()
            .map { conversations -> conversations.map(ConversationWithRelations::toModel) }

    override fun getConversationsSnapshot(unreadAtTop: Boolean): List<Conversation> =
        (if (unreadAtTop) dao.getListedUnreadFirst(false) else dao.getListed(false))
            .map(ConversationWithRelations::toModel)

    override fun getTopConversations(): List<Conversation> {
        val since = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
        val recentCounts = messageDao.getMessageCountsSince(since).associate { it.threadId to it.count }

        return dao.getRecent(since)
            .map(ConversationWithRelations::toModel)
            .sortedWith(compareByDescending<Conversation> { conversation -> conversation.pinned }
                .thenByDescending { conversation -> recentCounts[conversation.id] ?: 0 })
    }

    override fun getConversationNames(): List<String> = dao.getNames()

    override fun setConversationName(id: Long, name: String) =
        Completable.fromAction {
            dao.setName(id, name)
            note { "conversation $id: a name of its own set=${name.isNotBlank()}" }
        }
            .subscribeOn(Schedulers.io()) // Ensure the operation is performed on a background thread

    override fun searchConversations(query: CharSequence): List<SearchResult> {
        val searchQuery = query.toString()
        val conversations = dao.getSearchable().map(ConversationWithRelations::toModel)
        val conversationsById = conversations.associateBy { conversation -> conversation.id }

        // The text of a message is its body for an SMS and the text of its parts for an MMS, and a
        // message counts once however many of its parts match. Only the matches are kept, as the
        // conversation each of them belongs to.
        val threadIdsOfMatches = messageDao.getTexts().use { cursor ->
            val messageId = cursor.getColumnIndexOrThrow("messageId")
            val threadId = cursor.getColumnIndexOrThrow("threadId")
            val text = cursor.getColumnIndexOrThrow("text")
            buildMap {
                while (cursor.moveToNext()) {
                    if (cursor.getString(text).contains(searchQuery, ignoreCase = true)) {
                        put(cursor.getLong(messageId), cursor.getLong(threadId))
                    }
                }
            }
        }

        val messagesByConversation = threadIdsOfMatches.values
            .groupingBy { threadId -> threadId }
            .eachCount()
            .mapNotNull { (threadId, count) ->
                conversationsById[threadId]?.let { conversation -> SearchResult(searchQuery, conversation, count) }
            }
            .sortedByDescending { result -> result.messages }

        val nameQuery = searchQuery.removeAccents()
        return conversations
            .filter { conversation -> conversationFilter.filter(conversation, nameQuery) }
            .map { conversation -> SearchResult(searchQuery, conversation, 0) } + messagesByConversation
    }

    override fun getBlockedConversations(): List<Conversation> =
        dao.getBlocked().map(ConversationWithRelations::toModel)

    override fun observeBlockedConversations(): Observable<List<Conversation>> =
        dao.observeBlocked()
            .toObservable()
            .map { conversations -> conversations.map(ConversationWithRelations::toModel) }

    override fun observeConversation(threadId: Long): Observable<Optional<Conversation>> =
        dao.observe(threadId)
            .toObservable()
            .map { conversations -> Optional(conversations.firstOrNull()?.toModel()) }

    override fun getConversation(threadId: Long) = dao.get(threadId)?.toModel()

    override fun updateSendAsGroup(threadId: Long, sendAsGroup: Boolean) =
        dao.setSendAsGroup(threadId, sendAsGroup)

    override fun getUnseenIds(archived: Boolean) = dao.getUnseenIds(archived)

    override fun getUnreadIds(archived: Boolean) = dao.getUnreadIds(archived)

    override fun getConversationAndLastSenderContactName(threadId: Long): Pair<Conversation?, String?>? =
        getConversation(threadId)
            ?.let { conversation ->
                val conversationLastSmsSender: String? = conversation.recipients.find { recipient ->
                    phoneNumberUtils.compare(recipient.address, conversation.lastMessage!!.address)
                }?.contact?.name

                Pair(conversation, conversationLastSmsSender)
            }

    override fun getConversations(vararg threadIds: Long): List<Conversation> =
        dao.get(threadIds.toList()).map(ConversationWithRelations::toModel)

    override fun getUnmanagedConversations(): Observable<List<Conversation>> =
        dao.observeLatest()
            .toObservable()
            .map { conversations -> conversations.map(ConversationWithRelations::toModel) }

    override fun getRecipients(): List<Recipient> = dao.getRecipients().map(RecipientWithContact::toModel)

    override fun getUnmanagedRecipients(): Observable<List<Recipient>> =
        dao.observeRecipientsWithContact()
            .toObservable()
            .map { recipients -> recipients.map(RecipientWithContact::toModel) }

    override fun getRecipient(recipientId: Long): Recipient? = dao.getRecipient(recipientId)?.toModel()

    override fun createConversation(threadId: Long, sendAsGroup: Boolean, onCreate: ((Conversation) -> Unit)?) =
        createConversationFromCp(threadId, sendAsGroup, onCreate)

    override fun getConversation(addresses: Collection<String>): Conversation? =
        dao.getAll()
            .map(ConversationWithRelations::toModel)
            .filter { conversation -> conversation.isWith(addresses) }
            .maxByOrNull { conversation -> conversation.lastMessage?.date ?: 0 }

    private fun Conversation.isWith(addresses: Collection<String>) = recipients.size == addresses.size &&
            recipients.all { recipient ->
                addresses.any { address -> phoneNumberUtils.compare(address, recipient.address) }
            }

    override fun createConversation(addresses: Collection<String>, sendAsGroup: Boolean) =
        TelephonyCompat.getOrCreateThreadId(context, addresses.toSet())
            .also { if (it == 0L) note { "no conversation made: the phone gave no thread" } }
            .takeIf { it != 0L }
            ?.let { providerThreadId ->
                createConversationFromCp(providerThreadId, sendAsGroup) ?:
                    createEmptyConversation(providerThreadId, addresses, sendAsGroup)
            }

    override fun getOrCreateConversation(threadId: Long, sendAsGroup: Boolean, onCreate: ((Conversation) -> Unit)?) =
        getConversation(threadId) ?: createConversation(threadId, sendAsGroup, onCreate)

    override fun getOrCreateConversation(addresses: Collection<String>, sendAsGroup: Boolean) =
        // What is already known wins, and the provider is only asked for addresses never seen
        // before. Asking it every time looks tidier but is not safe: it does not always answer the
        // same thread twice for a conversation that has no message in it yet, so on a device that
        // behaves that way every call would hand back a new thread and leave a trail of empty
        // conversations behind it.
        getConversation(addresses) ?: createConversation(addresses, sendAsGroup)

    override fun getConversationToSendIn(threadId: Long): Conversation? {
        val conversation = getOrCreateConversation(threadId) ?: run {
            note { "no conversation to send in: thread $threadId can't be found or made" }
            return null
        }
        if (conversation.lastMessage != null) return conversation

        val addresses = conversation.recipients.map { recipient -> recipient.address }
        val providerThreadId = TelephonyCompat.getOrCreateThreadId(context, addresses.toSet())
        if (providerThreadId == 0L || providerThreadId == threadId) return conversation

        note { "empty conversation $threadId goes on as $providerThreadId, the thread the phone gives now" }
        val next = createConversationFromCp(providerThreadId, conversation.sendAsGroup)
            ?: createEmptyConversation(providerThreadId, addresses, conversation.sendAsGroup)
        conversation.subId?.let { subId -> setSubscription(providerThreadId, subId) }
        return next
    }

    override fun saveDraft(threadId: Long, draft: String) =
        dao.setDraft(threadId, draft, System.currentTimeMillis())

    override fun updateConversations(threadIds: Collection<Long>) {
        // This is what gives a conversation the last message the list requires to show it, so
        // an empty set here means whatever was just sent leaves its conversation invisible.
        note { "refreshing the last message of conversations $threadIds" }

        dao.updateLastMessage(threadIds)
    }

    override fun markArchived(vararg threadIds: Long) = dao.setArchived(threadIds.toList(), true)

    override fun markUnarchived(threadIds: Collection<Long>) = dao.setArchived(threadIds, false)

    override fun markPinned(vararg threadIds: Long) = dao.setPinned(threadIds.toList(), true)

    override fun markUnpinned(vararg threadIds: Long) = dao.setPinned(threadIds.toList(), false)

    override fun setHidden(threadIds: Collection<Long>, hidden: Boolean) = dao.setHidden(threadIds, hidden)

    override fun setSubscription(threadId: Long, subId: Int?) = dao.setSubscription(threadId, subId)

    override fun markBlocked(threadIds: Collection<Long>, blockingClient: Int, blockReason: String?) {
        note { "conversations $threadIds marked blocked by blocking client $blockingClient" }
        dao.markBlocked(threadIds, blockingClient, blockReason)
    }

    override fun markUnblocked(vararg threadIds: Long) {
        note { "conversations ${threadIds.toList()} marked unblocked" }
        dao.markUnblocked(threadIds.toList())
    }

    override fun deleteConversations(vararg threadIds: Long) {
        note { "deleting ${threadIds.size} conversations here and in the phone's store" }
        dao.delete(threadIds.toList(), messageDao, keepHidden = true)

        threadIds.forEach {
            context.contentResolver.delete(
                ContentUris.withAppendedId(TelephonyCompat.THREADS_CONTENT_URI, it),
                null,
                null
            )
        }
    }

    /**
     * Returns a [Conversation] from the system SMS ContentProvider, based on the [threadId]
     *
     * It should be noted that even if we have a valid [threadId], that does not guarantee that
     * we can return a [Conversation]. On some devices, the ContentProvider won't return the
     * conversation unless it contains at least 1 message
     */
    private fun createConversationFromCp(
        threadId: Long,
        sendAsGroup: Boolean,
        onCreate: ((Conversation) -> Unit)? = null
    ) =
        tryOrNull(true) {
            cursorToConversation.getConversationsCursor()
                ?.use { it.map(cursorToConversation::map) }
                ?.firstOrNull { conversation -> conversation.id == threadId }
                ?.also { conversation ->
                    val contacts = db.contactDao().getAll().map(ContactWithNumbers::toModel)

                    // match recipients from provider to the known contacts
                    val matchedRecipients = conversation.recipients
                        .mapNotNull { recipient ->
                            // map the recipient cursor to a list of recipients
                            cursorToRecipient.getRecipientCursor(recipient.id)?.use { cursor ->
                                cursor.map { cursorToRecipient.map(it) }
                            }
                        }
                        .flatten()
                        .map { recipient ->
                            recipient.apply {
                                contact = contacts.firstOrNull { contact ->
                                    contact.numbers.any {
                                        phoneNumberUtils.compare(it.address, address)
                                    }
                                }
                            }
                        }

                    conversation.apply {
                        recipients = matchedRecipients

                        this.sendAsGroup =
                            if (recipients.size <= 1) false
                            else sendAsGroup

                        lastMessage = messageDao.getNewest(threadId)?.toModel()
                    }

                    // Let the caller seed initial state (e.g. blocked) so it is part of
                    // the very first commit, instead of a follow-up transaction that a live inbox
                    // query would briefly observe (which caused blocked spam to flash in the list).
                    onCreate?.invoke(conversation)

                    // The list only shows a conversation that has recipients and a last
                    // message, so both counts decide whether it is ever seen.
                    note {
                        "conversation $threadId built from the provider: " +
                                "${conversation.recipients.size} recipient(s), " +
                                "last message ${conversation.lastMessage?.id ?: "none"}, " +
                                "archived ${conversation.archived}"
                    }

                    insertNew(conversation)
                } ?: run {
                    note { "conversation $threadId is not in the provider's list" }
                    null
                }
        }

    /**
     * In some cases [createConversationFromCp] will return null if there are no messages present in the convo.
     * In order to allow the conversation to be accessed
     * we need to create an empty conversation in the database to match the conversation created in the content provider.
     *
     * This is a bit of a hack, but is necessary on devices running HyperOS or variants.
     */
    private fun createEmptyConversation(threadId: Long, addresses: Collection<String>, sendAsGroup: Boolean): Conversation {
        val contacts = db.contactDao().getAll().map(ContactWithNumbers::toModel)
        // The provider numbered these addresses as it made the thread, and the recipients keep those
        // numbers. Made up without one, they were all recipient 0: a single row each new
        // conversation wrote over in turn, and the number the app's own colour is kept under, so
        // choosing a colour for such a conversation recoloured the whole app.
        val numbered = cursorToRecipient.getRecipientCursor()
            ?.use { cursor -> cursor.map(cursorToRecipient::map) }
            .orEmpty()
        val matchedRecipients = addresses.map { address ->
            (numbered.firstOrNull { recipient -> phoneNumberUtils.compare(recipient.address, address) }
                ?: Recipient()).apply {
                this.address = address
                contact = contacts.firstOrNull { contact ->
                    contact.numbers.any {
                        phoneNumberUtils.compare(it.address, address)
                    }
                }
            }
        }
        val conversation = Conversation().apply {
            id = threadId
            recipients = matchedRecipients
            this.sendAsGroup =
                if (recipients.size <= 1) false
                else sendAsGroup
        }
        note {
            "conversation $threadId was not in the provider, built from the addresses " +
                    "given: ${matchedRecipients.size} recipient(s)"
        }

        insertNew(conversation)
        return conversation
    }

    /**
     * Android forgets a thread once emptied of its messages, and numbers the next one with the same
     * people anew. A conversation emptied here then goes on under that number, as left empty beside
     * the new one it would be the one opened to write to them, or the one still on screen.
     */
    private fun insertNew(conversation: Conversation) = db.runInTransaction {
        val addresses = conversation.recipients.map { recipient -> recipient.address }
        val emptied = dao.getEmpty()
            .map(ConversationWithRelations::toModel)
            .filter { empty -> empty.id != conversation.id && empty.isWith(addresses) }

        emptied.maxByOrNull { empty -> empty.draftDate }?.let { previous ->
            conversation.name = previous.name
            conversation.pinned = previous.pinned
            conversation.draft = previous.draft
            conversation.draftDate = previous.draftDate
            conversation.sendAsGroup = previous.sendAsGroup
        }
        if (emptied.isNotEmpty()) {
            note { "conversation ${conversation.id} takes over from emptied ones with the same people" }
        }
        conversation.hidden = emptied.any { empty -> empty.hidden }

        dao.upsert(conversation)
        dao.delete(emptied.map { empty -> empty.id }, messageDao, keepHidden = false)
    }

}
