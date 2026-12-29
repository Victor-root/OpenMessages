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
package io.openmessages.interactor

import io.openmessages.manager.NotificationManager
import io.openmessages.manager.ShortcutManager
import io.openmessages.repository.ConversationRepository
import io.reactivex.rxjava3.core.Flowable
import javax.inject.Inject

/** Hides conversations, or puts them back in the lists */
class SetHidden @Inject constructor(
    private val conversationRepo: ConversationRepository,
    private val notificationManager: NotificationManager,
    private val shortcutManager: ShortcutManager,
    private val updateBadge: UpdateBadge
) : Interactor<SetHidden.Params>() {

    // It would give away which conversation is hidden, after the lines about the one on screen
    override val isTold: Boolean get() = false

    data class Params(val threadIds: List<Long>, val hidden: Boolean)

    override fun buildObservable(params: Params): Flowable<*> = Flowable.just(params)
        .doOnNext { (threadIds, hidden) ->
            conversationRepo.setHidden(threadIds, hidden)
            if (hidden) {
                threadIds.forEach(notificationManager::removeAll)
                shortcutManager.removeShortcuts(threadIds)
            }
            shortcutManager.updateShortcuts()
        }
        .flatMap { updateBadge.buildObservable(Unit) } // Update the badge and the widget

}
