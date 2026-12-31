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
package io.openmessages.feature.conversations

import android.content.res.ColorStateList
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.base.BaseActivity
import io.openmessages.common.util.ClipboardUtils
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.getColorCompat
import io.openmessages.common.util.extensions.makeToast
import io.openmessages.common.util.extensions.resolveThemeAttribute
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.widget.MenuCard
import io.openmessages.databinding.ConversationMenuBinding
import io.openmessages.databinding.ConversationRecipientListItemBinding
import io.openmessages.feature.settings.ThemePickerDialog
import io.openmessages.model.Conversation
import io.openmessages.util.DisplayNames
import io.openmessages.util.note
import javax.inject.Inject

/**
 * The card of a conversation's options, from its ⋮ or from its picture in a list: who is in it, then
 * what can be done with it. What only opens another screen is done here, and the rest is left to the
 * screen it opens from.
 */
class ConversationMenu @Inject constructor(
    private val colors: Colors,
    private val displayNames: DisplayNames,
    private val navigator: Navigator
) {

    /**
     * Shows the options of [conversation] from [anchor], in its [color], and gives [onPick] the menu
     * entry picked. [inList] adds what the conversation's own screen has elsewhere.
     */
    fun show(
        activity: BaseActivity, conversation: Conversation, color: Int, anchor: View, inList: Boolean, onPick: (Int) -> Unit
    ) {
        val menu = ConversationMenuBinding.inflate(activity.layoutInflater)
        val card = MenuCard(activity, menu.root)

        fun entry(row: TextView, name: String, action: () -> Unit) = row.setOnClickListener {
            note { "conversation menu: $name" }
            card.dismiss()
            action()
        }

        fun entry(row: TextView, itemId: Int, title: Int? = null, icon: Int? = null) {
            title?.let(row::setText)
            icon?.let { row.setCompoundDrawablesRelativeWithIntrinsicBounds(it, 0, 0, 0) }
            row.setOnClickListener {
                activity.noteMenuPick(itemId)
                card.dismiss()
                onPick(itemId)
            }
        }

        conversation.recipients.forEach { recipient ->
            val row = ConversationRecipientListItemBinding.inflate(activity.layoutInflater, menu.recipients, true)
            row.avatar.setRecipient(recipient)
            row.name.text = displayNames.of(recipient)
            row.address.text = displayNames.number(recipient.address)
            row.address.isVisible = recipient.contact != null
            row.add.isVisible = recipient.contact == null
            row.theme.setTint(colors.theme(recipient).theme)
            // A recipient the provider never numbered has no colour of its own to choose: the one
            // kept under no number is the app's
            row.theme.isVisible = recipient.id != 0L
            row.root.setBackgroundResource(activity.resolveThemeAttribute(android.R.attr.selectableItemBackground))
            row.root.setOnClickListener {
                card.dismiss()
                navigator.showContact(recipient)
            }
            row.root.setOnLongClickListener {
                card.dismiss()
                ClipboardUtils.copy(activity, recipient.address)
                activity.makeToast(R.string.info_copied_address)
                true
            }
            row.theme.setOnClickListener {
                note { "conversation menu: theme" }
                card.dismiss()
                // Opens on the conversation's colour as it stands, which may be an automatic one
                ThemePickerDialog.newInstance(recipient.id, color, preview = !inList)
                    .show(activity.supportFragmentManager, "theme_picker")
            }
        }

        // A sender can have a name in place of a number
        val number = conversation.recipients.singleOrNull()?.address
            ?.takeIf { address -> address.any(Char::isDigit) && address.none(Char::isLetter) }
        menu.call.isVisible = inList && number != null
        if (number != null) entry(menu.call, "call") { navigator.makePhoneCall(number) }

        menu.pin.isVisible = inList
        if (conversation.pinned) entry(menu.pin, R.id.unpin, R.string.main_menu_unpin) else entry(menu.pin, R.id.pin)

        entry(menu.media, "media") { navigator.showConversationMedia(conversation.id) }
        entry(menu.rename, R.id.rename)

        // A blocked conversation sends no notifications, and leaves the inbox for the blocked list.
        // A hidden one leaves every list, and all of them notify alike.
        val listed = !conversation.blocked && !conversation.hidden
        menu.notifications.isVisible = listed
        entry(menu.notifications, "notifications") { navigator.showNotificationSettings(conversation.id) }

        when (inList && conversation.unread) {
            true -> entry(menu.markUnread, R.id.read, R.string.main_menu_read, R.drawable.ic_drafts_black_24dp)
            false -> entry(menu.markUnread, R.id.unread)
        }

        menu.archive.isVisible = listed
        when (conversation.archived) {
            true -> entry(menu.archive, R.id.unarchive, R.string.info_unarchive)
            false -> entry(menu.archive, R.id.archive)
        }

        when (conversation.hidden) {
            true -> entry(menu.hide, R.id.unhide, R.string.hidden_unhide, R.drawable.ic_eye_24dp)
            false -> entry(menu.hide, R.id.hide)
        }

        entry(menu.block, R.id.block, if (conversation.blocked) R.string.info_unblock else null)
        entry(menu.delete, R.id.delete)

        val accent = ColorStateList.valueOf(colors.readableOnBackground(activity, color))
        listOf(menu.call, menu.pin, menu.media, menu.rename, menu.notifications, menu.markUnread, menu.archive, menu.hide, menu.block)
            .forEach { row -> TextViewCompat.setCompoundDrawableTintList(row, accent) }
        TextViewCompat.setCompoundDrawableTintList(menu.delete, ColorStateList.valueOf(activity.getColorCompat(R.color.destructive)))

        card.showFrom(anchor, centered = inList)
    }

}
