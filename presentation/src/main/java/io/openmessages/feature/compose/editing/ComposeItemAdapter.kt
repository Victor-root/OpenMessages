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
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import io.openmessages.R
import io.openmessages.common.base.BaseAdapter
import io.openmessages.common.base.BindingViewHolder
import io.openmessages.common.util.RowGroups
import io.openmessages.extensions.associateByNotNull
import io.openmessages.extensions.removeAccents
import io.openmessages.model.Contact
import io.openmessages.model.ContactGroup
import io.openmessages.model.Conversation
import io.openmessages.model.PhoneNumber
import io.openmessages.model.Recipient
import io.openmessages.repository.ConversationRepository
import io.openmessages.databinding.ContactListItemBinding
import io.openmessages.databinding.ContactNumberListItemBinding
import io.openmessages.util.DisplayNames
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import java.text.Collator
import javax.inject.Inject

class ComposeItemAdapter @Inject constructor(
    private val context: Context,
    private val displayNames: DisplayNames,
    private val conversationRepo: ConversationRepository
) : BaseAdapter<ComposeItem, BindingViewHolder<ContactListItemBinding>>(), RowGroups.Adapter {

    /**
     * The rows' groups: what was just typed on its own, then the recent conversations, the starred
     * contacts and the contact groups, then a group per initial
     */
    override val rowGroups = RowGroups(context)

    val clicks: Subject<ComposeItem> = PublishSubject.create()
    val longClicks: Subject<ComposeItem> = PublishSubject.create()

    /** The numbers as they are shown, which takes long enough to work out to slow a scroll */
    private val shownNumbers = HashMap<String, String>()
    private val disposables = CompositeDisposable()
    private val letterCollator = Collator.getInstance().apply { strength = Collator.PRIMARY }

    var recipients: Map<String, Recipient> = mapOf()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BindingViewHolder<ContactListItemBinding> {
        val layoutInflater = LayoutInflater.from(parent.context)
        val binding = ContactListItemBinding.inflate(layoutInflater, parent, false)

        return BindingViewHolder(binding).apply {
            binding.root.setOnClickListener {
                val item = getItemOrNull(bindingAdapterPosition) ?: return@setOnClickListener
                clicks.onNext(item)
            }
            binding.root.setOnLongClickListener {
                val item = getItemOrNull(bindingAdapterPosition) ?: return@setOnLongClickListener true
                longClicks.onNext(item)
                true
            }
        }
    }

    override fun onBindViewHolder(holder: BindingViewHolder<ContactListItemBinding>, position: Int) {
        val binding = holder.binding
        holder.itemView.background = rowGroups.background(holder.itemView.context, position)
        when (val item = getItem(position)) {
            is ComposeItem.New -> bindNew(binding, item.value)
            is ComposeItem.Recent -> bindRecent(binding, item.value)
            is ComposeItem.Starred -> bindStarred(binding, item.value)
            is ComposeItem.Person -> bindPerson(binding, item.value)
            is ComposeItem.Group -> bindGroup(binding, item.value)
        }
    }

    override fun onBindViewHolder(
        holder: BindingViewHolder<ContactListItemBinding>,
        position: Int,
        payloads: MutableList<Any>
    ) {
        when (payloads.isNotEmpty() && payloads.all { payload -> payload == RowGroups.PAYLOAD }) {
            true -> holder.itemView.background = rowGroups.background(holder.itemView.context, position)
            false -> onBindViewHolder(holder, position)
        }
    }

    override fun onDatasetChanged(diff: DiffUtil.DiffResult) {
        rowGroups.update(data.map { item ->
            when (item) {
                // What was typed stands alone, under no heading
                is ComposeItem.New -> ""
                is ComposeItem.Recent -> context.getString(R.string.contacts_group_recent)
                is ComposeItem.Starred -> context.getString(R.string.contacts_group_starred)
                is ComposeItem.Group -> context.getString(R.string.contacts_group_groups)
                is ComposeItem.Person -> initialOf(item.value)
            }
        }, diff, this)
    }

    /**
     * The letter [contact] is listed under: its name's first letter, or #. Its accent is left out
     * where the phone's language sorts it with the plain letter, as É in French but not Å in Swedish.
     */
    private fun initialOf(contact: Contact): String {
        val letter = contact.name.firstOrNull()?.takeIf(Char::isLetter)?.uppercase() ?: return "#"
        if (letter.single() in 'A'..'Z') return letter
        return letter.removeAccents().takeIf { plain -> letterCollator.compare(plain, letter) == 0 } ?: letter
    }

    /** The position each initial's group starts at, in list order */
    fun initials(): Map<String, Int> = buildMap {
        data.forEachIndexed { index, item ->
            if (item is ComposeItem.Person) rowGroups.groupLabel(index)?.let { initial -> getOrPut(initial) { index } }
        }
    }

    private fun bindNew(binding: ContactListItemBinding, contact: Contact) {
        binding.avatar.recipients = listOf(createRecipient(contact))

        binding.title.text = contact.numbers.joinToString { displayNames.number(it.address) }

        binding.subtitle.isVisible = false

        binding.numbers.isVisible = false
    }

    private fun bindRecent(binding: ContactListItemBinding, conversation: Conversation) {
        binding.avatar.recipients = conversation.recipients

        binding.title.text = displayNames.of(conversation)

        binding.subtitle.isVisible = conversation.recipients.size > 1 && conversation.name.isBlank()
        binding.subtitle.text = conversation.recipients.joinToString(", ") { recipient ->
            recipient.contact?.name ?: recipient.address
        }
        binding.subtitle.collapseEnabled = conversation.recipients.size > 1

        bindNumbers(binding, conversation.recipients.singleOrNull()?.contact?.numbers.orEmpty())
    }

    private fun bindStarred(binding: ContactListItemBinding, contact: Contact) {
        binding.avatar.recipients = listOf(createRecipient(contact))

        binding.title.text = contact.name

        binding.subtitle.isVisible = false

        bindNumbers(binding, contact.numbers)
    }

    private fun bindGroup(binding: ContactListItemBinding, group: ContactGroup) {
        binding.avatar.recipients = group.contacts.map(::createRecipient)

        binding.title.text = group.title

        binding.subtitle.isVisible = true
        binding.subtitle.text = group.contacts.joinToString(", ") { it.name }
        binding.subtitle.collapseEnabled = group.contacts.size > 1

        binding.numbers.isVisible = false
    }

    private fun bindPerson(binding: ContactListItemBinding, contact: Contact) {
        binding.avatar.recipients = listOf(createRecipient(contact))

        binding.title.text = contact.name

        binding.subtitle.isVisible = false

        bindNumbers(binding, contact.numbers)
    }

    /** Shows each of [numbers] on a line, in the lines the row already has as far as they go */
    private fun bindNumbers(binding: ContactListItemBinding, numbers: List<PhoneNumber>) {
        binding.numbers.isVisible = numbers.isNotEmpty()
        numbers.forEachIndexed { index, number ->
            val line = binding.numbers.getChildAt(index)?.let(ContactNumberListItemBinding::bind)
                ?: ContactNumberListItemBinding.inflate(LayoutInflater.from(binding.root.context), binding.numbers, true)
            line.root.isVisible = true
            line.type.text = number.type
            line.address.text = shownNumbers.getOrPut(number.address) { displayNames.number(number.address) }
        }
        for (index in numbers.size until binding.numbers.childCount) binding.numbers.getChildAt(index).isVisible = false
    }

    private fun createRecipient(contact: Contact): Recipient {
        return recipients[contact.lookupKey]
            ?: Recipient(address = contact.numbers.firstOrNull()?.address ?: "").apply { this.contact = contact }
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        disposables += conversationRepo.getUnmanagedRecipients()
                .map { recipients -> recipients.associateByNotNull { recipient -> recipient.contact?.lookupKey } }
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe { recipients -> this@ComposeItemAdapter.recipients = recipients }
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        disposables.clear()
    }

    override fun areItemsTheSame(old: ComposeItem, new: ComposeItem): Boolean {
        // Most pairs by far, compared without making lists of them
        if (old is ComposeItem.Person && new is ComposeItem.Person) return old.value.lookupKey == new.value.lookupKey
        // A starred contact also has its row among the others
        if (old::class != new::class) return false

        val oldIds = old.getContacts().map { contact -> contact.lookupKey }
        val newIds = new.getContacts().map { contact -> contact.lookupKey }
        return oldIds == newIds
    }

    override fun areContentsTheSame(old: ComposeItem, new: ComposeItem): Boolean {
        // A search only picks from what was read, which is read anew when anything in it changes
        return old.value === new.value
    }

}
