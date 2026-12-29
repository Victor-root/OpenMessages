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
package io.openmessages.compat

import io.openmessages.extensions.Optional
import io.openmessages.model.Conversation
import io.openmessages.repository.ConversationRepository
import io.openmessages.util.ActiveSubscriptionObservable
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.schedulers.Schedulers
import javax.inject.Inject

/**
 * The SIM messages go out on, for a phone with several: the one picked in the conversation, or else
 * the one from [Preferences.sendingSim]
 */
class SendingSim @Inject constructor(
    private val conversationRepo: ConversationRepository,
    private val prefs: Preferences,
    private val subscriptionManager: SubscriptionManagerCompat
) {

    /** The SIM for [conversation], or null when the phone leaves no choice */
    fun of(conversation: Conversation?): SubscriptionInfoCompat? =
        choose(conversation, subscriptionManager.activeSubscriptionInfoList)

    /** The same, as the conversation, the SIMs and the settings change */
    fun observe(conversation: Observable<Conversation>): Observable<Optional<SubscriptionInfoCompat>> =
        Observable.combineLatest(
            conversation,
            ActiveSubscriptionObservable(subscriptionManager),
            subscriptionManager.defaultSmsChanges(),
            prefs.sendingSim.asObservable()
        ) { current, sims, _, _ -> Optional(choose(current, sims)) }
            .distinctUntilChanged()

    /** The SIM that follows [current] in the phone, the first one coming after the last */
    fun next(current: SubscriptionInfoCompat?): SubscriptionInfoCompat? {
        val sims = subscriptionManager.activeSubscriptionInfoList
        val index = sims.indexOfFirst { sim -> sim.subscriptionId == current?.subscriptionId }
        return if (index == -1) null else sims[(index + 1) % sims.size]
    }

    /**
     * Keeps [sim] for the conversation until another is picked. Picking the one it would use anyway
     * lets it follow the setting again.
     */
    fun keep(threadId: Long, sim: SubscriptionInfoCompat) {
        val fromSetting = fromSetting(subscriptionManager.activeSubscriptionInfoList)
        val kept = sim.subscriptionId.takeIf { id -> id != fromSetting?.subscriptionId }
        note { "SIM kept for conversation $threadId: subscription ${kept ?: "of the setting"}" }
        // One after the other, in the order they were picked
        Schedulers.single().scheduleDirect { conversationRepo.setSubscription(threadId, kept) }
    }

    private fun choose(conversation: Conversation?, sims: List<SubscriptionInfoCompat>): SubscriptionInfoCompat? {
        if (sims.size < 2) return null
        val lastUsed = sims.withId(conversation?.lastMessage?.subId)
        return sims.withId(conversation?.subId)
            ?: fromSetting(sims)
            ?: lastUsed
            ?: phoneDefault(sims)
            ?: sims.first()
    }

    /** The SIM every conversation shares, or null when the setting leaves it to their last message */
    private fun fromSetting(sims: List<SubscriptionInfoCompat>) = when (val choice = prefs.sendingSim.get()) {
        Preferences.SENDING_SIM_LAST_MESSAGE -> null
        Preferences.SENDING_SIM_PHONE -> phoneDefault(sims)
        else -> sims.firstOrNull { sim -> sim.simSlotIndex == choice }
    }

    /** Null when the phone is set to ask every time */
    private fun phoneDefault(sims: List<SubscriptionInfoCompat>) =
        sims.withId(subscriptionManager.defaultSmsSubscriptionId)

    private fun List<SubscriptionInfoCompat>.withId(id: Int?) = firstOrNull { sim -> sim.subscriptionId == id }

}
