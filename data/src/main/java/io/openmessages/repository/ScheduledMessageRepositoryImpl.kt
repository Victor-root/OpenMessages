package io.openmessages.repository

import io.openmessages.database.AppDatabase
import io.openmessages.model.ScheduledMessage
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Observable
import javax.inject.Inject

class ScheduledMessageRepositoryImpl @Inject constructor(
    private val db: AppDatabase
) : ScheduledMessageRepository {

    private val dao = db.scheduledMessageDao()

    override fun saveScheduledMessage(
        date: Long,
        subId: Int,
        recipients: List<String>,
        sendAsGroup: Boolean,
        body: String,
        attachments: List<String>,
        conversationId: Long
    ): ScheduledMessage {
        return db.runInTransaction<ScheduledMessage> {
            val id = (dao.getMaxId() ?: -1) + 1

            val message = ScheduledMessage(id, date, subId, recipients, sendAsGroup, body,
                attachments, conversationId)

            dao.upsert(message)

            message
        }
    }

    override fun updateScheduledMessage(scheduledMessage: ScheduledMessage) {
        dao.upsert(scheduledMessage)
    }

    override fun getScheduledMessages(): Observable<List<ScheduledMessage>> {
        return dao.observeListed().toObservable()
    }

    override fun getScheduledConversationIds(): Observable<Set<Long>> {
        return dao.observeConversationIds().toObservable().map { ids -> ids.toSet() }
    }

    override fun getScheduledMessagesSnapshot(): List<ScheduledMessage> {
        return dao.getAll()
    }

    override fun getScheduledMessage(id: Long): ScheduledMessage? {
        return dao.get(id)
    }

    override fun getScheduledMessagesForConversation(conversationId: Long): Observable<List<ScheduledMessage>> {
        return dao.observeForConversation(conversationId).toObservable()
    }

    override fun deleteScheduledMessage(id: Long) {
        dao.delete(id)
        note { "scheduled message $id deleted" }
    }

    override fun deleteScheduledMessages(ids: List<Long>) {
        ids.forEach { deleteScheduledMessage(it) }
    }

    override fun getAllScheduledMessageIdsSnapshot(): List<Long> {
        return dao.getAllIds()
    }
}
