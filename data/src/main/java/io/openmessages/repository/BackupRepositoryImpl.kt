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

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import androidx.annotation.RequiresApi
import androidx.core.content.contentValuesOf
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.google.android.mms.pdu_alt.PduHeaders
import com.google.android.mms.pdu_alt.PduPersister
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import io.openmessages.common.util.extensions.now
import io.openmessages.compat.SendingSim
import io.openmessages.compat.SubscriptionManagerCompat
import io.openmessages.compat.TelephonyCompat
import io.openmessages.database.AppDatabase
import io.openmessages.database.ConversationWithRelations
import io.openmessages.extensions.resourceExists
import io.openmessages.interactor.AddScheduledMessage
import io.openmessages.model.BackupCategory
import io.openmessages.model.BackupFolder
import io.openmessages.model.BackupItem
import io.openmessages.model.Message
import io.openmessages.model.MessageContentFilterData
import io.openmessages.model.MmsPart
import io.openmessages.util.PhoneNumberUtils
import io.openmessages.util.Preferences
import io.openmessages.util.kb
import io.openmessages.util.mime
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.BehaviorSubject
import io.reactivex.rxjava3.subjects.Subject
import okio.buffer
import okio.source
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.Locale
import java.util.Timer
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.schedule

@Singleton
class BackupRepositoryImpl @Inject constructor(
    private val context: Context,
    private val db: AppDatabase,
    private val moshi: Moshi,
    private val prefs: Preferences,
    private val sharedPrefs: SharedPreferences,
    private val syncRepo: SyncRepository,
    private val blockingRepo: BlockingRepository,
    private val messageContentFilterRepo: MessageContentFilterRepository,
    private val conversationRepo: ConversationRepository,
    private val scheduledMessageRepo: ScheduledMessageRepository,
    private val addScheduledMessage: AddScheduledMessage,
    private val phoneNumberUtils: PhoneNumberUtils,
    private val sendingSim: SendingSim,
    private val subscriptionManager: SubscriptionManagerCompat
) : BackupRepository {

    companion object {
        /**
         * Bumped when the on-disk backup format changes. Version 3 added MMS; version 4 moved MMS
         * attachments out of messages.json into streamed binary files under an attachments/ sub-folder,
         * so a large MMS history no longer has to fit in memory.
         */
        private const val BACKUP_FORMAT_VERSION = 4

        /** MMS protocol version stamped on restored messages (matches the app's own send path). */
        private const val MMS_VERSION = 18

        /** Backups are written automatically under this folder inside the shared Documents directory. */
        private const val BACKUP_DIR = "OpenMessages"

        /** What a file name can't hold, and what stands for any name when looking for a backup's files */
        private val UNSAFE_NAME_CHARACTERS = Regex("""[/\\:*?"<>|%]""")

        /** Sub-folder of a backup set that holds the MMS attachment binaries, one file per part. */
        private const val ATTACHMENTS_DIR = "attachments"

        /** How many messages a backup reads from the database at a time. */
        private const val MESSAGE_PAGE_SIZE = 500

        // SMS written back at once: enough to be quick, few enough to fit in one call to the system
        private const val SMS_BATCH_SIZE = 100

        /** Cache sub-folder a picked .zip backup is extracted into before it's restored. */
        private const val RESTORE_TEMP_DIR = "restore-backup"

        /** How long a failed backup stays on screen before the panel returns to idle. */
        private const val FAILED_LINGER_MS = 4000L

        /**
         * Preference keys that are device-specific or internal and must never be carried across a
         * restore (e.g. the SAF tree Uri of the backup folder, which is meaningless on another
         * device/install).
         */
        // Device-local prefs that must not travel through a backup: the backup folder and the automatic
        // backups it holds are per-device, and "have we asked for notification permission" tracks a
        // prompt shown on this device only (restoring it as true makes a fresh install skip the system
        // dialog and jump to settings).
        //
        // The launcher icon colour deliberately stays in the backup: it is the user's choice, and the
        // backup screen applies it once the restore is done. LauncherIconManager reads the enabled
        // alias from the package manager rather than from that preference, so the two can no longer
        // disagree in the meantime.
        private val SETTINGS_DENYLIST = setOf(
                "backupDirectory", "automaticBackups", "hasAskedForNotificationPermission")

        /**
         * What the keys of a conversation's own settings start with, before its thread id. Ids are
         * given anew on another phone, where these would fall on somebody else's conversation, so
         * they travel with the conversation (see [ConversationBackup]) rather than with the settings.
         */
        private val CONVERSATION_SETTINGS =
            listOf("notifications_", "notification_previews_", "wake_", "vibration", "ringtone_")

        /** Same for a contact's colour, kept under its recipient id */
        private const val RECIPIENT_COLOR = "theme_"

        private val SETTINGS_BY_ID = Regex("(${(CONVERSATION_SETTINGS + RECIPIENT_COLOR).joinToString("|")})\\d+")
    }

    data class Backup(
        val messageCount: Int = 0,
        val messages: List<BackupMessage> = listOf(),
        val mmsCount: Int = 0,
        val mms: List<BackupMmsMessage> = listOf()
    )

    data class BackupMessage(
        val type: Int,
        val address: String,
        val date: Long,
        val dateSent: Long,
        val read: Boolean,
        val status: Int,
        val body: String,
        val protocol: Int,
        val serviceCenter: String?,
        val locked: Boolean,
        val subId: Int,
        /** Who it was sent to, for one sent separately to several people, which holds no address */
        val recipients: List<String>? = null
    )

    /**
     * One MMS message with its address rows and parts. Dates stay in milliseconds (as the app stores
     * them); the telephony provider wants seconds, so restore divides by 1000. Binary parts are streamed
     * to their own file under the attachments/ sub-folder and referenced by [BackupMmsPart.dataFile];
     * text and SMIL parts keep their text inline instead. [recipients] is the conversation's recipient
     * list, used to re-resolve the thread on restore.
     */
    data class BackupMmsMessage(
        val boxId: Int = 0,
        val date: Long = 0,
        val dateSent: Long = 0,
        val read: Boolean = false,
        val seen: Boolean = true,
        val locked: Boolean = false,
        val subId: Int = -1,
        val subject: String = "",
        val messageType: Int = 0,
        val mmsStatus: Int = 0,
        val textContentType: String = "",
        val recipients: List<String> = emptyList(),
        val addresses: List<BackupMmsAddress> = emptyList(),
        val parts: List<BackupMmsPart> = emptyList()
    )

    data class BackupMmsAddress(
        val address: String = "",
        val type: Int = 0,
        val charset: Int = 106
    )

    data class BackupMmsPart(
        val type: String = "",
        val seq: Int = -1,
        val name: String? = null,
        val text: String? = null,
        // Name of this part's binary in the attachments/ sub-folder; null for text and SMIL parts
        val dataFile: String? = null
    )

    /**
     * Every configurable value the user has changed lives in [SharedPreferences] (including the saved
     * message templates, stored as a JSON string), so a snapshot of it captures all app settings.
     * Values are grouped by type because SharedPreferences is strongly typed and Moshi needs a
     * concrete type per field.
     */
    data class SettingsBackup(
        val booleans: Map<String, Boolean> = emptyMap(),
        val ints: Map<String, Int> = emptyMap(),
        val longs: Map<String, Long> = emptyMap(),
        val floats: Map<String, Float> = emptyMap(),
        val strings: Map<String, String> = emptyMap(),
        val stringSets: Map<String, List<String>> = emptyMap()
    ) {
        fun total(): Int =
            booleans.size + ints.size + longs.size + floats.size + strings.size + stringSets.size
    }

    /**
     * Describes one backup set. [files] maps each backed-up category name to the actual timestamped
     * file that holds it, so restore can locate the right sibling files in the folder.
     */
    data class BackupManifest(
        val version: Int = 0,
        /** The phone it was made on, whose SIMs its ids name; null in one made before it was told */
        val phone: String? = null,
        val createdAt: Long = 0,
        val app: String = "",
        val files: Map<String, String> = emptyMap(),
        val counts: Map<String, Int> = emptyMap()
    )

    /** Blocklist and content filters. Restored through the dedicated repositories. */
    data class BlockingBackup(
        val blockedNumbers: List<String> = emptyList(),
        val contentFilters: List<ContentFilterBackup> = emptyList()
    )

    data class ContentFilterBackup(
        val value: String = "",
        val caseSensitive: Boolean = false,
        val isRegex: Boolean = false,
        val includeContacts: Boolean = false
    )

    /**
     * Per-conversation overlay (archived / pinned / blocked / hidden / custom name) that isn't stored
     * in the SMS provider. Keyed by recipient [addresses] rather than thread id, since thread ids are
     * re-assigned on restore; the addresses are matched fuzzily against the synced conversations.
     */
    data class ConversationsBackup(
        val conversations: List<ConversationBackup> = emptyList()
    )

    data class ConversationBackup(
        val addresses: List<String> = emptyList(),
        val archived: Boolean = false,
        val pinned: Boolean = false,
        val blocked: Boolean = false,
        val name: String = "",
        val blockingClient: Int? = null,
        val blockReason: String? = null,
        /** Its own settings, by [CONVERSATION_SETTINGS] */
        val settings: SettingsBackup? = null,
        /** The colours chosen for its recipients, by address */
        val colors: Map<String, Int>? = null,
        val hidden: Boolean = false,
        val subId: Int? = null,
        /** False for several people written to separately, null otherwise */
        val sendAsGroup: Boolean? = null
    )

    /** Pending scheduled messages. Only future-dated ones are restored, then re-armed with an alarm. */
    data class ScheduledBackup(
        val messages: List<ScheduledMessageBackup> = emptyList()
    )

    data class ScheduledMessageBackup(
        val date: Long = 0,
        val subId: Int = -1,
        val recipients: List<String> = emptyList(),
        val sendAsGroup: Boolean = true,
        val body: String = "",
        val attachments: List<String> = emptyList(),
        /** The same attachments as saved in the attachments/ sub-folder */
        val attachmentFiles: List<ScheduledAttachmentBackup>? = null
    )

    data class ScheduledAttachmentBackup(val name: String = "", val dataFile: String = "")

    // Subjects to emit our progress events to
    private val backupProgress: Subject<BackupRepository.Progress> =
            BehaviorSubject.createDefault(BackupRepository.Progress.Idle())
    private val restoreProgress: Subject<BackupRepository.Progress> =
            BehaviorSubject.createDefault(BackupRepository.Progress.Idle())

    @Volatile private var stopFlag: Boolean = false

    override fun getDefaultBackupPath(): String {
        return "${Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)}/$BACKUP_DIR"
    }

    override fun getBackupDocumentTree(): DocumentFile? {
        return prefs.backupDirectory.get()
                .takeIf { uri -> uri != Uri.EMPTY }
                ?.let { uri -> DocumentFile.fromTreeUri(context, uri) }
                ?.takeIf { dir ->
                    (dir.exists() && dir.canRead() && dir.canWrite()).also { usable ->
                        if (!usable) note { "the picked backup folder can't be reached or written, so it is not used" }
                    }
                }
    }

    override fun getBackupPathUriForPicker(): Uri {
        // A folder the user granted is a tree, which the picker only opens on as the document it is
        return prefs.backupDirectory.get().takeIf { uri -> uri != Uri.EMPTY }
                ?.let { tree -> DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)) }
                ?: DocumentsContract.buildDocumentUri("com.android.externalstorage.documents",
                        "primary:${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_DIR")
    }

    override fun getBackupLocationLabel(): String {
        return getBackupDocumentTree()?.name ?: "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_DIR"
    }

    override fun persistBackupDirectory(directory: Uri) {
        context.contentResolver.takePersistableUriPermission(directory,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        prefs.backupDirectory.set(directory)

        note { "backup folder picked by the user, access to it kept" }
    }

    override fun performBackup(categories: Set<BackupCategory>): Boolean = writeBackup(categories) != null

    override fun performAutomaticBackup(): Boolean {
        note { "automatic backup starting" }
        val name = writeBackup(BackupCategory.values().toSet()) ?: run {
            note { "automatic backup not made" }
            return false
        }
        prefs.automaticBackups.set(prefs.automaticBackups.get() + name)

        val keep = prefs.backupKeep.get()
        if (keep != Preferences.BACKUP_KEEP_ALL) {
            val automatic = prefs.automaticBackups.get() - name
            getManagedBackups()
                    .filter { backup -> backup.name in automatic }
                    .drop(keep - 1)
                    .also { old -> note { "keeping $keep automatic backups: ${old.size} older to delete" } }
                    .forEach(::deleteBackup)
        } else {
            note { "every automatic backup is kept, none deleted" }
        }
        return true
    }

    /** Writes a backup of [categories] and returns its name, or null when it could not be made */
    private fun writeBackup(categories: Set<BackupCategory>): String? {
        // If a backup or restore is already running, or nothing was selected, don't do anything
        if (isBackupOrRestoreRunning() || categories.isEmpty()) {
            note {
                if (categories.isEmpty()) "backup not started: nothing was selected"
                else "backup not started: a backup or a restore is already running"
            }
            return null
        }

        note { "backup started: $categories, as a zip=${prefs.backupZip.get()}" }
        val startedAt = SystemClock.elapsedRealtime()
        val createdAt = now()
        val folderName = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault()).format(createdAt)

        try {
            // Create the destination folder up front so each MMS attachment can be streamed straight
            // into it as its message is processed, instead of being held in memory. Custom folder if
            // the user picked one, otherwise the default Documents/OpenMessages (no folder to pick).
            val destination = createBackupDestination(folderName)

            // One plainly-named JSON file per category; each is small enough to build in memory.
            val payloads = linkedMapOf<BackupCategory, Pair<String, ByteArray>>()
            val counts = linkedMapOf<String, Int>()

            if (BackupCategory.MESSAGES in categories) {
                val backup = run {
                    val messageDao = db.messageDao()
                    val smsCount = messageDao.countOfType(Message.TYPE_SMS)
                    val mmsCount = messageDao.countOfType(Message.TYPE_MMS)

                    // The addresses of each conversation, read once however many of its messages need them
                    val recipientsByThread = HashMap<Long, List<String>>()
                    val recipientsOf = { threadId: Long ->
                        recipientsByThread.getOrPut(threadId) {
                            db.conversationDao().get(threadId)?.toModel()
                                    ?.recipients
                                    ?.mapNotNull { recipient -> recipient.address.takeIf { it.isNotBlank() } }
                                    ?: emptyList()
                        }
                    }

                    val total = smsCount + mmsCount
                    val sms = mapMessagesOfType(Message.TYPE_SMS) { index, message ->
                        backupProgress.onNext(BackupRepository.Progress.Running(total, index))
                        messageToBackupMessage(message,
                                if (message.address.isBlank()) recipientsOf(message.threadId) else null)
                    }
                    val mms = mapMessagesOfType(Message.TYPE_MMS) { index, message ->
                        backupProgress.onNext(BackupRepository.Progress.Running(total, smsCount + index))
                        messageToBackupMms(message, recipientsOf(message.threadId), destination)
                    }
                    note {
                        val parts = mms.flatMap { message -> message.parts }
                        "backup messages: ${sms.size} of $smsCount SMS, ${mms.size} of $mmsCount MMS, " +
                                "${parts.count { it.dataFile != null }} attachments saved"
                    }
                    Backup(sms.size, sms, mms.size, mms)
                }

                val bytes = moshi.adapter(Backup::class.java).indent("\t").toJson(backup).toByteArray()
                note { "backup messages file: ${kb(bytes.size)}" }
                payloads[BackupCategory.MESSAGES] = "messages.json" to bytes
                counts[BackupCategory.MESSAGES.name] = backup.messageCount + backup.mmsCount
            }

            if (BackupCategory.SETTINGS in categories) {
                val settings = buildSettingsBackup()
                val bytes = moshi.adapter(SettingsBackup::class.java).indent("\t").toJson(settings).toByteArray()
                payloads[BackupCategory.SETTINGS] = "settings.json" to bytes
                counts[BackupCategory.SETTINGS.name] = settings.total()
                note { "backup settings: ${settings.total()}" }
            }

            if (BackupCategory.BLOCKING in categories) {
                val blocking = BlockingBackup(
                        blockedNumbers = db.blockedNumberDao().getAll().map { it.address },
                        contentFilters = db.messageContentFilterDao().getAll().map { filter ->
                            ContentFilterBackup(filter.value, filter.caseSensitive, filter.isRegex, filter.includeContacts)
                        })
                val bytes = moshi.adapter(BlockingBackup::class.java).indent("\t").toJson(blocking).toByteArray()
                payloads[BackupCategory.BLOCKING] = "blocking.json" to bytes
                counts[BackupCategory.BLOCKING.name] =
                        blocking.blockedNumbers.size + blocking.contentFilters.size
                note {
                    "backup blocking: ${blocking.blockedNumbers.size} blocked numbers, " +
                            "${blocking.contentFilters.size} content filters"
                }
            }

            if (BackupCategory.CONVERSATIONS in categories) {
                val storedSettings = sharedPrefs.all
                val conversations = db.conversationDao().getAll()
                        .map(ConversationWithRelations::toModel)
                        .mapNotNull { conversation ->
                            val addresses = conversation.recipients
                                    .mapNotNull { recipient -> recipient.address.takeIf { addr -> addr.isNotBlank() } }
                            val settings = CONVERSATION_SETTINGS
                                    .associateWith { key -> storedSettings["$key${conversation.id}"] }
                                    .filterValues { value -> value != null }
                            val colors = conversation.recipients
                                    .associate { recipient ->
                                        recipient.address to storedSettings["$RECIPIENT_COLOR${recipient.id}"] as? Int
                                    }
                                    .mapNotNull { (address, color) -> color?.let { address to it } }
                                    .toMap()
                            val sendAsGroup = false.takeIf { conversation.recipients.size > 1 && !conversation.sendAsGroup }
                            val isAsNew = !conversation.archived && !conversation.pinned && !conversation.blocked &&
                                    !conversation.hidden && conversation.name.isBlank() &&
                                    conversation.subId == null && sendAsGroup == null && settings.isEmpty() &&
                                    colors.isEmpty()
                            if (addresses.isEmpty() || isAsNew) null
                            else ConversationBackup(addresses, conversation.archived, conversation.pinned,
                                    conversation.blocked, conversation.name, conversation.blockingClient,
                                    conversation.blockReason,
                                    settings.takeIf { it.isNotEmpty() }?.let(::toSettingsBackup),
                                    colors.takeIf { it.isNotEmpty() },
                                    conversation.hidden, conversation.subId, sendAsGroup)
                        }
                val bytes = moshi.adapter(ConversationsBackup::class.java).indent("\t")
                        .toJson(ConversationsBackup(conversations)).toByteArray()
                payloads[BackupCategory.CONVERSATIONS] = "conversations.json" to bytes
                counts[BackupCategory.CONVERSATIONS.name] = conversations.size
                note { "backup conversations: ${conversations.size} with something of their own to keep" }
            }

            if (BackupCategory.SCHEDULED in categories) {
                val scheduled = db.scheduledMessageDao().getAll().map { message ->
                    val files = message.attachments.mapIndexedNotNull { index, attachment ->
                        val uri = attachment.toUri()
                        val dataFile = "scheduled_${message.id}_$index"
                        if (!writeAttachment(uri, destination, dataFile)) null
                        else ScheduledAttachmentBackup(uri.lastPathSegment ?: dataFile, dataFile)
                    }
                    ScheduledMessageBackup(message.date, message.subId, message.recipients,
                            message.sendAsGroup, message.body, message.attachments, files)
                }
                val bytes = moshi.adapter(ScheduledBackup::class.java).indent("\t")
                        .toJson(ScheduledBackup(scheduled)).toByteArray()
                payloads[BackupCategory.SCHEDULED] = "scheduled.json" to bytes
                counts[BackupCategory.SCHEDULED.name] = scheduled.size
                note {
                    "backup scheduled messages: ${scheduled.size}, " +
                            "${scheduled.sumOf { it.attachmentFiles.orEmpty().size }} of " +
                            "${scheduled.sumOf { it.attachments.size }} attachments saved"
                }
            }

            // Update the status, and set the progress to be indeterminate since we can no longer calculate progress
            backupProgress.onNext(BackupRepository.Progress.Saving())

            // Write one JSON file per category, then the manifest that marks the set complete.
            payloads.values.forEach { (fileName, bytes) -> destination.writeFile(fileName, bytes) }

            val manifest = BackupManifest(
                    version = BACKUP_FORMAT_VERSION,
                    phone = phoneId(),
                    createdAt = createdAt,
                    app = "OpenMessages",
                    files = payloads.entries.associate { (category, payload) -> category.name to payload.first },
                    counts = counts)
            destination.writeFile("manifest.json",
                    moshi.adapter(BackupManifest::class.java).indent("\t").toJson(manifest).toByteArray())

            // Finalise the set (closes the .zip archive; a no-op for folder destinations).
            destination.finish()
        } catch (e: Exception) {
            // Anything here means the set was never completed: no manifest was written, so the
            // half-written folder is ignored by listBackups(). Report the failure instead of the
            // unconditional "Finished!" this used to end on, which claimed success for a backup that
            // does not exist.
            Timber.w(e, "Backup failed")
            backupProgress.onNext(BackupRepository.Progress.Failed())
            Timer().schedule(FAILED_LINGER_MS) { backupProgress.onNext(BackupRepository.Progress.Idle()) }
            return null
        }

        note { "backup done in ${SystemClock.elapsedRealtime() - startedAt} ms" }
        // Mark the task finished, and set it as Idle a second later
        backupProgress.onNext(BackupRepository.Progress.Finished())
        Timer().schedule(1000) { backupProgress.onNext(BackupRepository.Progress.Idle()) }
        return folderName
    }

    /** Whether the setting kept under [key] means the same thing on another phone */
    private fun travelsAsSetting(key: String) = key !in SETTINGS_DENYLIST && !SETTINGS_BY_ID.matches(key)

    /** Snapshots every stored preference that means the same thing on another phone. */
    private fun buildSettingsBackup() = toSettingsBackup(sharedPrefs.all.filterKeys(::travelsAsSetting))

    /** The settings in [all] grouped by type */
    private fun toSettingsBackup(all: Map<String, *>): SettingsBackup {
        return SettingsBackup(
                booleans = all.filterValues { it is Boolean }.mapValues { it.value as Boolean },
                ints = all.filterValues { it is Int }.mapValues { it.value as Int },
                longs = all.filterValues { it is Long }.mapValues { it.value as Long },
                floats = all.filterValues { it is Float }.mapValues { it.value as Float },
                strings = all.filterValues { it is String }.mapValues { it.value as String },
                stringSets = all.filterValues { it is Set<*> }
                        .mapValues { entry -> (entry.value as Set<*>).filterIsInstance<String>() })
    }

    /**
     * A backup set's destination folder. It writes small JSON files whole, and hands out output streams
     * for MMS attachments so their bytes can be streamed straight from the provider without ever being
     * held in memory. The attachments/ sub-folder is created lazily, only when there's an attachment.
     */
    private interface BackupDestination {
        fun writeFile(name: String, bytes: ByteArray)
        fun openAttachment(name: String): OutputStream
        /** Finalises the set once everything is written (closes the archive for the .zip destination). */
        fun finish() {}
    }

    /**
     * Picks where a backup set is written: as a single .zip archive when the user enabled it, otherwise a
     * date-and-time sub-folder in the user's custom SAF folder, or the default Documents/OpenMessages via
     * MediaStore (Android 10+) or legacy file access (Android 9-). The folder/archive is created here so
     * attachments can be streamed into it right away.
     */
    private fun createBackupDestination(folderName: String): BackupDestination {
        val tree = getBackupDocumentTree()
        note {
            val place = when {
                tree != null -> "the folder picked by the user"
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> "Documents through the media store"
                else -> "Documents through file access"
            }
            "backup written to $place"
        }
        if (prefs.backupZip.get()) {
            return ZipBackupDestination(openBackupFileStream(tree, "$folderName.zip", "application/zip"))
        }
        return when {
            tree != null -> SafBackupDestination(tree, folderName)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> MediaStoreBackupDestination(folderName)
            else -> LegacyBackupDestination(folderName)
        }
    }

    /**
     * Opens an output stream for a single top-level file (the .zip archive) in the backup location:
     * the user's SAF folder, or the default Documents/OpenMessages via MediaStore or legacy storage.
     */
    private fun openBackupFileStream(tree: DocumentFile?, name: String, mimeType: String): OutputStream {
        if (tree != null) {
            val file = tree.createFile(mimeType, name) ?: throw Exception("Failed to create $name")
            return context.contentResolver.openOutputStream(file.uri)
                    ?: throw Exception("Failed to open output stream for $name")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_DIR")
            }
            val uri = context.contentResolver.insert(
                    MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                    ?: throw Exception("Failed to create $name via MediaStore")
            return context.contentResolver.openOutputStream(uri)
                    ?: throw Exception("Failed to open output stream for $name")
        }
        val dir = legacyBackupDir()
        if (!dir.exists() && !dir.mkdirs()) throw Exception("Failed to create backup directory $dir")
        return File(dir, name).outputStream()
    }

    /** Writes the whole backup set as entries inside one .zip archive - a single file to transfer. */
    private inner class ZipBackupDestination(outputStream: OutputStream) : BackupDestination {
        private val zip = ZipOutputStream(BufferedOutputStream(outputStream))

        override fun writeFile(name: String, bytes: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(bytes)
            zip.closeEntry()
        }

        override fun openAttachment(name: String): OutputStream {
            zip.putNextEntry(ZipEntry("$ATTACHMENTS_DIR/$name"))
            // Hand back a stream that closes only the current entry, never the shared archive.
            return object : OutputStream() {
                override fun write(b: Int) = zip.write(b)
                override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len)
                override fun close() = zip.closeEntry()
            }
        }

        override fun finish() {
            zip.close()
        }
    }

    /**
     * Android 10+: write through MediaStore so nothing has to be picked and no storage permission is
     * required - the app owns the files it creates in the shared Documents collection.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private inner class MediaStoreBackupDestination(folderName: String) : BackupDestination {
        private val basePath = "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_DIR/$folderName"
        private val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        override fun writeFile(name: String, bytes: ByteArray) {
            openStream(name, "application/json", basePath).use { it.write(bytes) }
        }

        override fun openAttachment(name: String): OutputStream =
                openStream(name, "application/octet-stream", "$basePath/$ATTACHMENTS_DIR")

        private fun openStream(name: String, mimeType: String, relativePath: String): OutputStream {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            }
            val uri = context.contentResolver.insert(collection, values)
                    ?: throw Exception("Failed to create $name via MediaStore")
            return context.contentResolver.openOutputStream(uri)
                    ?: throw Exception("Failed to open output stream for $name")
        }
    }

    /** Android 9 and below: write straight to the public Documents directory (legacy storage). */
    private inner class LegacyBackupDestination(folderName: String) : BackupDestination {
        private val dir = File(legacyBackupDir(), folderName).apply {
            if (!exists() && !mkdirs()) throw Exception("Failed to create backup directory $this")
        }

        override fun writeFile(name: String, bytes: ByteArray) {
            File(dir, name).outputStream().use { it.write(bytes) }
        }

        override fun openAttachment(name: String): OutputStream {
            val attachmentsDir = File(dir, ATTACHMENTS_DIR)
            if (!attachmentsDir.exists() && !attachmentsDir.mkdirs()) {
                throw Exception("Failed to create attachments directory $attachmentsDir")
            }
            return File(attachmentsDir, name).outputStream()
        }
    }

    /** Writes a backup set into a date-and-time sub-folder of a folder the user picked via SAF. */
    private inner class SafBackupDestination(tree: DocumentFile, folderName: String) : BackupDestination {
        private val backupDir = tree.createDirectory(folderName)
                ?: throw Exception("Failed to create backup sub-folder")
        private var attachmentsDir: DocumentFile? = null

        override fun writeFile(name: String, bytes: ByteArray) {
            val file = backupDir.createFile("application/json", name)
                    ?: throw Exception("Failed to create $name")
            (context.contentResolver.openOutputStream(file.uri)
                    ?: throw Exception("Failed to open output stream for $name")).use { it.write(bytes) }
        }

        override fun openAttachment(name: String): OutputStream {
            val dir = attachmentsDir
                    ?: (backupDir.createDirectory(ATTACHMENTS_DIR)
                            ?: throw Exception("Failed to create attachments sub-folder"))
                            .also { attachmentsDir = it }
            val file = dir.createFile("application/octet-stream", name)
                    ?: throw Exception("Failed to create attachment $name")
            return context.contentResolver.openOutputStream(file.uri)
                    ?: throw Exception("Failed to open output stream for $name")
        }
    }

    @SuppressLint("Recycle") // InputStream is closed by Okio BufferedSource
    private fun <T> readJson(file: DocumentFile, adapter: JsonAdapter<T>): T? {
        return try {
            val stream = context.contentResolver.openInputStream(file.uri)
            if (stream == null) {
                Timber.w("readJson: no input stream for a file of the backup")
                return null
            }
            stream.source().buffer().use(adapter::fromJson)
        } catch (e: Exception) {
            // Some third-party file-manager SAF providers hand back URIs we are not allowed to read
            // (SecurityException). Skip the file instead of letting the restore screen crash.
            Timber.w(e, "readJson: failed to read a file of the backup")
            null
        }
    }

    private fun <T> readJson(tree: DocumentFile, fileName: String, adapter: JsonAdapter<T>): T? {
        val file = tree.findFile(fileName) ?: run {
            note { "a file looked for in the backup is not there" }
            return null
        }
        return readJson(file, adapter)
    }

    /**
     * Maps the messages of the type, oldest first, read a page at a time so that they are never all
     * held at once
     */
    private fun <T> mapMessagesOfType(type: String, transform: (index: Int, message: Message) -> T): List<T> {
        val results = ArrayList<T>()
        do {
            val page = db.messageDao().getPageOfType(type, MESSAGE_PAGE_SIZE, results.size)
            page.forEach { message -> results += transform(results.size, message.toModel()) }
        } while (page.size == MESSAGE_PAGE_SIZE)
        return results
    }

    private fun messageToBackupMessage(message: Message, recipients: List<String>?) = BackupMessage(
            type = message.boxId,
            address = message.address,
            date = message.date,
            dateSent = message.dateSent,
            read = message.read,
            status = message.deliveryStatus,
            body = message.body,
            protocol = 0,
            serviceCenter = null,
            locked = message.locked,
            subId = message.subId,
            recipients = recipients
    )

    /**
     * Builds the backup payload for one MMS: its recipient list (used to re-resolve the thread on
     * restore), the raw address rows from the provider, and every part. Binary parts are streamed to
     * their own file under the attachments/ sub-folder and referenced by name; text and SMIL parts keep
     * their text inline.
     */
    private fun messageToBackupMms(
        message: Message,
        recipients: List<String>,
        destination: BackupDestination
    ): BackupMmsMessage {
        val parts = message.parts.map { part ->
            // Only these live in the provider's TEXT column; everything else (images, audio recordings,
            // video, vCards, PDFs, ...) is a binary file, matching how the platform's PduPersister
            // stores parts. In particular text/x-vcard is binary despite the "text/" prefix.
            val isText = part.type.equals("text/plain", ignoreCase = true) ||
                    part.type.equals("text/html", ignoreCase = true) ||
                    part.type.equals("application/smil", ignoreCase = true)
            if (isText) {
                BackupMmsPart(type = part.type, seq = part.seq, name = part.name, text = part.text)
            } else {
                val fileName = attachmentFileName(part)
                val written = writeAttachment(part.getUri(), destination, fileName)
                BackupMmsPart(
                        type = part.type,
                        seq = part.seq,
                        name = part.name,
                        dataFile = if (written) fileName else null)
            }
        }

        return BackupMmsMessage(
                boxId = message.boxId,
                date = message.date,
                dateSent = message.dateSent,
                read = message.read,
                seen = message.seen,
                locked = message.locked,
                subId = message.subId,
                subject = message.subject,
                messageType = message.messageType,
                mmsStatus = message.mmsStatus,
                textContentType = message.textContentType,
                recipients = recipients,
                addresses = readMmsAddresses(message.contentId),
                parts = parts)
    }

    /** Reads the address rows (sender + recipients, with their PDU type) for an MMS from the provider. */
    private fun readMmsAddresses(contentId: Long): List<BackupMmsAddress> {
        if (contentId == 0L) return emptyList()
        val uri = Telephony.Mms.CONTENT_URI.buildUpon()
                .appendPath(contentId.toString())
                .appendPath("addr")
                .build()
        val projection = arrayOf(Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE, Telephony.Mms.Addr.CHARSET)
        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val addresses = mutableListOf<BackupMmsAddress>()
                while (cursor.moveToNext()) {
                    val address = cursor.getString(0)
                    if (address.isNullOrBlank() || address == "insert-address-token") continue
                    val type = cursor.getInt(1)
                    val charset = cursor.getInt(2).takeIf { it > 0 } ?: 106
                    addresses.add(BackupMmsAddress(address, type, charset))
                }
                addresses
            } ?: emptyList()
        } catch (e: Exception) {
            Timber.w(e)
            emptyList()
        }
    }

    /** A unique, filesystem-safe name for a binary part's file, keyed on its unique provider id. */
    private fun attachmentFileName(part: MmsPart): String {
        val ext = part.type.substringAfter('/', "").substringBefore(';').trim()
        return if (ext.isBlank()) "part_${part.id}" else "part_${part.id}.$ext"
    }

    /**
     * Streams one attachment straight into its own file in the backup, without
     * ever holding it all in memory. Returns true if it was written, so callers only reference files
     * that actually exist.
     */
    @SuppressLint("Recycle") // streams closed by use{}
    private fun writeAttachment(uri: Uri, destination: BackupDestination, fileName: String): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                destination.openAttachment(fileName).use { output -> input.copyTo(output) }
                true
            } ?: run {
                note { "an attachment could not be opened, left out of the backup" }
                false
            }
        } catch (e: Exception) {
            Timber.w(e)
            false
        }
    }

    override fun getBackupProgress(): Observable<BackupRepository.Progress> = backupProgress

    /** Where a picked .zip backup is unpacked so it can be read like a folder. */
    private val restoreTempDir: File
        get() = File(context.cacheDir, RESTORE_TEMP_DIR)

    /** Where the attachments of a scheduled message are read before it is saved with its own copies */
    private val restoreTempScheduledDir: File
        get() = File(context.cacheDir, "$RESTORE_TEMP_DIR-scheduled")

    override fun clearRestoreCache() {
        runCatching { restoreTempDir.deleteRecursively() }
                .onFailure { error -> Timber.w(error, "Failed to clear the restore cache") }
    }

    override fun importZip(zip: Uri): Uri? {
        return try {
            val dir = restoreTempDir
            // Also cleared once the restore is done; this covers a previous run killed part-way.
            if (dir.exists()) dir.deleteRecursively()
            dir.mkdirs()

            var unpacked = 0
            var refused = 0
            context.contentResolver.openInputStream(zip)?.use { input ->
                ZipInputStream(BufferedInputStream(input)).use { zin ->
                    var entry = zin.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val outFile = File(dir, entry.name)
                            // Guard against a malicious archive writing outside the temp directory (Zip Slip).
                            if (outFile.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                                outFile.parentFile?.mkdirs()
                                outFile.outputStream().use { output -> zin.copyTo(output) }
                                unpacked++
                            } else {
                                refused++
                            }
                        }
                        zin.closeEntry()
                        entry = zin.nextEntry
                    }
                }
            } ?: note { "the picked zip could not be opened" }
            note { "zip backup unpacked: $unpacked files, $refused refused for pointing outside of it" }
            DocumentFile.fromFile(dir).uri
        } catch (e: Exception) {
            Timber.w(e)
            null
        }
    }

    /** Resolves a backup source Uri to a document tree, accepting both SAF trees and local file paths. */
    private fun documentTree(uri: Uri): DocumentFile? =
            if (uri.scheme == "file") uri.path?.let { path -> DocumentFile.fromFile(File(path)) }
            else DocumentFile.fromTreeUri(context, uri)

    /**
     * Every way this can come back empty shows the user the same "backup could not be read" message,
     * so each one says which it was: the caller has no other way to tell an unreadable folder from a
     * folder that simply holds no backup.
     */
    override fun listBackups(folder: Uri): List<BackupFolder> {
        return try {
            val tree = documentTree(folder)
            if (tree == null) {
                Timber.w("listBackups: no document tree for the picked folder")
                return emptyList()
            }
            val adapter = moshi.adapter(BackupManifest::class.java)

            // If the user picked a single backup sub-folder directly, it holds the manifest itself.
            tree.findFile("manifest.json")?.let { manifest ->
                val backup = toBackupFolder(manifest, folderName = "", adapter)
                if (backup == null) Timber.w("listBackups: unusable manifest in the picked folder")
                else note { "the picked folder is one backup, holding ${backup.categories}" }
                return listOfNotNull(backup)
            }

            // Otherwise the user picked the parent folder: each date-and-time sub-folder is one backup.
            val entries = tree.listFiles()
            val backups = entries
                    .filter { file -> file.isDirectory }
                    .mapNotNull { dir ->
                        val name = dir.name ?: return@mapNotNull null
                        val manifest = dir.findFile("manifest.json")
                        if (manifest == null) {
                            Timber.w("listBackups: a folder without manifest.json")
                            return@mapNotNull null
                        }
                        toBackupFolder(manifest, folderName = name, adapter)
                    }
                    .sortedByDescending { backup -> backup.date }
            if (backups.isEmpty()) {
                Timber.w("listBackups: no backup set in the picked folder, among ${entries.size} entries " +
                        "(${entries.count { it.isDirectory }} folders)")
            }
            note { "backups to restore from in the picked folder: ${backups.size}" }
            backups
        } catch (e: Exception) {
            Timber.w(e, "listBackups: failed")
            emptyList()
        }
    }

    private fun toBackupFolder(
        manifestFile: DocumentFile,
        folderName: String,
        adapter: JsonAdapter<BackupManifest>
    ): BackupFolder? {
        val manifest = readJson(manifestFile, adapter) ?: return null
        val categories = manifest.files.keys
                .mapNotNull { categoryName -> BackupCategory.values().firstOrNull { it.name == categoryName } }
                .toSet()
        if (categories.isEmpty()) {
            Timber.w("toBackupFolder: manifest names no known category among ${manifest.files.size}")
            return null
        }
        return BackupFolder(folderName, manifest.createdAt, categories)
    }

    override fun performRestore(folder: Uri, folderName: String, categories: Set<BackupCategory>) {
        // If a backup or restore is already running, or nothing was selected, don't do anything
        if (isBackupOrRestoreRunning() || categories.isEmpty()) {
            note {
                if (categories.isEmpty()) "restore not started: nothing was selected"
                else "restore not started: a backup or a restore is already running"
            }
            return
        }

        note { "restore started: $categories" }
        val startedAt = SystemClock.elapsedRealtime()
        // A stop asked of an earlier restore past its messages would otherwise end this one at once
        stopFlag = false
        restoreProgress.onNext(BackupRepository.Progress.Parsing())

        val tree = documentTree(folder)
        val backupDir = when {
            tree == null -> null
            folderName.isEmpty() -> tree
            else -> tree.findFile(folderName)
        }
        val manifest = backupDir?.let { readJson(it, "manifest.json", moshi.adapter(BackupManifest::class.java)) }
        if (backupDir == null || manifest == null) {
            note {
                if (backupDir == null) "restore not done: the backup folder can't be opened"
                else "restore not done: the backup's manifest is missing or unreadable"
            }
            restoreProgress.onNext(BackupRepository.Progress.Idle())
            return
        }

        val simIds = simIdsKept(manifest)

        // Each category is restored inside its own guard so a failure in one never cascades into the
        // others (the conversation overlay and scheduled messages come last and would otherwise be
        // skipped whenever anything before them threw).

        // Settings first (instant); it seeds templates and every toggle before messages come in.
        if (BackupCategory.SETTINGS in categories) {
            restoreCategory(BackupCategory.SETTINGS, manifest) { fileName -> restoreSettings(backupDir, fileName) }
        }

        if (BackupCategory.BLOCKING in categories) {
            restoreCategory(BackupCategory.BLOCKING, manifest) { fileName -> restoreBlocking(backupDir, fileName) }
        }

        // Messages restore is synchronous end-to-end: restoreMessages now waits for the (otherwise
        // asynchronous) sync to finish, so the conversation overlay below matches real, synced threads.
        var outcome = BackupRepository.Progress.Finished()
        if (BackupCategory.MESSAGES in categories) {
            val fileName = manifest.files[BackupCategory.MESSAGES.name]
            if (fileName == null) note { "restore MESSAGES skipped: this backup has none" }
            if (fileName != null) {
                val restored = try {
                    restoreMessages(backupDir, fileName, simIds)
                } catch (e: Exception) {
                    Timber.w(e)
                    outcome // a thrown failure still shouldn't abort the later categories
                }
                if (restored == null) {
                    // The user cancelled mid-restore: what was put back so far is still shown
                    syncRestoredMessages()
                    restoreProgress.onNext(BackupRepository.Progress.Idle())
                    return
                }
                outcome = restored
            }
        }

        // Conversation overlay after the sync has completed: it matches by address against the now-synced
        // conversations, so archived / pinned / blocked / named threads are re-applied.
        if (BackupCategory.CONVERSATIONS in categories) {
            restoreCategory(BackupCategory.CONVERSATIONS, manifest) { fileName ->
                restoreConversations(backupDir, fileName, simIds)
            }
        }

        if (BackupCategory.SCHEDULED in categories) {
            restoreCategory(BackupCategory.SCHEDULED, manifest) { fileName ->
                restoreScheduled(backupDir, fileName, simIds)
            }
        }

        note { "restore done in ${SystemClock.elapsedRealtime() - startedAt} ms" }
        // Mark the task finished, and set it as Idle a second later
        restoreProgress.onNext(outcome)
        Timer().schedule(1000) { restoreProgress.onNext(BackupRepository.Progress.Idle()) }
    }

    /** This phone, as Android names it to this app alone */
    @SuppressLint("HardwareIds")
    private fun phoneId(): String? =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)

    /**
     * Which SIM ids of a backup still name the same SIM. Each phone numbers its own, so those of
     * another phone would fall on the wrong one here.
     */
    private fun simIdsKept(manifest: BackupManifest): (Int) -> Boolean = when (manifest.phone) {
        null -> subscriptionManager.activeSubscriptionInfoList.map { sim -> sim.subscriptionId }::contains
        phoneId() -> { _ -> true }
        else -> { _ -> false }
    }.also { note { "restore: from this phone=${manifest.phone == phoneId()}, told=${manifest.phone != null}" } }

    private fun Backup.withSimIds(kept: (Int) -> Boolean) = copy(
        messages = messages.map { message -> if (kept(message.subId)) message else message.copy(subId = -1) },
        mms = mms.map { message -> if (kept(message.subId)) message else message.copy(subId = -1) }
    )

    /**
     * Runs one category's restore in isolation: resolves its file from the manifest, logs when it is
     * selected but missing from the backup, and never lets its failure escape to abort other categories.
     */
    private fun restoreCategory(
        category: BackupCategory,
        manifest: BackupManifest,
        restore: (String) -> Unit
    ) {
        val fileName = manifest.files[category.name]
        if (fileName == null) {
            Timber.w("${category.name} was selected to restore but isn't in this backup")
            return
        }
        try {
            note { "restoring ${category.name}" }
            restore(fileName)
        } catch (e: Exception) {
            Timber.w(e, "Failed to restore ${category.name}")
        }
    }

    /** Re-applies backed-up preferences. Returns silently if the file is missing. */
    private fun restoreSettings(tree: DocumentFile, fileName: String) {
        val settings = readJson(tree, fileName, moshi.adapter(SettingsBackup::class.java))
                ?: run {
                    note { "settings not restored: their file can't be read" }
                    return
                }

        note { "restoring ${settings.total()} settings, those of this device only are left out" }

        putSettings(settings) { key -> key.takeIf(::travelsAsSetting) }
    }

    /** Stores [settings], each under what [storedKey] makes of its key, leaving out those it has none for */
    private fun putSettings(settings: SettingsBackup, storedKey: (String) -> String?) {
        sharedPrefs.edit().apply {
            settings.booleans.forEach { (key, value) -> storedKey(key)?.let { putBoolean(it, value) } }
            settings.ints.forEach { (key, value) -> storedKey(key)?.let { putInt(it, value) } }
            settings.longs.forEach { (key, value) -> storedKey(key)?.let { putLong(it, value) } }
            settings.floats.forEach { (key, value) -> storedKey(key)?.let { putFloat(it, value) } }
            settings.strings.forEach { (key, value) -> storedKey(key)?.let { putString(it, value) } }
            settings.stringSets.forEach { (key, value) -> storedKey(key)?.let { putStringSet(it, value.toSet()) } }
        }.apply()
    }

    /** Restores the blocklist and content filters through their repositories (idempotent). */
    private fun restoreBlocking(dir: DocumentFile, fileName: String) {
        val blocking = readJson(dir, fileName, moshi.adapter(BlockingBackup::class.java)) ?: run {
            note { "blocking not restored: its file can't be read" }
            return
        }
        note {
            "restoring ${blocking.blockedNumbers.size} blocked numbers, ${blocking.contentFilters.size} content filters"
        }

        if (blocking.blockedNumbers.isNotEmpty()) {
            blockingRepo.blockNumber(*blocking.blockedNumbers.toTypedArray())
        }
        blocking.contentFilters.forEach { filter ->
            messageContentFilterRepo.createFilter(
                    MessageContentFilterData(filter.value, filter.caseSensitive, filter.isRegex, filter.includeContacts))
        }
    }

    /**
     * Re-applies the per-conversation overlay (archived / pinned / blocked / hidden / name / settings) by matching
     * each backed-up conversation to an existing one by recipient address. Conversations not present on
     * this device are skipped.
     */
    private fun restoreConversations(dir: DocumentFile, fileName: String, simIds: (Int) -> Boolean) {
        val backup = readJson(dir, fileName, moshi.adapter(ConversationsBackup::class.java)) ?: run {
            note { "conversations not restored: their file can't be read" }
            return
        }

        var matched = 0
        backup.conversations.forEach { conversation ->
            val existing = conversationRepo.getConversation(conversation.addresses) ?: return@forEach
            matched++
            val threadId = existing.id

            if (conversation.archived) conversationRepo.markArchived(threadId)
            if (conversation.pinned) conversationRepo.markPinned(threadId)
            if (conversation.hidden) conversationRepo.setHidden(listOf(threadId), true)
            if (conversation.blocked) {
                conversationRepo.markBlocked(listOf(threadId), conversation.blockingClient ?: 0, conversation.blockReason)
            }
            conversation.subId?.takeIf(simIds)?.let { subId -> conversationRepo.setSubscription(threadId, subId) }
            conversation.sendAsGroup?.let { sendAsGroup -> conversationRepo.updateSendAsGroup(threadId, sendAsGroup) }
            if (conversation.name.isNotBlank()) {
                conversationRepo.setConversationName(threadId, conversation.name).blockingAwait()
            }
            conversation.settings?.let { settings ->
                putSettings(settings) { key -> if (key in CONVERSATION_SETTINGS) "$key$threadId" else null }
            }
            conversation.colors?.forEach { (address, color) ->
                existing.recipients
                        .find { recipient -> phoneNumberUtils.compare(recipient.address, address) }
                        ?.let { recipient -> prefs.theme(recipient.id).set(color) }
            }
        }
        note {
            "conversations restored: $matched of ${backup.conversations.size}, " +
                    "${backup.conversations.size - matched} skipped as not on this phone"
        }
    }

    /**
     * Restores pending scheduled messages. Only future-dated ones are kept (past ones are obsolete and
     * would otherwise fire immediately). Each is saved with its attachments and its alarm re-armed so
     * it sends at its time; the conversation link is re-resolved by recipient address.
     */
    private fun restoreScheduled(dir: DocumentFile, fileName: String, simIds: (Int) -> Boolean) {
        val backup = readJson(dir, fileName, moshi.adapter(ScheduledBackup::class.java)) ?: run {
            note { "scheduled messages not restored: their file can't be read" }
            return
        }

        val attachmentsDir = dir.findFile(ATTACHMENTS_DIR)
        val scheduled = scheduledMessageRepo.getScheduledMessagesSnapshot()
        backup.messages
                .filter { message -> message.date > now() }
                .also { future ->
                    note {
                        "scheduled messages: ${backup.messages.size} in the backup, " +
                                "${backup.messages.size - future.size} skipped as their time has passed"
                    }
                }
                // One already scheduled is not scheduled again, so restoring a backup twice leaves the same messages
                .filterNot { message ->
                    scheduled.any { existing ->
                        existing.date == message.date && existing.recipients == message.recipients &&
                                existing.body == message.body && existing.sendAsGroup == message.sendAsGroup
                    }
                }
                .also { new -> note { "scheduled messages to restore, those already there left out: ${new.size}" } }
                .forEach { message ->
                    val conversation = conversationRepo.getConversation(message.recipients)
                    val subId = message.subId.takeIf(simIds) ?: sendingSim.of(conversation)?.subscriptionId ?: -1
                    val files = message.attachmentFiles.orEmpty().mapIndexedNotNull { index, attachment ->
                        readScheduledAttachment(attachmentsDir, attachment, File(restoreTempScheduledDir, "$index"))
                    }
                    addScheduledMessage.buildObservable(AddScheduledMessage.Params(
                            message.date, subId, message.recipients, message.sendAsGroup, message.body,
                            // A backup that holds no copy only names files of the install it was made on
                            files.ifEmpty { message.attachments.map(Uri::parse).filter { it.resourceExists(context) } },
                            conversation?.id ?: 0))
                            .ignoreElements()
                            .blockingAwait()
                    restoreTempScheduledDir.deleteRecursively()
                }
    }

    /** Copies a backed-up attachment into [folder] under the name it had, or null if it can't be read */
    @SuppressLint("Recycle") // streams closed by use{}
    private fun readScheduledAttachment(
        attachmentsDir: DocumentFile?,
        attachment: ScheduledAttachmentBackup,
        folder: File
    ): Uri? = try {
        val copy = File(folder, File(attachment.name).name)
        folder.mkdirs()
        attachmentsDir?.findFile(attachment.dataFile)
                ?.let { file -> context.contentResolver.openInputStream(file.uri) }
                ?.use { input -> copy.outputStream().use { output -> input.copyTo(output) } }
                ?.let { copy.toUri() }
                ?: run {
                    note { "an attachment of a scheduled message is not in the backup or can't be opened" }
                    null
                }
    } catch (e: Exception) {
        Timber.w(e)
        null
    }

    /**
     * Identity of an SMS for restore purposes: sender, exact timestamp, direction and text. Every one
     * of these is written back verbatim by the restore, so a message that is already on the device
     * produces the same key. Strict on purpose — skipping a message that is not really a duplicate
     * would lose it, while missing one only leaves the duplicate that exists today.
     */
    private fun smsKey(address: String?, date: Long, boxId: Int, body: String?) =
            "${address.orEmpty()}|$date|$boxId|${body.orEmpty()}"

    private fun smsKey(message: BackupMessage) = smsKey(message.address, message.date, message.type, message.body)

    /**
     * Same for an MMS, keyed on thread, timestamp (the provider stores seconds) and direction. The
     * thread matters: sending one MMS to several people individually produces messages sharing a
     * second and a box, and they must not cancel each other out. Several may still share one, such as
     * photos sent one right after the other, which is why these are counted.
     */
    private fun mmsKey(threadId: Long, dateSeconds: Long, boxId: Int) = "$threadId|$dateSeconds|$boxId"

    /** Keys of the SMS already on the device, read in one pass so the restore can skip them. */
    private fun existingSmsKeys(): MutableSet<String> {
        val projection = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.BODY)
        return try {
            context.contentResolver.query(Telephony.Sms.CONTENT_URI, projection, null, null, null)
                    ?.use { cursor ->
                        val keys = HashSet<String>(cursor.count)
                        while (cursor.moveToNext()) {
                            keys.add(smsKey(cursor.getString(0), cursor.getLong(1), cursor.getInt(2), cursor.getString(3)))
                        }
                        keys
                    } ?: run {
                        note { "the system gave no list of SMS, restoring without duplicate checks" }
                        HashSet()
                    }
        } catch (e: Exception) {
            // Without the list we simply restore everything, which is the previous behaviour.
            Timber.w(e, "Could not list existing SMS, restoring without duplicate checks")
            HashSet()
        }
    }

    /** How many MMS already on the device have each key. */
    private fun existingMmsKeys(): MutableMap<String, Int> {
        val projection = arrayOf(Telephony.Mms.THREAD_ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX)
        return try {
            context.contentResolver.query(Telephony.Mms.CONTENT_URI, projection, null, null, null)
                    ?.use { cursor ->
                        val keys = HashMap<String, Int>(cursor.count)
                        while (cursor.moveToNext()) {
                            val key = mmsKey(cursor.getLong(0), cursor.getLong(1), cursor.getInt(2))
                            keys[key] = (keys[key] ?: 0) + 1
                        }
                        keys
                    } ?: run {
                        note { "the system gave no list of MMS, restoring without duplicate checks" }
                        HashMap()
                    }
        } catch (e: Exception) {
            Timber.w(e, "Could not list existing MMS, restoring without duplicate checks")
            HashMap()
        }
    }

    /**
     * Restores SMS and MMS messages into the system provider, then triggers a sync. Returns null if
     * the user cancelled part-way through (so the caller can leave the progress at Idle).
     */
    private fun restoreMessages(
        tree: DocumentFile,
        fileName: String,
        simIds: (Int) -> Boolean
    ): BackupRepository.Progress.Finished? {
        val backup = readJson(tree, fileName, moshi.adapter(Backup::class.java))?.withSimIds(simIds)
                ?: run {
                    note { "messages not restored: their file can't be read" }
                    return BackupRepository.Progress.Finished()
                }

        // MMS attachment binaries live alongside messages.json in this sub-folder (absent if none)
        val attachmentsDir = tree.findFile(ATTACHMENTS_DIR)

        val total = backup.messages.size + backup.mms.size
        var errorCount = 0
        var skippedCount = 0

        // What the device already holds, read once up front: restoring onto a phone that still has
        // these messages used to insert a second copy of every one of them. The SMS ones grow as we
        // insert, so a backup containing the same message twice does not reintroduce the problem on a
        // clean device; the MMS ones, less precise, only stand for what was there.
        val existingSms = existingSmsKeys()
        val existingMms = existingMmsKeys()
        note {
            "restoring ${backup.messages.size} SMS and ${backup.mms.size} MMS; on the phone: ${existingSms.size} " +
                    "different SMS, ${existingMms.values.sum()} MMS; subscription ids kept=${prefs.canUseSubId.get()}"
        }

        backup.messages.chunked(SMS_BATCH_SIZE).forEachIndexed { index, batch ->
            if (stopFlag) {
                stopFlag = false
                note { "restore stopped by the user after ${index * SMS_BATCH_SIZE} of $total messages" }
                return null
            }

            restoreProgress.onNext(BackupRepository.Progress.Running(total, index * SMS_BATCH_SIZE))

            val missing = batch.filter { message -> !isStrayGroupCopy(message) && existingSms.add(smsKey(message)) }
            skippedCount += batch.size - missing.size
            errorCount += restoreSmsBatch(missing)
        }

        backup.mms.forEachIndexed { index, mms ->
            if (stopFlag) {
                stopFlag = false
                note { "restore stopped by the user after ${backup.messages.size + index} of $total messages" }
                return null
            }

            restoreProgress.onNext(BackupRepository.Progress.Running(total, backup.messages.size + index))

            try {
                if (!restoreMms(mms, attachmentsDir, existingMms)) skippedCount++
            } catch (e: Exception) {
                Timber.w(e)
                errorCount++
            }
        }

        if (errorCount > 0) {
            Timber.w(Exception("Failed to restore $errorCount/$total messages"))
        }
        note {
            "messages restored: $total in the backup, $skippedCount skipped as already on the device or stray " +
                    "group copies (${backup.messages.count(::isStrayGroupCopy)} of these), $errorCount failed"
        }

        syncRestoredMessages()
        return BackupRepository.Progress.Finished(errorCount, total)
    }

    /**
     * Whether this is the copy a group kept of an SMS sent to each of its members, from a backup that
     * doesn't tell which group. It would end up in a conversation with nobody, and each member's
     * conversation has its own copy.
     */
    private fun isStrayGroupCopy(message: BackupMessage) =
            message.address.isBlank() && message.recipients.isNullOrEmpty() &&
                    message.type != Telephony.Sms.MESSAGE_TYPE_INBOX

    /**
     * Writes these SMS at once: the system tells every app about each write, which one by one takes
     * longer than the writes themselves. Returns how many could not be written.
     */
    private fun restoreSmsBatch(messages: List<BackupMessage>): Int {
        if (messages.isEmpty()) return 0

        return try {
            val values = messages.map(::smsValues).toTypedArray()
            val inserted = context.contentResolver.bulkInsert(Telephony.Sms.CONTENT_URI, values)
            if (inserted < values.size) note { "a batch of SMS: only $inserted of ${values.size} written" }
            messages.size - inserted
        } catch (e: Exception) {
            Timber.w(e)
            val written = existingSmsKeys()
            messages.filterNot { message -> smsKey(message) in written }.count { message -> !restoreSms(message) }
        }
    }

    private fun restoreSms(message: BackupMessage): Boolean = try {
        context.contentResolver.insert(Telephony.Sms.CONTENT_URI, smsValues(message)) != null
    } catch (e: Exception) {
        Timber.w(e)
        false
    }

    private fun smsValues(message: BackupMessage): ContentValues {
        val values = contentValuesOf(
                Telephony.Sms.TYPE to message.type,
                Telephony.Sms.ADDRESS to message.address,
                Telephony.Sms.DATE to message.date,
                Telephony.Sms.DATE_SENT to message.dateSent,
                Telephony.Sms.READ to message.read,
                Telephony.Sms.SEEN to 1,
                Telephony.Sms.STATUS to message.status,
                Telephony.Sms.BODY to message.body,
                Telephony.Sms.PROTOCOL to message.protocol,
                Telephony.Sms.SERVICE_CENTER to message.serviceCenter,
                Telephony.Sms.LOCKED to message.locked
        )

        if (prefs.canUseSubId.get()) {
            values.put(Telephony.Sms.SUBSCRIPTION_ID, message.subId)
        }

        // Android finds the thread of a message by its address, which one sent to several people or
        // received without a sender doesn't have
        val recipients = message.recipients?.takeIf { it.isNotEmpty() }
            ?: listOf(message.address).takeIf { message.address.isBlank() }
        recipients?.let { values.put(Telephony.Sms.THREAD_ID, TelephonyCompat.getOrCreateThreadId(context, it)) }

        return values
    }

    /**
     * Syncs the messages put back into the system provider, then waits for it to finish. syncMessages()
     * does its database work on a background thread, so without this wait the conversation-overlay
     * restore that follows would race an empty database (and the restore would report "finished"
     * while the import is still going).
     */
    private fun syncRestoredMessages() {
        restoreProgress.onNext(BackupRepository.Progress.Syncing())
        syncRepo.syncMessages()
        awaitSyncCompletion()
    }

    /**
     * Blocks the calling (restore) thread until the asynchronous message sync has returned to Idle, so
     * everything that depends on synced conversations runs against real data. syncMessages() flips the
     * progress to Running synchronously before returning, so we wait for the genuine completion signal.
     */
    private fun awaitSyncCompletion() {
        try {
            syncRepo.syncProgress
                    .filter { progress -> progress is SyncRepository.SyncProgress.Idle }
                    .timeout(30, TimeUnit.MINUTES)
                    .blockingFirst()
        } catch (e: Exception) {
            Timber.w(e)
        }
    }

    /**
     * When a conversation's recipient list wasn't captured, derive the thread's other party from the raw
     * address rows: the sender (FROM) for an incoming MMS, the recipients (TO) for an outgoing one. This
     * avoids building a bogus "self + sender" group thread from all address rows.
     */
    private fun fallbackRecipients(mms: BackupMmsMessage): List<String> {
        val wantedType = if (mms.boxId == Telephony.Mms.MESSAGE_BOX_INBOX) PduHeaders.FROM else PduHeaders.TO
        return mms.addresses.filter { it.type == wantedType }.map { it.address }
                .ifEmpty { mms.addresses.map { it.address } }
                .distinct()
    }

    /**
     * Re-inserts one MMS into the system provider, mirroring the app's own send path: create the
     * message row, then its parts (text inline, binary written to the part's output stream), then its
     * address rows. The thread is re-resolved from the recipient list, and dates go back to seconds.
     */
    private fun restoreMms(
        mms: BackupMmsMessage,
        attachmentsDir: DocumentFile?,
        existingMms: MutableMap<String, Int>
    ): Boolean {
        val recipients = mms.recipients.ifEmpty { fallbackRecipients(mms) }
        if (recipients.isEmpty()) {
            Timber.w("MMS skipped: no recipients (box=${mms.boxId}, parts=${mms.parts.size})")
            return true
        }

        val threadId = TelephonyCompat.getOrCreateThreadId(context, recipients)
        if (threadId <= 0L) {
            Timber.w("MMS skipped: couldn't resolve a thread for ${recipients.size} recipient(s)")
            return true
        }

        // The thread is only known here, so the already-present check happens now rather than in the
        // caller. Returning false says "this one was already on the device", nothing was written.
        val key = mmsKey(threadId, mms.date / 1000L, mms.boxId)
        val present = existingMms[key] ?: 0
        if (present > 0) {
            existingMms[key] = present - 1
            return false
        }

        val values = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, threadId)
            put(Telephony.Mms.DATE, mms.date / 1000L)
            put(Telephony.Mms.DATE_SENT, mms.dateSent / 1000L)
            put(Telephony.Mms.MESSAGE_BOX, mms.boxId)
            put(Telephony.Mms.READ, if (mms.read) 1 else 0)
            put(Telephony.Mms.SEEN, if (mms.seen) 1 else 0)
            put(Telephony.Mms.LOCKED, if (mms.locked) 1 else 0)
            put(Telephony.Mms.MESSAGE_TYPE, mms.messageType)
            put(Telephony.Mms.STATUS, mms.mmsStatus)
            put(Telephony.Mms.MMS_VERSION, MMS_VERSION)
            put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related")
            if (mms.subject.isNotBlank()) {
                // The provider holds the bytes of the subject, one per character, next to their charset
                put(Telephony.Mms.SUBJECT, PduPersister.toIsoString(mms.subject.toByteArray()))
                put(Telephony.Mms.SUBJECT_CHARSET, 106)
            }
            if (prefs.canUseSubId.get()) {
                put(Telephony.Mms.SUBSCRIPTION_ID, mms.subId)
            }
        }

        val mmsUri = context.contentResolver.insert(Telephony.Mms.CONTENT_URI, values)
                ?: throw Exception("MMS insert refused (box=${mms.boxId}, thread=$threadId, parts=${mms.parts.size})")
        val mmsId = ContentUris.parseId(mmsUri)

        // Parts: text and SMIL keep their text in the TEXT column; binary parts get their bytes
        // written to the freshly-inserted part's output stream (as the provider expects).
        val partUri = Uri.parse("content://mms/$mmsId/part")
        mms.parts.forEach { part ->
            val partValues = ContentValues().apply {
                put(Telephony.Mms.Part.MSG_ID, mmsId)
                put(Telephony.Mms.Part.CONTENT_TYPE, part.type)
                if (part.seq != -1) put(Telephony.Mms.Part.SEQ, part.seq)
                part.name?.let { name ->
                    put(Telephony.Mms.Part.NAME, name)
                    put(Telephony.Mms.Part.CONTENT_LOCATION, name)
                    put(Telephony.Mms.Part.CONTENT_ID, "<$name>")
                }
                if (part.dataFile == null) {
                    put(Telephony.Mms.Part.TEXT, part.text ?: "")
                }
            }
            val insertedPart = context.contentResolver.insert(partUri, partValues) ?: run {
                note { "the system refused a part of type ${mime(part.type)} of content://mms/$mmsId" }
                return@forEach
            }
            part.dataFile?.let { dataFile ->
                streamAttachmentInto(attachmentsDir, dataFile, insertedPart)
            }
        }

        // Address rows: replayed verbatim so the sender (FROM) and recipients (TO) are preserved.
        val addrUri = Uri.parse("content://mms/$mmsId/addr")
        mms.addresses.forEach { addr ->
            val addrValues = ContentValues().apply {
                put(Telephony.Mms.Addr.ADDRESS, addr.address)
                put(Telephony.Mms.Addr.TYPE, addr.type)
                put(Telephony.Mms.Addr.CHARSET, addr.charset)
            }
            context.contentResolver.insert(addrUri, addrValues)
        }
        return true
    }

    /**
     * Streams one backed-up attachment file straight into the freshly-inserted MMS part's output
     * stream, without holding it in memory. A missing or unreadable attachment is skipped (the part is
     * simply left without its binary) rather than failing the whole restore.
     */
    @SuppressLint("Recycle") // streams closed by use{}
    private fun streamAttachmentInto(attachmentsDir: DocumentFile?, fileName: String, partUri: Uri) {
        val file = attachmentsDir?.findFile(fileName) ?: run {
            note { "an attachment is not in the backup, its MMS part stays empty" }
            return
        }
        try {
            context.contentResolver.openInputStream(file.uri)?.use { input ->
                context.contentResolver.openOutputStream(partUri)?.use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            Timber.w(e)
        }
    }

    override fun getRestoreProgress(): Observable<BackupRepository.Progress> = restoreProgress

    override fun stopRestore() {
        note { "stop of the restore asked" }
        stopFlag = true
    }

    private fun isBackupOrRestoreRunning(): Boolean {
        return backupProgress.blockingFirst().running || restoreProgress.blockingFirst().running
    }

    // region Backup management (list / rename / delete)

    override fun getManagedBackups(): List<BackupItem> {
        val tree = getBackupDocumentTree()
        return try {
            when {
                tree != null -> listSafBackups(tree)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> listMediaStoreBackups()
                else -> listLegacyBackups()
            }.sortedByDescending { backup -> backup.date }
                    .also { backups ->
                        note { "saved backups found: ${backups.size}, of which zip: ${backups.count { it.isZip }}" }
                    }
        } catch (e: Exception) {
            Timber.w(e)
            emptyList()
        }
    }

    override fun renameBackup(item: BackupItem, newName: String): Boolean {
        val safeName = newName.replace(UNSAFE_NAME_CHARACTERS, "-").trim { it.isWhitespace() || it == '.' }
        if (safeName == item.name) {
            note { "backup not renamed: the name is the same" }
            return true
        }
        if (safeName.isEmpty()) {
            note { "backup not renamed: nothing usable left of the new name" }
            return false
        }
        // The files of one backup would end up among those of the other
        val others = getManagedBackups() - item
        if (others.any { it.isZip == item.isZip && it.name.equals(safeName, ignoreCase = true) }) {
            note { "backup not renamed: another one already has that name" }
            return false
        }
        val tree = getBackupDocumentTree()
        return try {
            when {
                tree != null -> renameSafBackup(tree, item, safeName)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> renameMediaStoreBackup(item, safeName)
                else -> renameLegacyBackup(item, safeName)
            }.also { renamed ->
                note { "backup renamed=$renamed, zip=${item.isZip}" }
                if (renamed) forgetAutomaticBackup(item)
            }
        } catch (e: Exception) {
            Timber.w(e)
            false
        }
    }

    override fun deleteBackup(item: BackupItem): Boolean {
        val tree = getBackupDocumentTree()
        return try {
            when {
                tree != null -> deleteSafBackup(tree, item)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> deleteMediaStoreBackup(item)
                else -> deleteLegacyBackup(item)
            }.also { deleted ->
                note { "backup deleted=$deleted, zip=${item.isZip}" }
                if (deleted) forgetAutomaticBackup(item)
            }
        } catch (e: Exception) {
            Timber.w(e)
            false
        }
    }

    /** A backup deleted or renamed no longer counts among those the automatic backup may delete */
    private fun forgetAutomaticBackup(item: BackupItem) =
            prefs.automaticBackups.set(prefs.automaticBackups.get() - item.name)

    /** Parses the default yyyy-MM-dd_HH-mm-ss backup name into a timestamp; 0 once it has been renamed. */
    private fun dateFromName(name: String): Long {
        val position = ParsePosition(0)
        val date = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault()).parse(name, position)
        // A name typed after the date is a renamed backup too, and shows as such
        return date?.time?.takeIf { position.index == name.length } ?: 0
    }

    private fun childName(item: BackupItem): String = if (item.isZip) "${item.name}.zip" else item.name

    // SAF (the user's custom folder)

    private fun listSafBackups(tree: DocumentFile): List<BackupItem> =
            tree.listFiles().mapNotNull { file ->
                val name = file.name ?: return@mapNotNull null
                when {
                    file.isDirectory && file.findFile("manifest.json") != null ->
                            BackupItem(name, dateFromName(name), false)
                    !file.isDirectory && name.endsWith(".zip", ignoreCase = true) ->
                            name.dropLast(4).let { base -> BackupItem(base, dateFromName(base), true) }
                    else -> null
                }
            }

    private fun renameSafBackup(tree: DocumentFile, item: BackupItem, newName: String): Boolean {
        val newTarget = if (item.isZip) "$newName.zip" else newName
        return tree.findFile(childName(item))?.renameTo(newTarget) ?: false
    }

    private fun deleteSafBackup(tree: DocumentFile, item: BackupItem): Boolean =
            tree.findFile(childName(item))?.delete() ?: false

    // MediaStore (the default Documents/OpenMessages location on Android 10+)

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun mediaStoreCollection() = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** The folders of a backup that is not a .zip, as the media store names them */
    private fun backupFolders(name: String): Array<String> {
        val folder = "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_DIR/$name/"
        return arrayOf(folder, "$folder$ATTACHMENTS_DIR/")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun listMediaStoreBackups(): List<BackupItem> {
        val basePath = "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_DIR"
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH)
        val items = mutableListOf<BackupItem>()
        val seenFolders = mutableSetOf<String>()
        context.contentResolver.query(mediaStoreCollection(), projection,
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("$basePath/%"), null)?.use { cursor ->
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val pathCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameCol) ?: continue
                val path = (cursor.getString(pathCol) ?: "").trimEnd('/')
                when {
                    // A .zip sitting directly in the OpenMessages folder is one backup
                    name.endsWith(".zip", ignoreCase = true) && path.endsWith(BACKUP_DIR) ->
                            name.dropLast(4).let { base -> items.add(BackupItem(base, dateFromName(base), true)) }
                    // A manifest.json marks a folder backup; the parent folder name is the backup name
                    name == "manifest.json" -> {
                        val folder = path.substringAfterLast('/')
                        if (folder != BACKUP_DIR && seenFolders.add(folder)) {
                            items.add(BackupItem(folder, dateFromName(folder), false))
                        }
                    }
                }
            }
        }
        return items
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun deleteMediaStoreBackup(item: BackupItem): Boolean {
        val basePath = "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_DIR"
        return if (item.isZip) {
            context.contentResolver.delete(mediaStoreCollection(),
                    "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                    arrayOf("$basePath/", "${item.name}.zip")) > 0
        } else {
            (context.contentResolver.delete(mediaStoreCollection(),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?)", backupFolders(item.name)) > 0)
                    .also { removeEmptyMediaStoreFolder(item.name) }
        }
    }

    /**
     * Removes a backup's folder once its files went elsewhere: the media store moves and deletes
     * files but leaves the folders that held them, empty, in the user's Documents
     */
    @Suppress("DEPRECATION")
    private fun removeEmptyMediaStoreFolder(name: String) {
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "$BACKUP_DIR/$name")
        // Attachments sit a level down; a folder still holding anything is kept
        folder.listFiles()?.filter(File::isDirectory)?.forEach(File::delete)
        if (!folder.delete()) note { "backup folder left in place" }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun renameMediaStoreBackup(item: BackupItem, newName: String): Boolean {
        val basePath = "${Environment.DIRECTORY_DOCUMENTS}/$BACKUP_DIR"
        if (item.isZip) {
            // Renamed through its own uri: the provider refuses to rename through the whole collection
            val id = context.contentResolver.query(mediaStoreCollection(), arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                    arrayOf("$basePath/", "${item.name}.zip"), null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
                    ?: run {
                        note { "backup not renamed: the media store no longer finds its zip" }
                        return false
                    }
            val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "$newName.zip") }
            return context.contentResolver.update(
                    ContentUris.withAppendedId(mediaStoreCollection(), id), values, null, null) > 0
        }
        // Folder rename: move every file from .../<old>/... to .../<new>/... via its RELATIVE_PATH
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH)
        var moved = 0
        context.contentResolver.query(mediaStoreCollection(), projection,
                "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?)", backupFolders(item.name), null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val pathCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val path = cursor.getString(pathCol) ?: continue
                val newPath = path.replaceFirst("$basePath/${item.name}", "$basePath/$newName")
                val values = ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, newPath) }
                try {
                    if (context.contentResolver.update(
                                    ContentUris.withAppendedId(mediaStoreCollection(), id), values, null, null) > 0) {
                        moved++
                    }
                } catch (e: Exception) {
                    Timber.w(e)
                }
            }
        }
        if (moved > 0) removeEmptyMediaStoreFolder(item.name)
        return moved > 0
    }

    // Legacy public storage (Android 9 and below)

    // Only reached before Android 10, which has no other way to the public Documents directory
    @Suppress("DEPRECATION")
    private fun legacyBackupDir() =
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), BACKUP_DIR)

    private fun listLegacyBackups(): List<BackupItem> =
            legacyBackupDir().listFiles()?.mapNotNull { file ->
                when {
                    file.isDirectory && File(file, "manifest.json").exists() ->
                            BackupItem(file.name, dateFromName(file.name), false)
                    file.isFile && file.name.endsWith(".zip", ignoreCase = true) ->
                            file.name.dropLast(4).let { base -> BackupItem(base, dateFromName(base), true) }
                    else -> null
                }
            } ?: emptyList()

    private fun renameLegacyBackup(item: BackupItem, newName: String): Boolean {
        val old = File(legacyBackupDir(), childName(item))
        val new = File(legacyBackupDir(), if (item.isZip) "$newName.zip" else newName)
        return old.exists() && !new.exists() && old.renameTo(new)
    }

    private fun deleteLegacyBackup(item: BackupItem): Boolean =
            File(legacyBackupDir(), childName(item)).deleteRecursively()

    // endregion

}
