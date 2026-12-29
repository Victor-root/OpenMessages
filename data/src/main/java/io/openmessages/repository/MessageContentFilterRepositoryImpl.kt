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

import io.openmessages.database.AppDatabase
import io.openmessages.model.MessageContentFilter
import io.openmessages.model.MessageContentFilterData
import io.openmessages.util.note
import io.openmessages.util.noted
import io.reactivex.rxjava3.core.Observable
import javax.inject.Inject

class MessageContentFilterRepositoryImpl @Inject constructor(
    private val db: AppDatabase
) : MessageContentFilterRepository {

    private val dao = db.messageContentFilterDao()

    override fun createFilter(data: MessageContentFilterData) {
        db.runInTransaction {
            // A filter already there is not added again, so restoring a backup leaves the same filters
            val alreadyThere = dao.getAll().any { filter ->
                filter.value == data.value && filter.caseSensitive == data.caseSensitive &&
                        filter.isRegex == data.isRegex && filter.includeContacts == data.includeContacts
            }
            if (alreadyThere) {
                note { "content filter not added: the same one is already there" }
                return@runInTransaction
            }
            note {
                "content filter added: regex=${data.isRegex}, case sensitive=${data.caseSensitive}, " +
                        "contacts too=${data.includeContacts}"
            }
            val maxId = dao.getMaxId() ?: -1
            dao.insert(MessageContentFilter(maxId + 1, data.value, data.caseSensitive, data.isRegex, data.includeContacts))
        }
    }

    override fun getMessageContentFilters(): Observable<List<MessageContentFilter>> {
        return dao.observeAll().toObservable()
    }

    override fun getMessageContentFilter(id: Long): MessageContentFilter? {
        return dao.get(id)
    }

    override fun isBlocked(messageBody: String, address: String, contactsRepo: ContactRepository): Boolean {
        val isContact = contactsRepo.isContact(address)

        return dao.getAll().any { filter ->
            val options = if (filter.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            if (isContact && !filter.includeContacts) {
                false
            } else if (filter.isRegex) {
                // A pattern that does not compile can never match, and must not stop a message from arriving
                runCatching { Regex(filter.value, options).containsMatchIn(messageBody) }
                        .noted { "content filter ${filter.id}: its pattern does not compile" }
                        .getOrDefault(false)
            } else {
                wholeWords(filter.value, options).containsMatchIn(messageBody)
            }
        }.also { matched -> if (matched) note { "a content filter matched, sender in contacts=$isContact" } }
    }

    /**
     * Finds [value] as whole words, not inside a longer one. An end that is not a letter or a digit,
     * as in "$$$" or "+33", needs no word boundary beside it, which it could never have.
     */
    private fun wholeWords(value: String, options: Set<RegexOption>): Regex {
        fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'
        val start = if (value.firstOrNull()?.let(::isWordChar) == true) "(?<!\\w)" else ""
        val end = if (value.lastOrNull()?.let(::isWordChar) == true) "(?!\\w)" else ""
        return Regex(start + Regex.escape(value) + end, options)
    }

    override fun removeFilter(id: Long) {
        note { "content filter $id removed" }
        dao.delete(id)
    }

}
