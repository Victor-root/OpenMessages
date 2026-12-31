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
package io.openmessages.feature.main

import android.content.Intent
import io.openmessages.common.base.BaseView
import io.reactivex.rxjava3.core.Observable

interface MainView : BaseView<MainState> {

    val onNewIntentIntent: Observable<Intent>
    val activityResumedIntent: Observable<Boolean>
    val queryChangedIntent: Observable<CharSequence>
    val composeIntent: Observable<Unit>
    val drawerToggledIntent: Observable<Boolean>
    val homeIntent: Observable<*>
    val navigationIntent: Observable<NavItem>
    val optionsItemIntent: Observable<Int>
    val dismissRatingIntent: Observable<*>
    val rateIntent: Observable<*>
    val conversationsSelectedIntent: Observable<List<Long>>
    /** The entry picked in the menu of a single conversation, and the conversation */
    val conversationMenuIntent: Observable<Pair<Int, Long>>
    val confirmDeleteIntent: Observable<List<Long>>
    val confirmHideIntent: Observable<List<Long>>
    /** A long press on the title of the inbox, the way in to the hidden conversations */
    val titleLongClickIntent: Observable<Unit>
    val hiddenUnlockedIntent: Observable<Unit>
    val hiddenNotificationsIntent: Observable<Boolean>
    /** The dialog the user closed, so a dialog opened in its place is not closed along with it. */
    val dialogDismissedIntent: Observable<MainDialog>
    /** The conversation to rename and the name typed for it. */
    val renameConversationIntent: Observable<Pair<Long, String>>
    val swipeConversationIntent: Observable<Pair<Long, Int>>
    val undoArchiveIntent: Observable<Unit>
    val snackbarButtonIntent: Observable<Unit>

    fun requestDefaultSms()
    fun requestPermissions()
    fun shouldShowNotificationRationale(): Boolean
    fun clearSearch()
    fun clearSelection()
    fun toggleSelectAll()
    fun themeChanged()
    /** Blocks the conversations, then offers to undo it */
    fun blockConversations(conversations: List<Long>)
    fun showArchivedSnackbar(countConversationsArchived: Int, isArchiving: Boolean)
    /** Asks for the phone's lock before showing the hidden conversations */
    fun unlockHidden()
    fun drawerToggled(opened: Boolean)
    fun copyJournal()
}

enum class NavItem { BACK, INBOX, ARCHIVED, BACKUP, SCHEDULED, BLOCKING, MESSAGE_UTILS, TEMPLATES, SETTINGS, ABOUT, HELP, INVITE, JOURNAL }
