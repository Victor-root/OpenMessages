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
package io.openmessages.common.util

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import io.openmessages.common.util.extensions.forConversation
import io.openmessages.common.util.extensions.getThemedIcon
import io.openmessages.common.util.extensions.toPerson
import io.openmessages.feature.compose.ComposeActivity
import io.openmessages.model.Conversation
import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.MessageRepository
import io.openmessages.util.DisplayNames
import me.leolin.shortcutbadger.ShortcutBadger
import timber.log.Timber
import javax.inject.Inject

class ShortcutManagerImpl @Inject constructor(
    private val displayNames: DisplayNames,
    private val context: Context,
    private val conversationRepo: ConversationRepository,
    private val messageRepo: MessageRepository,
    private val colors: Colors
) : io.openmessages.manager.ShortcutManager {

    companion object {
        /** Puts a conversation among the share targets, declared in res/xml/shortcuts.xml */
        private const val SHARE_TARGET_CATEGORY = "io.openmessages.category.SHARE_TARGET"
    }

    override fun updateBadge() {
        val count = messageRepo.getUnreadCount().toInt()
        ShortcutBadger.applyCount(context, count)
    }

    /**
     * Replaces shortcuts with newly created ones of the top conversations. Respects rate limiting.
     */
    override fun updateShortcuts() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return

        val shortcutManager =
            context.getSystemService(Context.SHORTCUT_SERVICE) as ShortcutManager
        if (shortcutManager.isRateLimitingActive) return

        val shortcuts: List<ShortcutInfoCompat> = conversationRepo.getTopConversations()
            .take(
                shortcutManager.maxShortcutCountPerActivity -
                        shortcutManager.manifestShortcuts.size
            )
            .map { conversation -> createShortcutForConversation(conversation) }

        ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
    }

    /**
     * Get the shortcut for a threadId. Will create it if it doesn't exist.
     */
    override fun getOrCreateShortcut(threadId: Long): ShortcutInfoCompat? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return null

        val conv = conversationRepo.getConversation(threadId)?.takeUnless { it.hidden } ?: return null
        val sc = createShortcutForConversation(conv)
        pushShortcut(sc, conv)

        return sc
    }

    /** From the system's memory too, which offers them as share targets and in its conversation settings */
    override fun removeShortcuts(threadIds: Collection<Long>) =
        ShortcutManagerCompat.removeLongLivedShortcuts(context, threadIds.map { threadId -> "$threadId" })

    private fun createShortcutForConversation(conversation: Conversation): ShortcutInfoCompat {
        Timber.v("creating shortcut for conversation ${conversation.id}")

        val icon = when {
            conversation.recipients.size == 1 -> {
                val recipient = conversation.recipients.first()
                recipient.getThemedIcon(
                    context,
                    colors.theme(recipient),
                    ShortcutManagerCompat.getIconMaxWidth(context),
                    ShortcutManagerCompat.getIconMaxHeight(context)
                )
            }

            else -> {
                conversation.getThemedIcon(
                    context,
                    colors,
                    ShortcutManagerCompat.getIconMaxWidth(context),
                    ShortcutManagerCompat.getIconMaxHeight(context)
                )
            }
        }

        val persons = conversation.recipients.map { it.toPerson(context, colors, displayNames) }.toTypedArray()

        val intent = Intent(context, ComposeActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .forConversation(conversation.id)
            .putExtra("fromShortcut", true)

        val sc = ShortcutInfoCompat.Builder(context, "${conversation.id}")
            .setShortLabel(displayNames.of(conversation))
            .setLongLabel(displayNames.of(conversation))
            .setIcon(icon)
            .setIntent(intent)
            .setPersons(persons)
            .setLongLived(true)
            .setCategories(setOf(SHARE_TARGET_CATEGORY))
            .build()

        return sc
    }

    /**
     * Pushes dynamic shortcut, removing old shortcut if space is needed.
     * Includes static shortcuts when calculating space,
     * unlike [ShortcutManagerCompat.pushDynamicShortcut]
     */
    @RequiresApi(25)
    private fun pushShortcut(shortcut: ShortcutInfoCompat, conversation: Conversation) {
        Timber.v("pushing shortcut for conversation ${conversation.id}")

        // pushDynamicShortcut excludes static shortcuts in total count, so we must check ourselves
        val shortcutManager = context.getSystemService(Context.SHORTCUT_SERVICE) as ShortcutManager
        val hasNoShortcut = shortcutManager.dynamicShortcuts.find {
            it.id == conversation.id.toString()
        } == null
        val maxShortcutsReached = shortcutManager.manifestShortcuts.size +
                shortcutManager.dynamicShortcuts.size >= shortcutManager.maxShortcutCountPerActivity

        if (
            Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q && hasNoShortcut && maxShortcutsReached
        ) {
            var rank = -1
            var lowestRankShortcut: String? = null
            for (sc in shortcutManager.dynamicShortcuts) {
                if (sc.rank > rank) {
                    lowestRankShortcut = sc.id
                    rank = sc.rank
                }
            }
            Timber.v("removing shortcut for conversation $lowestRankShortcut to make space")
            shortcutManager.removeDynamicShortcuts(listOf(lowestRankShortcut))
        }

        ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
    }
}