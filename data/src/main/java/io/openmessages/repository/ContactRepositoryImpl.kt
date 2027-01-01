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

import android.content.Context
import android.net.Uri
import android.provider.BaseColumns
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import io.openmessages.database.AppDatabase
import io.openmessages.database.ContactGroupWithContacts
import io.openmessages.database.ContactWithNumbers
import io.openmessages.model.Contact
import io.openmessages.model.ContactGroup
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Observable
import java.text.Collator
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContactRepositoryImpl @Inject constructor(
    private val context: Context,
    db: AppDatabase,
    private val prefs: Preferences
) : ContactRepository {

    private val dao = db.contactDao()

    override fun getContacts(): List<Contact> {
        return dao.getAll().map(ContactWithNumbers::toModel)
    }

    override fun observeContacts(): Observable<List<Contact>> {
        return dao.observeAll()
                .toObservable()
                .map { contacts -> contacts.map(ContactWithNumbers::toModel) }
    }

    override fun getUnmanagedContact(lookupKey: String): Contact? {
        return dao.get(lookupKey)?.toModel()
    }

    override fun getUnmanagedAllContacts(): List<Contact> {
        return dao.getAll().map(ContactWithNumbers::toModel)
    }

    override fun getUnmanagedContacts(starred: Boolean): Observable<List<Contact>> {
        val mobileOnly = prefs.mobileOnly.get()
        val mobileLabel by lazy { Phone.getTypeLabel(context.resources, Phone.TYPE_MOBILE, "Mobile").toString() }

        return (if (starred) dao.observeStarred() else dao.observeAll())
                .toObservable()
                .map { contacts -> contacts.map(ContactWithNumbers::toModel) }
                .map { contacts ->
                    if (mobileOnly) {
                        // A work mobile is a mobile too
                        contacts
                                .onEach { contact ->
                                    contact.numbers = contact.numbers
                                            .filter { number -> number.type.contains(mobileLabel, ignoreCase = true) }
                                }
                                .filter { contact -> contact.numbers.isNotEmpty() }
                                .also { kept ->
                                    note { "only mobile numbers: ${kept.size} of ${contacts.size} contacts have one" }
                                }
                    } else {
                        contacts
                    }
                }
                .map { contacts ->
                    contacts.sortedWith(
                        // Names that start with a letter first, in the order the phone's language gives them
                        compareBy<Contact> { contact -> contact.name.firstOrNull()?.isLetter() != true }
                                .thenBy(Collator.getInstance()) { contact -> contact.name }
                    )
                }
    }

    override fun getUnmanagedContactGroups(): Observable<List<ContactGroup>> {
        return dao.observeGroupsWithContacts()
                .toObservable()
                .map { groups -> groups.map(ContactGroupWithContacts::toModel) }
    }

    override fun setDefaultPhoneNumber(lookupKey: String, phoneNumberId: Long) {
        note { "default number of a contact set to number row $phoneNumberId" }
        dao.setDefaultNumber(lookupKey, phoneNumberId)
    }

    override fun isContact(address: String): Boolean {
        // A message without a sender has no number to look for
        if (address.isBlank()) return false

        val uri = if (address.contains('@')) Email.CONTENT_FILTER_URI
        else ContactsContract.PhoneLookup.CONTENT_FILTER_URI

        return try {
            context.contentResolver.query(
                Uri.withAppendedPath(uri, Uri.encode(address)), arrayOf(BaseColumns._ID), null, null, null
            )?.use { cursor -> cursor.count > 0 }
        } catch (e: RuntimeException) {
            // The contacts are not open to the app, or can't be looked up
            Timber.w(e, "the contacts can't be read")
            null
        } ?: run {
            note { "the contacts gave no answer, the sender counts as unknown" }
            false
        }
    }

}
