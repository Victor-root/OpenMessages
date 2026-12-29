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
package io.openmessages.feature.main

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.base.BaseAdapter
import io.openmessages.common.base.BindingViewHolder
import io.openmessages.common.util.Colors
import io.openmessages.common.util.DateFormatter
import io.openmessages.common.util.RowGroups
import io.openmessages.common.util.extensions.localiseSnippet
import io.openmessages.common.util.extensions.setVisible
import io.openmessages.extensions.removeAccents
import io.openmessages.model.SearchResult
import io.openmessages.databinding.SearchListItemBinding
import io.openmessages.util.DisplayNames
import javax.inject.Inject

class SearchAdapter @Inject constructor(
    private val displayNames: DisplayNames,
    colors: Colors,
    private val context: Context,
    private val dateFormatter: DateFormatter,
    private val navigator: Navigator
) : BaseAdapter<SearchResult, BindingViewHolder<SearchListItemBinding>>(), RowGroups.Adapter {

    private val highlightColor: Int by lazy { colors.theme().highlight }

    /** Conversations found by name come first, then those found in their messages */
    override val rowGroups = RowGroups(context)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BindingViewHolder<SearchListItemBinding> {
        val binding = SearchListItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return BindingViewHolder(binding).apply {
            itemView.setOnClickListener {
                val result = getItemOrNull(bindingAdapterPosition) ?: return@setOnClickListener
                navigator.showConversation(result.conversation.id, result.query.takeIf { result.messages > 0 })
            }
        }
    }

    override fun onBindViewHolder(holder: BindingViewHolder<SearchListItemBinding>, position: Int) {
        val result = getItem(position)

        holder.itemView.background = rowGroups.background(holder.itemView.context, position)

        // Found with and without accents alike. The match is placed on the name as it is written,
        // which a few letters (a ligature, ½) lengthen once stripped: those names stay unmarked.
        val query = result.query.removeAccents()
        val title = SpannableString(displayNames.of(result.conversation))
        val plainTitle = title.removeAccents()
        var index = if (query.isEmpty() || plainTitle.length != title.length) -1 else plainTitle.indexOf(query, ignoreCase = true)

        while (index >= 0) {
            title.setSpan(BackgroundColorSpan(highlightColor), index, index + query.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            index = plainTitle.indexOf(query, index + query.length, true)
        }
        holder.binding.title.text = title

        holder.binding.avatars.recipients = result.conversation.recipients

        when (result.messages == 0) {
            true -> {
                holder.binding.date.setVisible(true)
                holder.binding.date.text = dateFormatter.getConversationTimestamp(result.conversation.date)
                val snippet = context.localiseSnippet(result.conversation)
                holder.binding.snippet.text = when (result.conversation.me) {
                    true -> context.getString(R.string.main_sender_you, snippet)
                    false -> snippet
                }
            }

            false -> {
                holder.binding.date.setVisible(false)
                holder.binding.snippet.text = context.resources.getQuantityString(R.plurals.main_message_results, result.messages, result.messages)
            }
        }
    }

    override fun onBindViewHolder(
        holder: BindingViewHolder<SearchListItemBinding>,
        position: Int,
        payloads: MutableList<Any>
    ) {
        when (payloads.isNotEmpty() && payloads.all { payload -> payload == RowGroups.PAYLOAD }) {
            true -> holder.itemView.background = rowGroups.background(holder.itemView.context, position)
            false -> onBindViewHolder(holder, position)
        }
    }

    override fun onDatasetChanged(diff: DiffUtil.DiffResult) {
        rowGroups.update(data.map { result ->
            context.getString(when (result.messages) {
                0 -> R.string.search_group_conversations
                else -> R.string.main_message_results_title
            })
        }, diff, this)
    }

    override fun areItemsTheSame(old: SearchResult, new: SearchResult): Boolean {
        return old.conversation.id == new.conversation.id && old.messages > 0 == new.messages > 0
    }

    override fun areContentsTheSame(old: SearchResult, new: SearchResult): Boolean {
        return old.query == new.query && // Queries are the same
                old.conversation.id == new.conversation.id // Conversation id is the same
                && old.messages == new.messages // Result count is the same
    }
}
