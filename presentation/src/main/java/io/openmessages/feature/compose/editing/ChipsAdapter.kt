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
package io.openmessages.feature.compose.editing

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import io.openmessages.common.base.BaseAdapter
import io.openmessages.common.base.BindingViewHolder
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.databinding.ContactChipBinding
import io.openmessages.model.Recipient
import io.openmessages.util.DisplayNames
import io.reactivex.rxjava3.subjects.PublishSubject
import javax.inject.Inject

class ChipsAdapter @Inject constructor(
    private val displayNames: DisplayNames
) : BaseAdapter<Recipient, BindingViewHolder<ContactChipBinding>>() {

    var view: RecyclerView? = null
    val chipDeleted: PublishSubject<Recipient> = PublishSubject.create()

    /** The colour of the names, that of the toolbar's title on the conversation's colour */
    var textColor: Int? = null
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BindingViewHolder<ContactChipBinding> {
        val binding = ContactChipBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return BindingViewHolder(binding).apply {
            binding.root.setOnClickListener {
                val chip = getItemOrNull(bindingAdapterPosition) ?: return@setOnClickListener
                showDetailedChip(binding.root.context, chip)
            }
        }
    }

    override fun onBindViewHolder(holder: BindingViewHolder<ContactChipBinding>, position: Int) {
        val recipient = getItem(position)

        // No avatar here: the chip mirrors an existing conversation's plain-text title (see
        // contact_chip.xml). The avatar still appears in the detailed chip popup when tapped.
        holder.binding.name.text = displayNames.of(recipient)
        textColor?.let(holder.binding.name::setTextColor)
    }

    /**
     * The [context] has to come from a view, because we're inflating a view that used themed attrs
     */
    private fun showDetailedChip(context: Context, recipient: Recipient) {
        val detailedChipView = DetailedChipView(context)
        detailedChipView.setRecipient(recipient)

        // Over the screen's content rather than beside it in the window's frame, where it was laid
        // out but never drawn
        val content = view?.rootView?.findViewById<ViewGroup>(android.R.id.content) ?: return

        val layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)

        layoutParams.topMargin = 24.dpToPx(context)
        layoutParams.marginStart = 56.dpToPx(context)

        content.addView(detailedChipView, layoutParams)
        detailedChipView.show()

        detailedChipView.setOnDeleteListener {
            chipDeleted.onNext(recipient)
            detailedChipView.hide()
        }
    }
}
