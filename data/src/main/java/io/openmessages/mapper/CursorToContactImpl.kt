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
package io.openmessages.mapper

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.DeletedContacts
import io.openmessages.manager.PermissionManager
import io.openmessages.model.Contact
import io.openmessages.model.PhoneNumber
import io.openmessages.util.note
import javax.inject.Inject

class CursorToContactImpl @Inject constructor(
    private val context: Context,
    private val permissionManager: PermissionManager
) : CursorToContact {

    companion object {
        val URI = Phone.CONTENT_URI!!
        val PROJECTION = arrayOf(
                Phone._ID,
                Phone.LOOKUP_KEY,
                Phone.ACCOUNT_TYPE_AND_DATA_SET,
                Phone.NUMBER,
                Phone.TYPE,
                Phone.LABEL,
                Phone.DISPLAY_NAME,
                Phone.PHOTO_URI,
                Phone.STARRED,
                Phone.CONTACT_LAST_UPDATED_TIMESTAMP
        )

        const val COLUMN_ID = 0
        const val COLUMN_LOOKUP_KEY = 1
        const val COLUMN_ACCOUNT_TYPE = 2
        const val COLUMN_NUMBER = 3
        const val COLUMN_TYPE = 4
        const val COLUMN_LABEL = 5
        const val COLUMN_DISPLAY_NAME = 6
        const val COLUMN_PHOTO_URI = 7
        const val COLUMN_STARRED = 8
        const val CONTACT_LAST_UPDATED = 9
    }

    override fun map(from: Cursor) = Contact().apply {
        lookupKey = from.getString(COLUMN_LOOKUP_KEY)
        name = from.getString(COLUMN_DISPLAY_NAME) ?: ""
        photoUri = from.getString(COLUMN_PHOTO_URI)
        numbers = listOf(PhoneNumber(
                id = from.getLong(COLUMN_ID),
                accountType = from.getString(COLUMN_ACCOUNT_TYPE),
                address = from.getString(COLUMN_NUMBER) ?: "",
                type = Phone.getTypeLabel(context.resources, from.getInt(COLUMN_TYPE),
                        from.getString(COLUMN_LABEL)).toString(),
                contactLookupKey = lookupKey
        ))
        starred = from.getInt(COLUMN_STARRED) != 0
        lastUpdate = from.getLong(CONTACT_LAST_UPDATED)
    }

    override fun getCompanies(): Map<String, String> {
        if (!permissionManager.hasContacts()) {
            note { "companies not read: no permission to read contacts" }
            return emptyMap()
        }
        return context.contentResolver.query(
            Data.CONTENT_URI, arrayOf(Data.LOOKUP_KEY, Organization.COMPANY),
            "${Data.MIMETYPE} = ?", arrayOf(Organization.CONTENT_ITEM_TYPE), null
        )?.use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val lookupKey = cursor.getString(0) ?: continue
                    val company = cursor.getString(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    putIfAbsent(lookupKey, company)
                }
            }
        }.orEmpty()
    }

    override fun changedSince(time: Long): Boolean {
        if (!permissionManager.hasContacts()) {
            note { "contact changes not checked: no permission to read contacts" }
            return false
        }
        fun anySince(uri: Uri, column: String) = context.contentResolver
            .query(uri, arrayOf(column), "$column >= ?", arrayOf(time.toString()), null)
            ?.use { cursor -> cursor.count > 0 } == true
        return anySince(Contacts.CONTENT_URI, Contacts.CONTACT_LAST_UPDATED_TIMESTAMP) ||
                anySince(DeletedContacts.CONTENT_URI, DeletedContacts.CONTACT_DELETED_TIMESTAMP)
    }

    override fun getContactsCursor(): Cursor? {
        return when (permissionManager.hasContacts()) {
            true -> context.contentResolver.query(URI, PROJECTION, null, null, null)
            false -> {
                note { "contacts not read: no permission" }
                null
            }
        }
    }

}
