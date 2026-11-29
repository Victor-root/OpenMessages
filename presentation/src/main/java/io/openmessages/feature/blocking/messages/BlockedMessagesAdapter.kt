/*
 * Copyright (C) 2019 Moez Bhatti <moez.bhatti@gmail.com>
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
package io.openmessages.feature.blocking.messages

import android.content.Context
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import io.openmessages.R
import io.openmessages.common.base.BindingViewHolder
import io.openmessages.common.base.BlockAdapter
import io.openmessages.common.util.Colors
import io.openmessages.common.util.DateFormatter
import io.openmessages.common.util.extensions.looksLike
import io.openmessages.common.util.extensions.resolveThemeColor
import io.openmessages.databinding.BlockedListItemBinding
import io.openmessages.model.Conversation
import io.openmessages.util.DisplayNames
import io.openmessages.util.Preferences
import io.reactivex.rxjava3.subjects.PublishSubject
import javax.inject.Inject

class BlockedMessagesAdapter @Inject constructor(
    private val displayNames: DisplayNames,
    private val context: Context,
    private val dateFormatter: DateFormatter,
    private val colors: Colors
) : BlockAdapter<Conversation, BindingViewHolder<BlockedListItemBinding>>(context) {

    override val selectedTint: Int get() = ColorUtils.setAlphaComponent(colors.theme().theme, 0x29)

    val clicks: PublishSubject<Long> = PublishSubject.create()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BindingViewHolder<BlockedListItemBinding> {
        val binding = BlockedListItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)

        if (viewType == 0) {
            binding.title.setTypeface(binding.title.typeface, Typeface.BOLD)
            binding.date.setTypeface(binding.date.typeface, Typeface.BOLD)
            binding.date.setTextColor(binding.root.context.resolveThemeColor(android.R.attr.textColorPrimary))
        }

        return BindingViewHolder(binding).apply {
            binding.root.setOnClickListener {
                val conversation = getItemOrNull(bindingAdapterPosition) ?: return@setOnClickListener
                when (toggleSelection(conversation.id, false)) {
                    true -> binding.root.isActivated = isSelected(conversation.id)
                    false -> clicks.onNext(conversation.id)
                }
            }
            binding.root.setOnLongClickListener {
                val conversation = getItemOrNull(bindingAdapterPosition) ?: return@setOnLongClickListener true
                toggleSelection(conversation.id)
                binding.root.isActivated = isSelected(conversation.id)
                true
            }
        }
    }

    override fun onBindViewHolder(holder: BindingViewHolder<BlockedListItemBinding>, position: Int) {
        val conversation = getItem(position)
        val binding = holder.binding

        joinBlock(holder, position)
        holder.itemView.isActivated = isSelected(conversation.id)

        binding.avatars.recipients = conversation.recipients
        binding.title.collapseEnabled = conversation.recipients.size > 1
        binding.title.text = displayNames.of(conversation)
        binding.date.text = dateFormatter.getConversationTimestamp(conversation.date)

        binding.blocker.text = when (conversation.blockingClient) {
            Preferences.BLOCKING_MANAGER_CC -> context.getString(R.string.blocking_manager_call_control_title)
            Preferences.BLOCKING_MANAGER_SIA -> context.getString(R.string.blocking_manager_sia_title)
            else -> null
        }

        binding.reason.text = conversation.blockReason
        binding.blocker.isVisible = binding.blocker.text.isNotEmpty()
        binding.reason.isVisible = binding.blocker.text.isNotEmpty()
    }

    override fun getItemViewType(position: Int): Int {
        return if (getItem(position).unread) 0 else 1
    }

    override fun getItemId(position: Int): Long = getItemOrNull(position)?.id ?: -1

    override fun areItemsTheSame(old: Conversation, new: Conversation) = old.id == new.id

    override fun areContentsTheSame(old: Conversation, new: Conversation) = old.looksLike(new)

}
