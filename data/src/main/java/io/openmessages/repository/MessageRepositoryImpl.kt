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

import io.openmessages.manager.MessageTransaction
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.provider.BaseColumns
import android.provider.MediaStore
import android.provider.Telephony
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.telephony.SmsManager
import android.text.format.DateUtils
import android.webkit.MimeTypeMap
import androidx.core.content.contentValuesOf
import com.google.android.mms.pdu_alt.ContentType
import com.google.android.mms.pdu_alt.PduHeaders
import com.klinker.android.send_message.SmsManagerFactory
import io.openmessages.common.util.extensions.now
import io.openmessages.compat.TelephonyCompat
import io.openmessages.database.AppDatabase
import io.openmessages.database.MessageDao
import io.openmessages.database.MessageWithRelations
import io.openmessages.database.PartWithMessages
import io.openmessages.extensions.Optional
import io.openmessages.extensions.isImage
import io.openmessages.extensions.isSmil
import io.openmessages.extensions.isText
import io.openmessages.extensions.isVideo
import io.openmessages.extensions.map
import io.openmessages.extensions.resourceExists
import io.openmessages.manager.ActiveConversationManager
import io.openmessages.mapper.CursorToMessage
import io.openmessages.mapper.CursorToPart
import io.openmessages.model.Attachment
import io.openmessages.model.Message
import io.openmessages.model.Message.Companion.TYPE_MMS
import io.openmessages.model.Message.Companion.TYPE_SMS
import io.openmessages.model.MmsPart
import io.openmessages.receiver.MessageDeliveredReceiver
import io.openmessages.receiver.MessageSentReceiver
import io.openmessages.receiver.SendDelayedMessageReceiver
import io.openmessages.receiver.SendDelayedMessageReceiver.Companion.MESSAGE_ID_EXTRA
import io.openmessages.util.ImageUtils
import io.openmessages.util.PhoneNumberUtils
import io.openmessages.util.Preferences
import io.openmessages.util.VideoUtils
import io.openmessages.util.kb
import io.openmessages.util.mime
import io.openmessages.util.note
import io.openmessages.util.noteFailure
import io.openmessages.util.sha256
import io.openmessages.util.tryOrNull
import io.reactivex.rxjava3.core.Flowable
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.BehaviorSubject
import io.reactivex.rxjava3.subjects.Subject
import timber.log.Timber
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

