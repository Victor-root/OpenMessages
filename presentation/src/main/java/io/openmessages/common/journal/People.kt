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
package io.openmessages.common.journal

import android.content.Context
import android.provider.ContactsContract
import io.openmessages.repository.BlockingRepository
import io.openmessages.repository.ContactRepository
import io.openmessages.repository.ConversationRepository
import io.openmessages.util.tryOrNull
import javax.inject.Inject

/** Every name the phone knows, for the journal to be cleared of them before it is copied */
class People @Inject constructor(
    private val context: Context,
    private val blockingRepo: BlockingRepository,
    private val contactRepo: ContactRepository,
    private val conversationRepo: ConversationRepository
) {
    /** The contacts, the owner of the phone, whom they write to, and the titles they gave. Blocking. */
    fun names(): List<String> =
        contactRepo.getUnmanagedAllContacts().flatMap { contact -> listOf(contact.name, contact.company) } +
                contactRepo.getUnmanagedContactGroups().blockingFirst(emptyList()).map { group -> group.title } +
                blockingRepo.getBlockedNumbers().blockingFirst(emptyList()).map { number -> number.address } +
                conversationRepo.getRecipients().map { recipient -> recipient.address } +
                conversationRepo.getConversationNames() +
                owner()

    private fun owner(): List<String> = tryOrNull(false) {
        context.contentResolver.query(ContactsContract.Profile.CONTENT_URI,
            arrayOf(ContactsContract.Profile.DISPLAY_NAME), null, null, null)?.use { cursor ->
            generateSequence { cursor.takeIf { it.moveToNext() } }.mapNotNull { it.getString(0) }.toList()
        }
    }.orEmpty()
}
