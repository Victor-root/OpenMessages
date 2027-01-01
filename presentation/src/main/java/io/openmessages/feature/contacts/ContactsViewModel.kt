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
package io.openmessages.feature.contacts

import android.view.inputmethod.EditorInfo
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import io.openmessages.common.base.BaseViewModel
import io.openmessages.extensions.mapNotNull
import io.openmessages.extensions.removeAccents
import io.openmessages.feature.compose.editing.ComposeItem
import io.openmessages.feature.compose.editing.PhoneNumberAction
import io.openmessages.filter.ContactFilter
import io.openmessages.filter.ContactGroupFilter
import io.openmessages.interactor.SetDefaultPhoneNumber
import io.openmessages.model.Contact
import io.openmessages.model.ContactGroup
import io.openmessages.model.Conversation
import io.openmessages.model.Recipient
import io.openmessages.repository.ContactRepository
import io.openmessages.repository.ConversationRepository
import io.openmessages.util.PhoneNumberUtils
import io.openmessages.util.note
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.kotlin.Observables
import io.reactivex.rxjava3.schedulers.Schedulers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.rx3.awaitFirst
import javax.inject.Inject

class ContactsViewModel @Inject constructor(
    sharing: Boolean,
    serializedChips: HashMap<String, String?>,
    private val contactFilter: ContactFilter,
    private val contactGroupFilter: ContactGroupFilter,
    private val contactsRepo: ContactRepository,
    private val conversationRepo: ConversationRepository,
    private val phoneNumberUtils: PhoneNumberUtils,
    private val setDefaultPhoneNumber: SetDefaultPhoneNumber
) : BaseViewModel<ContactsContract, ContactsState>(ContactsState()) {

    private val contactGroups: Observable<List<ContactGroup>> by lazy {
        contactsRepo.getUnmanagedContactGroups().doOnNext { note { "picker: ${it.size} contact groups" } }
    }
    private val contacts: Observable<List<Contact>> by lazy {
        contactsRepo.getUnmanagedContacts().doOnNext { note { "picker: ${it.size} contacts" } }
    }
    private val recents: Observable<List<Conversation>> by lazy {
        if (sharing) conversationRepo.getUnmanagedConversations().doOnNext { note { "picker: ${it.size} recents" } }
        else Observable.just(listOf())
    }
    private val starredContacts: Observable<List<Contact>> by lazy {
        contactsRepo.getUnmanagedContacts(true).doOnNext { note { "picker: ${it.size} starred contacts" } }
    }

    private val selectedChips = Observable.just(serializedChips)
            .observeOn(Schedulers.io())
            .map { hashmap ->
                hashmap.map { (address, lookupKey) ->
                    Recipient(address = address).apply { contact = lookupKey?.let(contactsRepo::getUnmanagedContact) }
                }
            }

    private var shouldOpenKeyboard: Boolean = true

    override fun bindView(view: ContactsContract) {
        super.bindView(view)

        if (shouldOpenKeyboard) {
            view.openKeyboard()
            shouldOpenKeyboard = false
        }

        // Update the state's query, so we know if we should show the cancel button
        view.queryChangedIntent
                .autoDispose(view.scope())
                .subscribe { query -> newState { copy(query = query.toString()) } }

        // Clear the query
        view.queryClearedIntent
                .autoDispose(view.scope())
                .subscribe { view.clearQuery() }

        // Update the list of contact suggestions based on the query input. With many contacts this takes
        // longer than a key press, so it is done off the main thread, and dropped for the next query.
        Observables
                .combineLatest(
                        view.queryChangedIntent.map { query -> query.toString() },
                        Observables.combineLatest(
                                recents, starredContacts, contactGroups, contacts, selectedChips, ::Suggestions)
                )
                .switchMap { (query, suggestions) ->
                    Observable.fromCallable { query to suggestions.matching(query) }
                            .subscribeOn(Schedulers.computation())
                }
                .autoDispose(view.scope())
                .subscribe { (query, items) -> newState { copy(composeItems = items, composeItemsQuery = query) } }

        // Listen for ComposeItems being selected, and then send them off to the number picker dialog in case
        // the user needs to select a phone number
        view.queryEditorActionIntent
                .filter { actionId -> actionId == EditorInfo.IME_ACTION_DONE }
                // The suggestions may still be those of the text before the last key
                .switchMapMaybe { state.filter { state -> state.composeItemsQuery == state.query }.firstElement() }
                .mapNotNull { state ->
                    state.composeItems.firstOrNull() ?: run {
                        note { "picker: done on the keyboard with nothing to pick" }
                        null
                    }
                }
                .mergeWith(view.composeItemPressedIntent)
                .map { composeItem -> composeItem to false }
                .mergeWith(view.composeItemLongPressedIntent.map { composeItem -> composeItem to true })
                .observeOn(Schedulers.io())
                .map { (composeItem, force) ->
                    // A conversation already says which number it is with
                    if (composeItem is ComposeItem.Recent && !force) {
                        return@map HashMap(composeItem.value.recipients.associate { recipient ->
                            recipient.address to recipient.contact?.lookupKey
                        })
                    }

                    HashMap(composeItem.getContacts().associate { contact ->
                        if (contact.numbers.size == 1 || contact.getDefaultNumber() != null && !force) {
                            val address = contact.getDefaultNumber()?.address ?: contact.numbers[0].address
                            address to contact.lookupKey
                        } else {
                            runBlocking {
                                note { "picker: asking which of ${contact.numbers.size} numbers" }
                                newState { copy(selectedContact = contact) }
                                val action = view.phoneNumberActionIntent.awaitFirst()
                                newState { copy(selectedContact = null) }
                                val numberId = view.phoneNumberSelectedIntent.awaitFirst().value
                                val number = contact.numbers.find { number -> number.id == numberId }

                                note { "picker: number choice $action, number found=${number != null}" }

                                if (action == PhoneNumberAction.CANCEL || number == null) {
                                    return@runBlocking null
                                }

                                if (action == PhoneNumberAction.ALWAYS) {
                                    val params = SetDefaultPhoneNumber.Params(contact.lookupKey, number.id)
                                    setDefaultPhoneNumber.execute(params)
                                }

                                number.address to contact.lookupKey
                            } ?: return@map hashMapOf<String, String?>()
                        }
                    })
                }
                .filter { result ->
                    result.isNotEmpty().also { if (!it) note { "picker: nothing added from the entry picked" } }
                }
                .observeOn(AndroidSchedulers.mainThread())
                .autoDispose(view.scope())
                .subscribe { result -> view.finish(result) }
    }

    /** All that can be suggested, and the recipients there are already, who are left out */
    private class Suggestions(
        val recents: List<Conversation>,
        val starredContacts: List<Contact>,
        val contactGroups: List<ContactGroup>,
        val contacts: List<Contact>,
        val selectedChips: List<Recipient>
    )

    private fun Suggestions.matching(query: String): List<ComposeItem> {
        val composeItems = mutableListOf<ComposeItem>()
        if (query.isBlank()) {
            composeItems += recents
                    .filter { conversation ->
                        conversation.recipients.any { recipient ->
                            selectedChips.none { chip ->
                                if (recipient.contact == null) {
                                    chip.address == recipient.address
                                } else {
                                    chip.contact?.lookupKey == recipient.contact?.lookupKey
                                }
                            }
                        }
                    }
                    .map(ComposeItem::Recent)

            composeItems += starredContacts
                    .filter { contact -> selectedChips.none { it.contact?.lookupKey == contact.lookupKey } }
                    .map(ComposeItem::Starred)

            composeItems += contactGroups
                    .filter { group ->
                        group.contacts.any { contact ->
                            selectedChips.none { chip -> chip.contact?.lookupKey == contact.lookupKey }
                        }
                    }
                    .map(ComposeItem::Group)

            composeItems += contacts
                    .filter { contact -> selectedChips.none { it.contact?.lookupKey == contact.lookupKey } }
                    .map(ComposeItem::Person)
        } else {
            // If the entry is a valid destination, allow it as a recipient
            if (phoneNumberUtils.isPossibleNumber(query)) {
                val newAddress = phoneNumberUtils.formatNumber(query)
                val newContact = Contact.forAddress(newAddress)
                composeItems += ComposeItem.New(newContact)
            }

            // Strip the accents from the query. This can be an expensive operation, so
            // cache the result instead of doing it for each contact
            val normalizedQuery = query.removeAccents()
            composeItems += starredContacts
                    .asSequence()
                    .filter { contact -> selectedChips.none { it.contact?.lookupKey == contact.lookupKey } }
                    .filter { contact -> contactFilter.filter(contact, normalizedQuery) }
                    .map(ComposeItem::Starred)

            composeItems += contactGroups
                    .asSequence()
                    .filter { group ->
                        group.contacts.any { contact ->
                            selectedChips.none { chip -> chip.contact?.lookupKey == contact.lookupKey }
                        }
                    }
                    .filter { group -> contactGroupFilter.filter(group, normalizedQuery) }
                    .map(ComposeItem::Group)

            composeItems += contacts
                    .asSequence()
                    .filter { contact -> selectedChips.none { it.contact?.lookupKey == contact.lookupKey } }
                    .filter { contact -> contactFilter.filter(contact, normalizedQuery) }
                    .map(ComposeItem::Person)
        }

        return composeItems
    }

}