@Singleton
open class MessageRepositoryImpl @Inject constructor(
    private val activeConversationManager: ActiveConversationManager,
    private val context: Context,
    private val conversationRepo: ConversationRepository,
    private val db: AppDatabase,
    private val phoneNumberUtils: PhoneNumberUtils,
    private val prefs: Preferences,
    private val reactions: EmojiReactionRepository,
    private val syncRepository: SyncRepository,
    private val cursorToMessage: CursorToMessage,
    private val cursorToPart: CursorToPart,
) : MessageRepository {

    private val dao = db.messageDao()

    /** The delayed messages sent or cancelled already, see [endDelay] */
    private val endedDelays: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    override val deduplicationProgress: Subject<MessageRepository.DeduplicationProgress> =
        BehaviorSubject.createDefault(MessageRepository.DeduplicationProgress.Idle)

    companion object {
        const val TELEPHONY_UPDATE_CHUNK_SIZE = 200

        /** How far back a received message that the app missed is looked for */
        private const val NOT_TAKEN_IN_DAYS = 3

        /** How long Android may take to report on a message, and how far back those without one are looked for */
        private const val SEND_REPORT_MINUTES = 15
        private const val INTERRUPTED_SEND_DAYS = 3

        /** Enough for the estimate below to settle; a stop in case it never does. */
        private const val MAX_COMPRESSION_ATTEMPTS = 6

        /**
         * What an image that has to be shrunk is encoded at.
         *
         * Under the default because an image losing most of its pixels to fit cannot also afford to
         * spend what it has left on detail nobody will make out at that size. Every byte not spent
         * on it is a pixel kept, and pixels are what was actually missing.
         */
        private const val COMPRESSED_IMAGE_QUALITY = 75
    }

    /**
     * Keeps the messages whose text holds [query], all of them when it is empty. Matched here
     * rather than in the query, where SQLite only ignores the case of ASCII letters.
     */
    private fun List<Message>.matching(query: String) = when (query.isEmpty()) {
        true -> this
        false -> filter { message ->
            message.body.contains(query, ignoreCase = true) ||
                    message.parts.any { part -> part.text?.contains(query, ignoreCase = true) == true }
        }
    }

    override fun getMessages(threadId: Long, query: String): Observable<List<Message>> =
        dao.observeMessages(threadId)
            .toObservable()
            .map { messages -> messages.map(MessageWithRelations::toModel).matching(query) }

    override fun getMessagesSync(threadId: Long, query: String): List<Message> =
        dao.getMessages(threadId).map(MessageWithRelations::toModel).matching(query)

    override fun getMessagesSince(threadId: Long, since: Long): Observable<List<Message>> =
        dao.observeMessagesSince(threadId, since)
            .toObservable()
            .map { messages -> messages.map(MessageWithRelations::toModel) }

    override fun getDateOfLatest(threadId: Long, count: Int) = dao.dateBack(threadId, count - 1) ?: 0L

    override fun getMessage(messageId: Long) = dao.get(messageId)?.toModel()

    override fun getMessages(messageIds: Collection<Long>): List<Message> =
        dao.get(messageIds).map(MessageWithRelations::toModel)

    override fun getMessageForPart(id: Long) = dao.getMessageForPart(id)?.toModel()

    override fun observeLastIncomingMessage(threadId: Long): Observable<Optional<Message>> =
        dao.observeLatestInBoxes(
            threadId,
            smsBoxes = listOf(Sms.MESSAGE_TYPE_INBOX, Sms.MESSAGE_TYPE_ALL),
            mmsBoxes = listOf(Mms.MESSAGE_BOX_INBOX, Mms.MESSAGE_BOX_ALL)
        )
            .toObservable()
            .map { messages -> Optional(messages.firstOrNull()?.toModel()) }

    override fun getUnreadCount() = db.conversationDao().getUnreadCount()

    override fun getPart(id: Long) = dao.getPart(id)?.toModel()

    override fun getPartsForConversation(threadId: Long): Observable<List<MmsPart>> =
        dao.observePartsForConversation(threadId)
            .toObservable()
            .map { parts -> parts.map(PartWithMessages::toModel) }

    override fun savePart(id: Long): Uri? {
        val part = getPart(id) ?: run {
            note { "part $id not saved: it is not in the database" }
            return null
        }

        val fileName = if (part.isImage() || part.isVideo()) {
            val subtype = part.type.substringAfterLast('/')
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(part.type) ?: subtype
            // fileDateAndTime is divided by 1000 in order to remove the extra 0's after date and time
            // This way the file name isn't so long.
            val fileDateAndTime = part.messages.firstOrNull()?.date?.div(1000)
            "OpenMessages_${subtype}_$fileDateAndTime.$extension"
        } else {
            File(part.getBestFilename()).name
        }

        val values = contentValuesOf(
            MediaStore.MediaColumns.DISPLAY_NAME to fileName,
            MediaStore.MediaColumns.MIME_TYPE to part.type,
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            values.put(
                MediaStore.MediaColumns.RELATIVE_PATH, when {
                    part.isImage() -> "${Environment.DIRECTORY_PICTURES}/OpenMessages"
                    part.isVideo() -> "${Environment.DIRECTORY_MOVIES}/OpenMessages"
                    else -> "${Environment.DIRECTORY_DOWNLOADS}/OpenMessages"
                }
            )
        }

        val contentUri = when {
            part.isImage() -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            part.isVideo() -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                MediaStore.Downloads.EXTERNAL_CONTENT_URI

            else -> MediaStore.Files.getContentUri("external")
        }

        val uri = context.contentResolver.insert(contentUri, values)
        note {
            if (uri == null) "part $id (${mime(part.type)}) not saved: the system gave no place for it"
            else "saving part $id (${mime(part.type)})"
        }

        uri?.let {
            context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                context.contentResolver.openInputStream(part.getUri())?.use { inputStream ->
                    inputStream.copyTo(outputStream, 1024)
                } ?: note { "part $id has nothing to read" }
            } ?: note { "part $id not written: its new place cannot be opened" }
            note { "part $id: writing over" }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.update(
                    uri,
                    contentValuesOf(MediaStore.MediaColumns.IS_PENDING to 0),
                    null,
                    null
                )
                note { "part $id marked as not pending" }
            }
        }

        return uri
    }

    override fun getUnreadUnseenMessages(threadId: Long): List<Message> =
        dao.getUnreadUnseen(threadId).map(MessageWithRelations::toModel)

    override fun getUnreadMessages(threadId: Long): List<Message> =
        dao.getUnread(threadId).map(MessageWithRelations::toModel)

    override fun observeUnreadMessages(threadId: Long): Observable<List<Message>> =
        dao.observeUnread(threadId)
            .toObservable()
            .map { messages -> messages.map(MessageWithRelations::toModel) }

    override fun observeUnreadCounts(): Observable<Map<Long, Int>> =
        dao.observeUnreadCounts()
            .toObservable()
            .map { counts -> counts.associate { unread -> unread.threadId to unread.count } }

    // marks all messages in threads as read and/or seen in the native provider
    private fun telephonyMarkSeenRead(
        seen: Boolean?,
        read: Boolean?,
        threadIds: Collection<Long>,
    ): Int {
        if (((seen == null) && (read == null)) || threadIds.isEmpty())
            return -1

        var countUpdated = 0

        // 'read' can be modified at the conversation level which updates all messages
        read?.let {
            tryOrNull(true) {
                // chunked so where clause doesn't get too long if there are many threads
                threadIds.forEach {
                    countUpdated += context.contentResolver.update(
                        ContentUris.withAppendedId(
                            Telephony.MmsSms.CONTENT_CONVERSATIONS_URI,
                            it
                        ),
                        contentValuesOf(Sms.READ to read),
                        "${Sms.READ} = ${if (read) 0 else 1}",
                        null
                    )
                }
            }
        }

        seen?.let {
            // 'seen' has to be modified at the messages level
            threadIds.chunked(TELEPHONY_UPDATE_CHUNK_SIZE).forEach {
                // chunked for smaller where clause size
                val values = contentValuesOf(Sms.SEEN to seen)
                val whereClause = "${Sms.SEEN} = ${if (seen) 0 else 1} " +
                        "and ${Sms.THREAD_ID} in (${it.joinToString(",")})"

                // sms messages
                tryOrNull(true) {
                    countUpdated += context.contentResolver.update(
                        Sms.CONTENT_URI, values, whereClause, null
                    )
                }

                // mms messages
                tryOrNull(true) {
                    countUpdated += context.contentResolver.update(
                        Mms.CONTENT_URI, values, whereClause, null
                    )
                }
            }
        }

        note { "seen $seen, read $read for ${threadIds.size} thread(s): $countUpdated system row(s) changed" }

        return countUpdated  // a mix of convo and message updates, so not overly useful. meh
    }

    override fun markAllSeen(): Int {
        val threadIds = db.runInTransaction<List<Long>> {
            dao.getUnseenThreadIds().also { dao.markAllSeen() }
        }

        return telephonyMarkSeenRead(true, null, threadIds)
    }

    override fun markSeen(threadIds: Collection<Long>): Int {
        dao.markSeen(threadIds)

        return telephonyMarkSeenRead(true, null, threadIds)
    }

    override fun markRead(threadIds: Collection<Long>): Int {
        if (threadIds.isEmpty()) return 0

        dao.markRead(threadIds)

        return telephonyMarkSeenRead(seen = true, read = true, threadIds = threadIds)
    }

    override fun markUnread(threadIds: Collection<Long>): Int {
        if (threadIds.isEmpty()) return 0

        dao.markLastMessagesUnread(threadIds)

        // Only the last message, as above: marking the whole conversation unread in the system's
        // messages would have the next sync count every one of them
        note { "marking the last message of ${threadIds.size} thread(s) unread" }
        return dao.getLastMessages(threadIds).sumOf { message ->
            tryOrNull(true) {
                context.contentResolver.update(
                    message.getUri(), contentValuesOf(Sms.READ to 0), null, null
                )
            } ?: 0
        }
    }

    private fun syncProviderMessage(uri: Uri, sendAsGroup: Boolean): Message? {
        // if uri doesn't have valid type
        val type = when {
            uri.toString().contains(TYPE_MMS) -> TYPE_MMS
            uri.toString().contains(TYPE_SMS) -> TYPE_SMS
            // Returning null here loses the message to the app while leaving it in the provider,
            // so it still goes out and simply never appears. Worth saying out loud.
            else -> {
                note { "sync back: the provider uri names neither sms nor mms, message left out" }
                return null
            }
        }

        // if uri doesn't have a valid id, fail
        val contentId = tryOrNull(false) { ContentUris.parseId(uri) } ?: run {
            note { "sync back: no id to read in the provider uri, message left out" }
            return null
        }

        val stableUri = when (type) {
            TYPE_MMS -> ContentUris.withAppendedId(Mms.CONTENT_URI, contentId)
            else -> ContentUris.withAppendedId(Sms.CONTENT_URI, contentId)
        }

        // In one transaction, for the message not to be stored twice when a sync running just now has
        // read it already
        return db.runInTransaction<Message?> {
            context.contentResolver.query(
                stableUri, null, null, null, null
            )?.use { cursor ->
                // if there are no rows, return null. else, move to the first row
                if (!cursor.moveToFirst()) {
                    note { "sync back: $stableUri was written but reads back with no row" }
                    return@runInTransaction null
                }

                cursorToMessage.map(Pair(cursor, CursorToMessage.MessageColumns(cursor))).apply {
                    dao.findId(type, contentId, -1)?.let { existingId -> id = existingId }
                    this.sendAsGroup = sendAsGroup

                    if (isMms()) {
                        parts = cursorToPart.getPartsCursor(contentId)
                            ?.use { it.map(cursorToPart::map) }
                            .orEmpty()
                    }

                    note { "sync back: $stableUri is message id $id on thread $threadId" }

                    // The provider decides which thread a message ends up on, and it is free to pick
                    // one other than the thread the conversation was opened against: the addresses are
                    // resolved once to open the conversation and again, normalised, to write the
                    // message, and the two need not agree. Whichever thread it chose, the message is on
                    // it now, so the conversation for that thread has to exist. Without this the
                    // refresh that follows a send looks for a conversation that was never created,
                    // quietly does nothing, and the conversation stays out of the list for good while
                    // the message itself goes out. The sync path has always done this; sending had not.
                    conversationRepo.getOrCreateConversation(threadId)

                    dao.upsert(this)
                }
            } ?: run {
                note { "sync back: $stableUri was written but cannot be queried" }
                null
            }
        }
    }

    override fun getMaxVideoDuration(subId: Int): Long {
        return VideoUtils.maxDuration(getMmsBudget(SmsManagerFactory.createSmsManager(context, subId)).toLong())
    }

    /** What the carrier allows, empty where Android has nothing from it, as without a SIM */
    private val SmsManager.carrierLimits: Bundle get() = carrierConfigValues ?: Bundle.EMPTY

    /**
     * What an MMS sent through [smsManager] may weigh
     */
    private fun getMmsBudget(smsManager: SmsManager): Double {
        return when (prefs.mmsSize.get()) {
            -1 -> smsManager.carrierLimits.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE)
                .takeIf { it > 0 }
                ?: (300 * 1024) // what Android settles on when a carrier states no maximum
            0 -> Int.MAX_VALUE
            else -> prefs.mmsSize.get() * 1024
        } * 0.9 // Ugly, but buys us a bit of wiggle room
    }

    override fun outgoingSmsPreview(subId: Int, threadId: Long, address: String, body: String): Message? {
        val stripUnicode = prefs.unicode.get()
        val text = MessageTransaction.outgoingText(body, prefs.signature.get(), stripUnicode)
        if (MessageTransaction.checkMMS(text, 1, 0, false, prefs.longAsMms.get(), stripUnicode)) {
            note { "no preview of the message being sent: it goes as an mms" }
            return null
        }

        return Message(
            threadId = threadId, address = address, boxId = Sms.MESSAGE_TYPE_OUTBOX,
            type = Message.TYPE_SMS, date = now(), body = text.orEmpty(), read = true, seen = true,
            subId = subId
        )
    }

    override fun sendNewMessages(
        subId: Int, threadId: Long, toAddresses: Collection<String>, body: String,
        attachments: Collection<Attachment>, sendAsGroup: Boolean, delayMs: Int, reactionTo: Long?
    ) = sendNewMessages(
        subId, threadId, toAddresses, body, if (reactionTo == null) prefs.signature.get() else "",
        attachments, sendAsGroup, delayMs, reactionTo)

    private fun sendNewMessages(
        subId: Int, threadId: Long, toAddresses: Collection<String>, body: String, signature: String,
        attachments: Collection<Attachment>, sendAsGroup: Boolean, delayMs: Int, reactionTo: Long? = null
    ): Collection<Message> {
        note {
            "sending: thread $threadId, subscription $subId, ${toAddresses.size} recipient(s), " +
                    "${attachments.size} attachment(s), group $sendAsGroup, delay $delayMs ms"
        }

        val parts = mutableListOf<com.google.android.mms.MMSPart>()

        if (attachments.isNotEmpty()) {
            val smsManager = SmsManagerFactory.createSmsManager(context, subId)

            // A carrier config answers 0 for anything it doesn't carry, which is what a device
            // gets when the config never loaded or the carrier is not one it knows. Zero is not a
            // limit: as a size it scales the image away to nothing, which Glide refuses outright,
            // and as a budget it leaves no room for the message at all. Only a positive number
            // states a limit, so anything else is read as none being known, which is the same
            // position the app is in when the user set the size themselves.
            val maxWidth = smsManager.carrierLimits
                .getInt(SmsManager.MMS_CONFIG_MAX_IMAGE_WIDTH)
                .takeIf { prefs.mmsSize.get() == -1 && it > 0 }
                ?: Int.MAX_VALUE

            val maxHeight = smsManager.carrierLimits
                .getInt(SmsManager.MMS_CONFIG_MAX_IMAGE_HEIGHT)
                .takeIf { prefs.mmsSize.get() == -1 && it > 0 }
                ?: Int.MAX_VALUE

            var remainingBytes = getMmsBudget(smsManager)
            note { "mms budget ${kb(remainingBytes)} (size setting ${prefs.mmsSize.get()})" }

            remainingBytes -= body.takeIf { it.isNotEmpty() }?.toByteArray()?.size ?: 0

            // What the message is allowed to weigh and what is being asked to fit in it. Only
            // images and videos are ever shrunk, so an attachment reported as anything else goes
            // in whole however large it is, and the type below is what decides that.
            note {
                "attachments: " + attachments.joinToString { attachment ->
                    "${mime(attachment.getType(context))} ${kb(attachment.getSize(context))}" +
                            if (attachment.isImage(context) || attachment.isVideo(context)) " (shrinkable)"
                            else " (as is)"
                }
            }

            // An image the phone can't read can't be shrunk either: it goes as the file it is
            val readableImages = attachments
                .filter { it.isImage(context) && ImageUtils.isReadable(context, it.uri) }
                .toSet()

            // Attach those that can't be compressed (ie. everything but images and videos)
            parts += attachments
                .filter { it !in readableImages && !it.isVideo(context) }
                // filter in only items that exist (user may have deleted the file)
                .filter { it.uri.resourceExists(context) }
                .map {
                    remainingBytes -= it.getResourceBytes(context).size
                    val part = com.google.android.mms.MMSPart().apply {
                        MimeType = it.getType(context)
                        Name = it.getName(context)
                        Data = it.getResourceBytes(context)
                    }

                    // release the attachment hold on the image bytes so the GC can reclaim
                    it.releaseResourceBytes()

                    part
                }

            val images = readableImages
                // filter in only items that exist (user may have deleted the file)
                .filter { it.uri.resourceExists(context) }

            // Each video gets an even share of what is left, alongside the images, which then
            // shrink to whatever the videos didn't take. One already within its share goes as it is.
            val videos = attachments
                .filter { it.isVideo(context) }
                .filter { it.uri.resourceExists(context) }
            val videoShare = remainingBytes.toLong() / (videos.size + images.size).coerceAtLeast(1)
            parts += videos.map { video ->
                val size = video.getSize(context)
                val scaled = if (size in 0..videoShare) null
                    else VideoUtils.getScaledVideo(context, video.uri, videoShare)
                val bytes = scaled ?: video.getResourceBytes(context)
                remainingBytes -= bytes.size
                video.releaseResourceBytes()
                note {
                    "video of ${kb(size)} for a share of ${kb(videoShare)}: " +
                            if (scaled != null) "re-encoded to ${kb(scaled.size)}" else "sent as it is"
                }

                com.google.android.mms.MMSPart().apply {
                    MimeType = if (scaled != null) ContentType.VIDEO_MP4 else video.getType(context)
                    Name = video.getName(context)
                        .let { name -> if (scaled != null) name.substringBeforeLast('.') + ".mp4" else name }
                    Data = bytes
                }
            }

            // Encoding an image at full size is the slowest thing here, and the result is thrown
            // away whenever it lands over budget, which for a photo off a phone camera it always
            // does. A file already heavier on its own than the whole message may weigh cannot come
            // out under it, so that much is settled from the file and the encoding is not done:
            // the shrinking below starts from the image's dimensions, which is where it was headed
            // anyway.
            val imageBytesByAttachment = images
                .filter { attachment -> attachment.getSize(context) <= remainingBytes }
                .associateWith {
                    when (it.getType(context) == "image/gif") {
                        true -> ImageUtils.getScaledGif(context, it.uri, maxWidth, maxHeight)
                        false -> ImageUtils.getScaledImage(context, it.uri, maxWidth, maxHeight)
                    }
                }
                .toMutableMap()

            // What each image counts as while the budget is divided between them: what it encoded
            // to where that was worth finding out, the size of the file itself where it was not.
            val imageSizes = images.associateWith { attachment ->
                imageBytesByAttachment[attachment]?.size?.toLong() ?: attachment.getSize(context)
            }

            val imageByteCount = imageSizes.values.sum()
            if (imageByteCount > remainingBytes) {
                images.forEach { attachment ->
                    val uri = attachment.uri
                    val originalSize = imageSizes.getValue(attachment)
                    val maxBytes = originalSize / imageByteCount.toFloat() * remainingBytes

                    // Get the image dimensions
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(
                        context.contentResolver.openInputStream(uri),
                        null,
                        options
                    )
                    val width = options.outWidth
                    val height = options.outHeight
                    val aspectRatio = width.toFloat() / height.toFloat()

                    var attempts = 0

                    // Null where the image was never encoded, which is the whole point above: it
                    // has nothing to compare against yet, so the first pass below is taken.
                    var scaledBytes = imageBytesByAttachment[attachment]

                    // The area to try next, as a fraction of the original. The opening guess takes
                    // a file's weight to follow its area, which is near enough to start from and
                    // not near enough to land on, so each attempt corrects it by what it actually
                    // produced. Stepping blindly down a fixed ladder instead, as this did, took
                    // five attempts to fit a photo and finished at half the size allowed: slow, and
                    // paid for in the picture. Aiming a little under each time settles it just
                    // below the mark rather than circling it.
                    var scale = maxBytes / originalSize * 0.9

                    while (scaledBytes == null || scaledBytes.size > maxBytes) {
                        if (scale <= 0 || attempts >= MAX_COMPRESSION_ATTEMPTS) {
                            Timber.w(
                                "Failed to compress ${
                                    originalSize / 1024
                                }Kb to ${maxBytes.toInt() / 1024}Kb"
                            )

                            // Give up on shrinking it, but not on sending it: an image that was
                            // never encoded has no bytes to fall back on yet, and leaving it out
                            // would drop it from the message without a word.
                            if (scaledBytes == null) {
                                imageBytesByAttachment[attachment] =
                                    when (attachment.getType(context) == "image/gif") {
                                        true -> ImageUtils.getScaledGif(
                                            context, uri, maxWidth, maxHeight
                                        )

                                        false -> ImageUtils.getScaledImage(
                                            context, uri, maxWidth, maxHeight,
                                            COMPRESSED_IMAGE_QUALITY
                                        )
                                    }
                            }

                            return@forEach
                        }

                        val newArea = scale * width * height
                        val newWidth = sqrt(newArea * aspectRatio).toInt()
                        val newHeight = (newWidth / aspectRatio).toInt()

                        // Nothing to ask for below a pixel, and asking is an error rather than a
                        // small image.
                        if (newWidth < 1 || newHeight < 1) {
                            scale = 0.0
                            continue
                        }

                        attempts++
                        scaledBytes = when (attachment.getType(context) == "image/gif") {
                            true -> ImageUtils.getScaledGif(
                                context, attachment.uri, newWidth, newHeight
                            )

                            false -> ImageUtils.getScaledImage(
                                context, attachment.uri, newWidth, newHeight,
                                COMPRESSED_IMAGE_QUALITY
                            )
                        }

                        note {
                            "compression attempt $attempts: ${kb(scaledBytes.size)}/${kb(maxBytes.toInt())} " +
                                    "($width*$height -> $newWidth*$newHeight)"
                        }

                        // How far off it landed is how far the next guess has to move.
                        scale *= maxBytes / scaledBytes.size * 0.9

                        // release the attachment hold on the image bytes so the GC can reclaim
                        attachment.releaseResourceBytes()
                    }

                    val compressedBytes = scaledBytes

                    note {
                        "compressed ${kb(originalSize)} to ${kb(compressedBytes.size)} with a target of " +
                                "${kb(maxBytes.toInt())} in $attempts attempts"
                    }
                    imageBytesByAttachment[attachment] = compressedBytes
                }
            }

            imageBytesByAttachment.forEach { (attachment, bytes) ->
                parts += com.google.android.mms.MMSPart().apply {
                    MimeType =
                        if (attachment.getType(context) == "image/gif") ContentType.IMAGE_GIF
                        else ContentType.IMAGE_JPEG
                    Name = attachment.getName(context)
                    Data = bytes
                }
            }
        }

        // What actually goes out, after any shrinking. Against the budget logged above, this says
        // whether the message was brought down to size or simply never was.
        note {
            "parts ready: ${parts.size} for ${attachments.size} attachment(s), " +
                    kb(parts.sumOf { part -> part.Data?.size ?: 0 })
        }

        // 3 stage sending process - stage 1, create records in os provider
        val group = (sendAsGroup && (toAddresses.size > 1))
        val messageUri = MessageTransaction.createMessage(
            context, subId, threadId, body, signature,
            toAddresses.map(phoneNumberUtils::normalizeNumber).toTypedArray(),
            // A reaction quotes the message as it is, for the phone receiving it to find it
            parts, group, prefs.longAsMms.get(), prefs.unicode.get() && reactionTo == null
        )

        if (messageUri == Uri.EMPTY) {
            note { "nothing sent: the message could not be written in the system's messages" }
            return listOf()
        }

        val message = syncProviderMessage(messageUri, group)
        if (message == null) {
            note { "nothing sent: $messageUri was written but could not be taken into the app" }
            return listOf()
        }

        note { "created message id ${message.id} on thread ${message.threadId} from $messageUri" }

        reactionTo?.let(::getMessage)?.let { target -> reactions.applyReaction(message, target) }

        if (delayMs > 0) {  // if delaying
            val sendTime = (now() + delayMs)

            // set delay time on the db message
            message.date = sendTime
            dao.setDate(message.id, sendTime)

            // create alarm that will trigger sending the message
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
                .setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, sendTime, getIntentForDelayedSms(message.id)
                )

            note { "message ${message.id} held back, alarm set in $delayMs ms" }

            return listOf(message)
        }

        // send now (message will be exploded, as required, and all sent)
        return sendMessage(message)
    }

    override fun sendMessage(message: Message): Collection<Message> {
        val retVal = mutableListOf<Message>()

        val handedOver = tryOrNull(true) {
            // explode message if needed
            val explodedMessages = MessageTransaction.explodeMessage(
                context, message.getUri(), message.sendAsGroup
            ).filter { explodedMessageUri -> (explodedMessageUri != Uri.EMPTY) }
            note { "message ${message.id}: ${explodedMessages.size} message(s) to send" }

            // if multiple messages to send, create each and recurse to send
            if (explodedMessages.size > 1) {
                // On its way until each copy has gone out or failed, see updateFromCopies
                markSending(message.id)

                val copies = explodedMessages.mapNotNull { explodedMessageUri ->
                    val copy = syncProviderMessage(explodedMessageUri, message.sendAsGroup)
                    if (copy == null) Timber.e("sync failed for uri $explodedMessageUri")
                    copy?.apply {
                        note { "created message id $id from $explodedMessageUri, copy of ${message.id}" }
                        parentId = message.id
                        dao.setParentId(id, message.id)
                    }
                }
                copies.forEach { copy -> retVal.addAll(sendMessage(copy)) }

                if (copies.isEmpty()) markFailed(message.id, 0)
            } else {
                markSending(message.id)

                // individual message to send, send it
                val sentIntent = Intent(context, MessageSentReceiver::class.java)
                    .putExtra(MessageSentReceiver.EXTRA_OPENMESSAGES_MESSAGE_ID, message.id)

                val deliveryIntent =
                    if (prefs.delivery.get())
                        Intent(context, MessageDeliveredReceiver::class.java)
                            .putExtra(MessageDeliveredReceiver.EXTRA_OPENMESSAGES_MESSAGE_ID, message.id)
                    else null

                note {
                    "handing message ${message.id} to smsmms, subscription ${message.subId}, " +
                            "delivery report asked ${deliveryIntent != null}"
                }

                // use values from os provider to resend the message, except subId
                if (!MessageTransaction.sendMessage(context, message.getUri(), sentIntent, deliveryIntent)) {
                    Timber.e("message id ${message.id} not sent by smsmms")
                    markFailed(message.id, 0)
                }
            }
        }
        if (handedOver == null) markFailed(message.id, 0)

        retVal.add(message)
        return retVal
    }

    override fun sendMessage(messageId: Long): Collection<Message> {
        val message = getMessage(messageId) ?: run {
            note { "message $messageId not sent: it is not in the database" }
            return listOf()
        }

        // A message sent to each recipient separately went out as copies, and sending it again
        // means sending again the copies that failed, not a new copy to everyone
        val failedCopies = dao.getCopies(messageId).filter(Message::isFailedMessage)
        if (failedCopies.isNotEmpty()) {
            note { "message $messageId: sending again its ${failedCopies.size} failed copies" }
            markSending(messageId)
            return failedCopies.flatMap { copy -> sendMessage(copy.id) }
        }

        // Retrying used to hand the stored record back to the provider untouched, so a message it
        // had already refused could only be refused again, however many times it was tried. That is
        // what an MMS too large for the carrier does: nothing about it changes between attempts, and
        // shrinking only ever happens while a message is being built. Build it again from its own
        // attachments and let it through the same shrinking a first send gets, so a retry is one.
        if (message.isMms() && message.isFailedMessage()) {
            val attachments = message.parts
                .filterNot { part -> part.isSmil() || part.isText() }
                .map { part -> Attachment(context, part.getUri()) }

            val addresses = conversationRepo.getConversation(message.threadId)
                ?.recipients?.map { recipient -> recipient.address }
                .orEmpty()

            if (attachments.isNotEmpty() && addresses.isNotEmpty()) {
                note { "rebuilding failed message $messageId from ${attachments.size} attachment(s) before retrying" }

                // Its text was signed when it was first written
                val rebuilt = sendNewMessages(message.subId, message.threadId, addresses,
                    message.getText(withSubject = false), signature = "", attachments,
                    message.sendAsGroup, delayMs = 0)

                // Only once the replacement exists, so a rebuild that comes to nothing leaves the
                // message where it was rather than losing it.
                if (rebuilt.isNotEmpty()) {
                    message.parentId?.let { parentId ->
                        rebuilt.forEach { copy -> dao.setParentId(copy.id, parentId) }
                    }
                    deleteMessages(listOf(messageId))
                    return rebuilt
                }

                note { "rebuilding message $messageId produced nothing, sending it as it stands" }
            } else {
                note {
                    "failed mms $messageId sent as it stands: ${attachments.size} attachment(s), " +
                            "${addresses.size} recipient(s) found"
                }
            }
        }

        return sendMessage(message)
    }

    override fun getCopies(messageId: Long) = dao.getCopies(messageId)

    override fun endDelay(messageId: Long): Boolean {
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
            .cancel(getIntentForDelayedSms(messageId))

        return endedDelays.add(messageId).also { first ->
            note { "delay of message $messageId over, already so=${!first}" }
        }
    }

    private fun getIntentForDelayedSms(messageId: Long) =
        PendingIntent.getBroadcast(
            context,
            messageId.toInt(),
            Intent(context, SendDelayedMessageReceiver::class.java)
                .putExtra(MESSAGE_ID_EXTRA, messageId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    override fun insertReceivedSms(subId: Int, address: String, body: String, sentTime: Long): Long {
        val threadId = TelephonyCompat.getOrCreateThreadId(context, address)

        // Read already when it lands in the conversation on screen
        val read = activeConversationManager.getActiveConversation() == threadId

        // insert the message to the native content provider
        val values = contentValuesOf(
            Sms.ADDRESS to address,
            Sms.BODY to body,
            Sms.DATE_SENT to sentTime,
            Sms.THREAD_ID to threadId,
            Sms.READ to if (read) 1 else 0,
            Sms.SEEN to if (read) 1 else 0
        )

        if (prefs.canUseSubId.get())
            values.put(Sms.SUBSCRIPTION_ID, subId)

        val contentId: Long = context.contentResolver.insert(Sms.Inbox.CONTENT_URI, values)
            ?.let { insertedUri -> ContentUris.parseId(insertedUri) }
            ?: 0
        note {
            "received sms written as content://sms/$contentId (0: refused), thread $threadId, " +
                    "subscription $subId, already read $read"
        }
        return contentId
    }

    override fun getNotTakenIn(): List<Uri> {
        val since = System.currentTimeMillis() - NOT_TAKEN_IN_DAYS * DateUtils.DAY_IN_MILLIS

        fun unknown(type: String, inbox: Uri, store: Uri, selection: String) =
            context.contentResolver.query(inbox, arrayOf(BaseColumns._ID), selection, null, null)
                ?.use { cursor -> cursor.map { it.getLong(0) } }
                .orEmpty()
                .filter { contentId -> dao.findId(type, contentId, -1) == null }
                .map { contentId -> ContentUris.withAppendedId(store, contentId) }

        return unknown(
            TYPE_SMS, Sms.Inbox.CONTENT_URI, Sms.CONTENT_URI, "${Sms.READ} = 0 AND ${Sms.DATE} > $since"
        ) + unknown(
            TYPE_MMS, Mms.Inbox.CONTENT_URI, Mms.CONTENT_URI,
            "${Mms.READ} = 0 AND ${Mms.DATE} > ${since / 1000} AND " +
                    "${Mms.MESSAGE_TYPE} = ${PduHeaders.MESSAGE_TYPE_RETRIEVE_CONF}"
        )
    }

    override fun getInterruptedSends(): List<Long> {
        val now = System.currentTimeMillis()
        return dao.getSendingBetween(
            now - INTERRUPTED_SEND_DAYS * DateUtils.DAY_IN_MILLIS, now - SEND_REPORT_MINUTES * DateUtils.MINUTE_IN_MILLIS
        )
    }

    override fun markAsSendingNow(messageId: Long) = dao.setDate(messageId, System.currentTimeMillis())

    /**
     * Marks the message as sending, in case we need to retry sending it
     */
    override fun markSending(messageId: Long) {
        val message = getMessage(messageId) ?: run {
            note { "message $messageId not marked as sending: it is not in the database" }
            return
        }
        note { "message $messageId marked as sending" }

        // Update the message in the database
        dao.setSending(message.id, when (message.isSms()) {
            true -> Sms.MESSAGE_TYPE_OUTBOX
            false -> Mms.MESSAGE_BOX_OUTBOX
        })

        // Update the message in the native ContentProvider
        context.contentResolver.update(
            message.getUri(),
            when (message.isSms()) {
                true -> contentValuesOf(
                    Sms.TYPE to Sms.MESSAGE_TYPE_OUTBOX,
                    Sms.STATUS to Sms.STATUS_NONE
                )
                false -> contentValuesOf(Mms.MESSAGE_BOX to Mms.MESSAGE_BOX_OUTBOX)
            },
            null,
            null
        )
    }

    override fun markSent(messageId: Long) {
        note { "mark message id $messageId as sent" }

        val message = getMessage(messageId) ?: run {
            note { "message $messageId not marked as sent: it is not in the database" }
            return
        }

        // A long SMS reports each of its parts: one that failed leaves the message failed, whatever
        // the parts after it say. Every new attempt marks it sending again first.
        if (message.isSms() && message.boxId == Sms.MESSAGE_TYPE_FAILED) {
            note { "message $messageId stays failed: an earlier part of it failed" }
            return
        }

        if (message.isSms()) {
            // update the message in the database
            dao.setBoxId(message.id, Sms.MESSAGE_TYPE_SENT)

            // Update the message in the native ContentProvider
            context.contentResolver.update(
                message.getUri(),
                contentValuesOf(Sms.TYPE to Sms.MESSAGE_TYPE_SENT),
                null,
                null
            )
        } else {
            // update the message in the database
            dao.setBoxId(message.id, Mms.MESSAGE_BOX_SENT)

            // Update the message in the native ContentProvider
            context.contentResolver.update(
                message.getUri(),
                contentValuesOf(Mms.MESSAGE_BOX to Mms.MESSAGE_BOX_SENT),
                null,
                null
            )
        }

        // One that had failed, or the copy of one in the conversation of each of its recipients
        if (!message.isEmojiReaction) reactions.applyReaction(message)

        message.parentId?.let(::updateFromCopies)
    }

    /**
     * A message sent to each recipient separately has gone out once each of its copies has, and
     * failed as soon as one of them did
     */
    private fun updateFromCopies(parentId: Long) {
        val copies = dao.getCopies(parentId)
        val failed = copies.firstOrNull(Message::isFailedMessage)
        when {
            failed != null -> markFailed(parentId, failed.errorCode)
            copies.none(Message::isSending) -> markSent(parentId)
            else -> note { "message $parentId waits for the rest of its ${copies.size} copies" }
        }
    }

    override fun markFailed(messageId: Long, resultCode: Int): Boolean {
        note { "mark message id $messageId as failed, code $resultCode" }

        val message = getMessage(messageId) ?: run {
            note { "message $messageId not marked as failed: it is not in the database" }
            return false
        }

        if (message.isSms()) {
            if (message.boxId == Sms.MESSAGE_TYPE_FAILED) {
                note { "sms $messageId was already marked as failed" }
                return false
            }

            // Update the message in the database
            dao.setFailed(message.id, Sms.MESSAGE_TYPE_FAILED, resultCode)

            // Update the message in the native ContentProvider
            context.contentResolver.update(
                message.getUri(),
                contentValuesOf(
                    Sms.TYPE to Sms.MESSAGE_TYPE_FAILED,
                    Sms.ERROR_CODE to resultCode,
                ),
                null,
                null
            )
        } else {  // mms
            if (message.boxId == Mms.MESSAGE_BOX_FAILED) {
                note { "mms $messageId was already marked as failed" }
                return false
            }

            // Update the message in the database
            dao.setFailed(message.id, Mms.MESSAGE_BOX_FAILED, resultCode)

            // Update the message in the native ContentProvider
            context.contentResolver.update(
                message.getUri(),
                contentValuesOf(
                    Mms.MESSAGE_BOX to Mms.MESSAGE_BOX_FAILED
                ),
                null,
                null
            )

            // TODO this query isn't able to find any results
            // Need to figure out why the message isn't appearing in the PendingMessages Uri,
            // so that we can properly assign the error type
            context.contentResolver.update(
                Telephony.MmsSms.PendingMessages.CONTENT_URI,
                contentValuesOf(
                    Telephony.MmsSms.PendingMessages.ERROR_TYPE to Telephony.MmsSms.ERR_TYPE_GENERIC_PERMANENT
                ),
                "${Telephony.MmsSms.PendingMessages.MSG_ID} = ?",
                arrayOf(message.id.toString())
            )
        }

        // Back among the messages, where it can be seen to have failed and be sent again
        if (message.isEmojiReaction) reactions.reparseEmojiReactions(message.threadId)

        message.parentId?.let(::updateFromCopies)

        return true
    }

    override fun markDelivered(messageId: Long) {
        note { "mark message id $messageId as delivered" }

        val message = getMessage(messageId) ?: run {
            note { "message $messageId not marked as delivered: it is not in the database" }
            return
        }

        // Each part of a long SMS has its own report: one that never arrived leaves it undelivered
        if (message.isDeliveryFailed()) {
            note { "message $messageId stays undelivered: an earlier part of it was not delivered" }
            return
        }

        // Read the clock once: the two stores must record the same instant, not two
        // readings a few milliseconds apart (see insertReceivedSms).
        val deliveredTime = System.currentTimeMillis()

        // Update the message in the database
        dao.setDelivered(message.id, Sms.STATUS_COMPLETE, deliveredTime)

        // Update the message in the native ContentProvider
        context.contentResolver.update(
            message.getUri(),
            contentValuesOf(
                Sms.STATUS to Sms.STATUS_COMPLETE,
                Sms.DATE_SENT to deliveredTime,
                Sms.READ to true,
            ),
            null,
            null
        )
    }

    override fun markDeliveryFailed(messageId: Long, resultCode: Int) {
        note { "mark message id $messageId as delivery failed, result code $resultCode" }

        val message = getMessage(messageId) ?: run {
            note { "message $messageId not marked as undelivered: it is not in the database" }
            return
        }

        // Same single clock reading as markDelivered above.
        val failedTime = System.currentTimeMillis()

        // Update the message in the database
        dao.setDeliveryFailed(message.id, Sms.STATUS_FAILED, failedTime, resultCode)

        // Update the message in the native ContentProvider
        context.contentResolver.update(
            message.getUri(),
            contentValuesOf(
                Sms.STATUS to Sms.STATUS_FAILED,
                Sms.DATE_SENT to failedTime,
                Sms.READ to true,
                Sms.ERROR_CODE to resultCode,
            ),
            null,
            null
        )
    }

    override fun deleteMessages(messageIds: Collection<Long>) {
        val messages = dao.get(messageIds)
        note { "deleting ${messages.size} message(s) of ${messageIds.size} asked" }

        messages.forEach { message ->
            val uri = message.message.getUri()
            if (uri != Uri.EMPTY)
                context.contentResolver.delete(uri, null, null)
        }

        dao.delete(messages.map { message -> message.message.id })
    }

    override fun getOldMessageCounts(maxAgeDays: Int) =
        dao.getOldMessageCounts(now() - TimeUnit.DAYS.toMillis(maxAgeDays.toLong()))
            .associate { count -> count.threadId to count.count }

    override fun deleteOldMessages(maxAgeDays: Int) {
        val messages = dao.getOlderThan(now() - TimeUnit.DAYS.toMillis(maxAgeDays.toLong()))

        val uris = messages.map { it.getUri() }
        note { "deleting ${messages.size} message(s) older than $maxAgeDays days" }

        dao.delete(messages.map { message -> message.id })

        uris.forEach {
            uri -> context.contentResolver.delete(uri, null, null)
        }
    }

    override fun deduplicateMessages(): Flowable<MessageRepository.DeduplicationResult> =
        Flowable.fromCallable {
            val duplicates = findDuplicateMessages()
            note { "deduplication found ${duplicates.size} duplicate(s)" }
            if (duplicates.isEmpty()) {
                MessageRepository.DeduplicationResult.NoDuplicates
            } else {
                deduplicationProgress.onNext(MessageRepository.DeduplicationProgress.Running(0, 0, true))
                deleteMessages(duplicates.map { duplicate -> duplicate.id })
                // A deleted duplicate may have been the last message its conversation points at
                conversationRepo.updateConversations(duplicates.map { duplicate -> duplicate.threadId }.distinct())
                MessageRepository.DeduplicationResult.Success
            }
        }
        .onErrorReturn {
            noteFailure(it) { "removing duplicate messages" }
            MessageRepository.DeduplicationResult.Failure(it)
        }
        .doFinally {
            deduplicationProgress.onNext(MessageRepository.DeduplicationProgress.Idle)
        }

    private fun findDuplicateMessages(): List<MessageDao.MessageSignature> {
        // The messages kept for each signature, as a signature can be shared by different MMS
        val seenSignatures = HashMap<String, MutableList<MessageDao.MessageSignature>>()
        val duplicates = ArrayList<MessageDao.MessageSignature>()

        val allMessages = dao.getSignatures()

        val max = allMessages.size
        var progress = 0

        allMessages.forEach { message ->
            ++progress
            tryOrNull {
                if (progress % 100 == 0 || progress == max) {
                    deduplicationProgress.onNext(
                        MessageRepository.DeduplicationProgress.Running(max, progress, false)
                    )
                }
                val alike = seenSignatures.getOrPut(messageHash(message)) { mutableListOf() }
                if (alike.any { kept -> sameContent(kept, message) }) {
                    duplicates.add(message)
                } else {
                    alike.add(message)
                }
            }
        }
        return duplicates
    }

    /**
     * Whether two messages of the same signature hold the same thing. An SMS's signature has its
     * text. An MMS's has no part of what it carries, so two pictures sent by one person in the same
     * second share it, and only their parts tell them apart.
     */
    private fun sameContent(a: MessageDao.MessageSignature, b: MessageDao.MessageSignature): Boolean {
        if (a.type != Message.TYPE_MMS) return true
        // One still to be downloaded holds nothing yet, which says nothing of what it is
        val content = mmsContent(a.id).orEmpty().ifEmpty { return false }
        return content == mmsContent(b.id)
    }

    /** What an MMS carries, its parts' text and a digest of their data, or null if unreadable */
    private fun mmsContent(messageId: Long): List<String>? = tryOrNull {
        getMessage(messageId)?.parts?.sortedBy { part -> part.seq }?.map { part ->
            part.text ?: context.contentResolver.openInputStream(part.getUri())?.use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
                part.type + ":" + digest.digest().joinToString("") { byte -> "%02x".format(byte) }
            } ?: return@tryOrNull null
        }
    }

    private fun messageHash(message: MessageDao.MessageSignature): String {
        val signatureString= buildString {
            append(message.address).append('|')
            // A message sent to several people separately is the same in the conversation of each
            append(message.threadId).append('|')
            // A message sent from here has no date sent until it is sent: the date it was made tells
            // two apart that are otherwise alike, like two MMS in the outbox
            append(if (message.dateSent > 0) message.dateSent else message.date).append('|')
            append(message.boxId).append('|')
            append(message.body).append('|')
            append(message.attachmentTypeString)
        }
        return sha256(signatureString)
    }
}
