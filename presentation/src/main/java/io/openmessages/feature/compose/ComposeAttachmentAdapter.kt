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
package io.openmessages.feature.compose

import android.content.Context
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import io.openmessages.R
import io.openmessages.common.base.BaseAdapter
import io.openmessages.common.base.BaseViewHolder
import io.openmessages.common.util.extensions.getDisplayName
import io.openmessages.databinding.AttachmentContactListItemBinding
import io.openmessages.databinding.AttachmentFileListItemBinding
import io.openmessages.extensions.getName
import io.openmessages.feature.extensions.LoadBestIconIntoImageView
import io.openmessages.feature.extensions.loadBestIconIntoImageView
import io.openmessages.model.Attachment
import ezvcard.Ezvcard
import io.openmessages.util.note
import io.openmessages.util.noteFailure
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import javax.inject.Inject


class ComposeAttachmentAdapter @Inject constructor(
    private val context: Context
) : BaseAdapter<Attachment, BaseViewHolder>() {

    companion object {
        private const val VIEW_TYPE_FILE = 0
        private const val VIEW_TYPE_CONTACT = 1
    }

    val attachmentDeleted: Subject<Attachment> = PublishSubject.create()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BaseViewHolder {
        val inflater = LayoutInflater.from(parent.context)

        val view = if (viewType == VIEW_TYPE_CONTACT) {
            AttachmentContactListItemBinding.inflate(inflater, parent, false).root
        } else {
            AttachmentFileListItemBinding.inflate(inflater, parent, false).root
        }

        return BaseViewHolder(view).apply {
            view.setOnClickListener {
                val attachment = getItemOrNull(bindingAdapterPosition) ?: return@setOnClickListener
                attachmentDeleted.onNext(attachment)
            }
        }
    }

    override fun onBindViewHolder(holder: BaseViewHolder, position: Int) {
        val attachment = getItem(position)

        if (attachment.isVCard(context)) {
            val binding = AttachmentContactListItemBinding.bind(holder.itemView)
            try {
                val displayName = Ezvcard.parse(
                    String(attachment.getResourceBytes(context))
                ).first().getDisplayName() ?: ""
                binding.name.text = displayName
                binding.name.isVisible = displayName.isNotEmpty()
            } catch (e: Exception) {
                noteFailure(e) { "reading the contact card to attach" }
                // npe from Ezvcard first() call above can be thrown if resource bytes cannot
                // be retrieved from contact resource provider
                binding.vCardAvatar.setImageResource(android.R.drawable.ic_delete)
                binding.name.text = context.getString(R.string.attachment_missing)
                binding.name.isVisible = true
            }
            return
        }

        val binding = AttachmentFileListItemBinding.bind(holder.itemView)
        // set best image and text to use for icon
        when (attachment.uri.loadBestIconIntoImageView(context, binding.thumbnail)) {
            LoadBestIconIntoImageView.Missing -> {
                note { "attachment to send is missing, its file cannot be read" }
                binding.fileName.text = context.getString(R.string.attachment_missing)
                binding.fileName.visibility = View.VISIBLE
            }
            // A recording's own name means nothing, how long it lasts does
            LoadBestIconIntoImageView.DefaultAudioIcon -> {
                binding.fileName.text = attachment.getDuration(context)
                    ?.let { DateUtils.formatElapsedTime(it / 1000) }
                    ?: attachment.uri.getName(context)
                binding.fileName.visibility = View.VISIBLE
            }
            LoadBestIconIntoImageView.ActivityIcon,
            LoadBestIconIntoImageView.GenericIcon -> {
                // generic style icon used, also show name
                binding.fileName.text = attachment.uri.getName(context)
                binding.fileName.visibility = View.VISIBLE
            }
            else -> binding.fileName.visibility = View.GONE
        }
    }

    override fun getItemViewType(position: Int) = when (getItem(position).isVCard(context)) {
        true -> VIEW_TYPE_CONTACT
        else -> VIEW_TYPE_FILE
    }

}
