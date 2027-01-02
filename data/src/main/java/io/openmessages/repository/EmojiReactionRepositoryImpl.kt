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

import android.content.Context
import com.squareup.moshi.Moshi
import io.openmessages.database.AppDatabase
import io.openmessages.database.MessageWithRelations
import io.openmessages.extensions.isOnlyMedia
import io.openmessages.model.EmojiReaction
import io.openmessages.model.Message
import io.openmessages.util.EmojiPatternStrings
import io.openmessages.util.ReactionText
import io.openmessages.util.note
import timber.log.Timber
import javax.inject.Inject

/** [mediaPlace] is set for a message without text: its place among them from the last one, 0 if not known */
private data class ParsedEmojiReaction(
    val emoji: String,
    val originalMessage: String,
    val isRemoval: Boolean = false,
    val mediaPlace: Int? = null
)

class EmojiReactionRepositoryImpl @Inject constructor(
    private val context: Context,
    private val db: AppDatabase,
    private val moshi: Moshi,
) : EmojiReactionRepository {
    private val messageDao = db.messageDao()
    private val reactionDao = db.emojiReactionDao()

    // We use an ordered map to make sure we can test tapback regexes before generic ones
    private val reactionPatterns: LinkedHashMap<Regex, (MatchResult) -> ParsedEmojiReaction?> = linkedMapOf(
        ReactionText.ADDED to { match -> ParsedEmojiReaction(match.groupValues[1], match.groupValues[2]) },
        ReactionText.ADDED_TO_MEDIA to { match -> parseReactionToMedia(match, isRemoval = false) }
    )
    private val removalPatterns: LinkedHashMap<Regex, (MatchResult) -> ParsedEmojiReaction?> = linkedMapOf(
        ReactionText.REMOVED to { match ->
            ParsedEmojiReaction(match.groupValues[1], match.groupValues[2], isRemoval = true)
        },
        ReactionText.REMOVED_FROM_MEDIA to { match -> parseReactionToMedia(match, isRemoval = true) }
    )

    init {
        val assetEntries = loadEmojiPatternEntriesFromAssets()
        assetEntries.forEach { (localeTag, strings) ->
            try {
                addPatternsForLocaleStrings(localeTag, strings, reactionPatterns, removalPatterns)
            } catch (e: Exception) {
                Timber.w(e, "Failed to load asset patterns for locale: $localeTag")
            }
        }
        note { "Loaded emoji reaction patterns for locales: ${assetEntries.map { it.first }}" }
    }

    private fun parseReactionToMedia(match: MatchResult, isRemoval: Boolean): ParsedEmojiReaction {
        val (emoji, marks, name) = match.destructured
        return ParsedEmojiReaction(emoji, name, isRemoval, mediaPlace = marks.length - 1)
    }

    private fun addPatternsForLocaleStrings(
        localeTag: String,
        strings: EmojiPatternStrings,
        reactionPatterns: LinkedHashMap<Regex, (MatchResult) -> ParsedEmojiReaction?>,
        removalPatterns: LinkedHashMap<Regex, (MatchResult) -> ParsedEmojiReaction?>
    ) {
        // iOS tapbacks (important to add these before generic emoji patterns as the regexes may overlap)
        listOf(
            Triple("❤️", strings.iosHeartAdded, strings.iosHeartRemoved),
            Triple("👍", strings.iosLikeAdded, strings.iosLikeRemoved),
            Triple("👎", strings.iosDislikeAdded, strings.iosDislikeRemoved),
            Triple("😂", strings.iosLaughAdded, strings.iosLaughRemoved),
            Triple("‼️", strings.iosExclamationAdded, strings.iosExclamationRemoved),
            Triple("❓", strings.iosQuestionMarkAdded, strings.iosQuestionMarkRemoved)
        ).forEach { (emoji, added, removed) ->
            added?.let {
                reactionPatterns[Regex(it)] =
                    { match -> ParsedEmojiReaction(emoji, match.groupValues[1]) }
            }
            removed?.let {
                removalPatterns[Regex(it)] =
                    { match -> ParsedEmojiReaction(emoji, match.groupValues[1], isRemoval = true) }
            }
        }

        // Generic iOS emoji patterns
        strings.iosGenericAdded?.let { pattern ->
            reactionPatterns[Regex(pattern)] = { match ->
                if (match.groupValues.getOrNull(1) == "with a sticker") null // TODO: localize "with a sticker"
                else ParsedEmojiReaction(match.groupValues[1], match.groupValues[2])
            }
        }
        strings.iosGenericRemoved?.let { pattern ->
            removalPatterns[Regex(pattern)] = { match ->
                ParsedEmojiReaction(match.groupValues[1], match.groupValues[2], isRemoval = true)
            }
        }

        note { "Loaded emoji regex patterns for $localeTag from assets" }
    }

    private fun loadEmojiPatternEntriesFromAssets(): List<Pair<String, EmojiPatternStrings>> {
        val dir = "emojis"
        val files = context.assets.list(dir) ?: emptyArray()
        return files.filter { it.endsWith(".json", ignoreCase = true) }
            .mapNotNull { filename ->
                val localeTag = filename.removeSuffix(".json")
                try {
                    val json = context.assets.open("$dir/$filename")
                        .bufferedReader().use {
                            it.readText()
                        }
                    val data = parseEmojiPatternsJson(json)
                    localeTag to data
                } catch (e: Exception) {
                    Timber.w(e, "Failed parsing emoji patterns asset of locale $localeTag")
                    null
                }
            }
    }

    private fun parseEmojiPatternsJson(json: String): EmojiPatternStrings {
        val adapter = moshi.adapter(EmojiPatternStrings::class.java)
        return requireNotNull(adapter.fromJson(json)) { "Invalid emoji patterns JSON" }
    }

    private fun parseEmojiReaction(body: String): ParsedEmojiReaction? {
        val removal = parseRemoval(body)
        if (removal != null) return removal

        for ((pattern, parser) in reactionPatterns) {
            val match = pattern.find(body) ?: continue
            val result = parser(match) ?: continue

            note { "Reaction found" }
            return result
        }

        return null
    }

    private fun parseRemoval(body: String): ParsedEmojiReaction? {
        for ((pattern, parser) in removalPatterns) {
            val match = pattern.find(body) ?: continue
            val result = parser(match) ?: continue

            note { "Removal found" }
            return result
        }

        return null
    }

    private fun parseTruncatedMessages(originalMessageText: String): Regex {
        val reactionText = originalMessageText.trim()

        val delimiter = "\u2026"
        val index = reactionText.lastIndexOf(delimiter)
        val regexPattern = if (index == -1) {
            Regex.escape(reactionText)
        } else {
            val before = reactionText.take(index)
            Regex.escape(before) + ".*"
        }
        return Regex("^$regexPattern$", RegexOption.DOT_MATCHES_ALL)
    }

    override fun applyReaction(message: Message, target: Message?) {
        applyReaction(message) { original ->
            target ?: findTargetMessage(getMessagesNewestFirst(message.threadId), original, message)
        }
    }

    /** Whether [message] reads as a reaction, which [findTarget] gives the message of */
    private fun applyReaction(message: Message, findTarget: (ParsedEmojiReaction) -> Message?): Boolean {
        if (message.isFailedMessage()) return false
        val reaction = parseEmojiReaction(message.getText(false)) ?: return false
        saveEmojiReaction(message, reaction, findTarget(reaction))
        return true
    }

    private fun getMessagesNewestFirst(threadId: Long): List<Message> =
        messageDao.getMessagesNewestFirst(threadId).map(MessageWithRelations::toModel)

    /** The message of [messages], newest first, that [reaction], read as [parsed], is about */
    private fun findTargetMessage(messages: List<Message>, parsed: ParsedEmojiReaction, reaction: Message): Message? {
        val match = when (val place = parsed.mediaPlace) {
            null -> findQuotedMessage(messages, parsed.originalMessage, reaction)
            else -> messages.filter { message -> message.date <= reaction.date && message.isOnlyMedia() }
                .getOrNull(place - 1)
        }
        if (match != null) {
            note { "Found match for reaction target: message ID ${match.id}" }
            return match
        }

        Timber.w("No target message found for a reaction")
        return null
    }

    /** The last message before [reaction] with the text it quotes */
    private fun findQuotedMessage(messages: List<Message>, originalMessageText: String, reaction: Message): Message? {
        val originalMessageRegex = parseTruncatedMessages(originalMessageText)
        val matches = messages.filter { message ->
            originalMessageRegex.matches(message.getText(false).trim())
        }
        return matches.find { message -> message.date <= reaction.date } ?: matches.firstOrNull()
    }

    private fun markEmojiReaction(reactionMessage: Message) {
        reactionMessage.isEmojiReaction = true
        messageDao.setEmojiReaction(reactionMessage.id, true)
    }

    private val Message.sender get() = if (isMe()) "" else address

    private fun removeEmojiReaction(
        reactionMessage: Message,
        reaction: ParsedEmojiReaction,
        targetMessage: Message?,
    ) {
        if (targetMessage == null) {
            Timber.w("Cannot remove emoji reaction: no target message found")
            return
        }

        val existingReaction = reactionDao.getReactionsTo(targetMessage.id).find { candidate ->
            candidate.senderAddress == reactionMessage.sender && candidate.emoji == reaction.emoji
        }

        if (existingReaction != null) {
            reactionDao.delete(listOf(existingReaction.id))
            note { "Removed emoji reaction to message ${targetMessage.id}" }
        } else {
            Timber.w("No existing emoji reaction found to remove from message ${targetMessage.id}")
        }

        markEmojiReaction(reactionMessage)
    }

    private fun saveEmojiReaction(
        reactionMessage: Message,
        parsedReaction: ParsedEmojiReaction,
        targetMessage: Message?,
    ) = db.runInTransaction {
        reactionDao.deleteSentAs(reactionMessage.id)

        if (parsedReaction.isRemoval) {
            removeEmojiReaction(reactionMessage, parsedReaction, targetMessage)
            return@runInTransaction
        }

        // Overwrite any previous reaction from this sender for this target
        val priorFromSender = targetMessage
            ?.let { reactionDao.getReactionsTo(it.id) }
            ?.filter { it.senderAddress == reactionMessage.sender }
            .orEmpty()

        val reaction = EmojiReaction(
            reactionMessageId = reactionMessage.id,
            targetMessageId = targetMessage?.id,
            senderAddress = reactionMessage.sender,
            emoji = parsedReaction.emoji,
            originalMessageText = parsedReaction.originalMessage,
            threadId = reactionMessage.threadId
        )
        reactionDao.insert(reaction)

        if (targetMessage != null) {
            markEmojiReaction(reactionMessage)
            reactionDao.delete(priorFromSender.map { it.id })

            note { "Saved emoji reaction to message ${targetMessage.id}" }
        } else {
            Timber.w("No target message, cannot save emoji reaction")
        }
    }

    override fun deleteAndReparseAllEmojiReactions(onProgress: (SyncRepository.SyncProgress) -> Unit) {
        val startTime = System.currentTimeMillis()

        reactionDao.deleteAll()
        messageDao.clearEmojiReactionFlags()

        val max = messageDao.countReactionCandidates()
        var progress = 0

        // A reaction only ever points at a message of its own conversation, so the messages are read
        // one conversation at a time rather than all at once
        messageDao.getReactionCandidateThreadIds().forEach { threadId ->
            applyReactions(threadId) {
                progress++
                // Update the progress every 25 messages, and then at completion
                // that way we don't spam the UI
                if (progress % 25 == 0 || progress == max) {
                    onProgress(
                        SyncRepository.SyncProgress.ParsingEmojis(
                            max = max,
                            progress = progress,
                            indeterminate = false
                        )
                    )
                }
            }
        }

        val endTime = System.currentTimeMillis()
        note { "Deleted and reparsed all emoji reactions in ${endTime - startTime}ms" }
    }

    override fun reparseEmojiReactions(threadId: Long) = db.runInTransaction {
        val known = reactionDao.getIn(threadId).associate { it.reactionMessageId to it.targetMessageId }
        reactionDao.deleteIn(threadId)
        messageDao.clearEmojiReactionFlags(threadId)
        applyReactions(threadId, known)
    }

    /**
     * Applies the reactions of a conversation in the order they came, [onApplied] called after each.
     * [known] gives the messages some of them are about, which their text alone may not tell apart.
     */
    private fun applyReactions(threadId: Long, known: Map<Long, Long?> = emptyMap(), onApplied: () -> Unit = {}) {
        // The messages a reaction can point at, read once the conversation turns out to have one
        val targets by lazy { getMessagesNewestFirst(threadId) }

        messageDao.getReactionCandidates(threadId).map(MessageWithRelations::toModel).forEach { message ->
            val applied = applyReaction(message) { original ->
                known[message.id]?.let { id -> targets.find { it.id == id } }
                    ?: findTargetMessage(targets, original, message)
            }
            if (applied) onApplied()
        }
    }

}
