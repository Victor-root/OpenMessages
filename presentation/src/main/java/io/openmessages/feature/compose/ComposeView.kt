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
package io.openmessages.feature.compose

import android.net.Uri
import io.openmessages.common.AppMediaPlayer
import io.openmessages.common.base.BaseView
import io.openmessages.common.widget.MicInputCloudView
import io.openmessages.model.Attachment
import io.openmessages.model.Conversation
import io.openmessages.model.MmsPart
import io.openmessages.model.Recipient
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.subjects.Subject

interface ComposeView : BaseView<ComposeState> {

    companion object {
        const val CAMERA_DESTINATION_KEY = "camera_destination"
    }

    val activityVisibleIntent: Observable<Boolean>
    val chipsSelectedIntent: Subject<HashMap<String, String?>>
    val chipDeletedIntent: Subject<Recipient>
    val menuReadyIntent: Observable<Unit>
    val optionsItemIntent: Observable<Int>
    /** What was picked in the menu of an attachment, and the attachment */
    val attachmentMenuIntent: Observable<Pair<Int, MmsPart>>
    val sendAsGroupIntent: Observable<Unit>
    val messagePartClickIntent: Subject<Long>
    val messagesSelectedIntent: Observable<List<Long>>
    val cancelDelayedIntent: Subject<Long>
    val sendDelayedNowIntent: Subject<Long>
    val resendIntent: Subject<Long>
    val attachmentDeletedIntent: Subject<Attachment>
    val textChangedIntent: Observable<CharSequence>
    val cameraIntent: Observable<*>
    val attachAnyFileIntent: Observable<*>
    val attachImageFileIntent: Observable<*>
    val scheduleIntent: Observable<*>
    val scheduleAction: Observable<*>
    val attachContactIntent: Observable<*>
    val templateIntent: Observable<*>
    val attachAnyFileSelectedIntent: Observable<Uri>
    val contactSelectedIntent: Observable<Uri>
    val inputContentIntent: Observable<Uri>
    val scheduleSelectedIntent: Observable<Long>
    val scheduleCancelIntent: Observable<*>
    /** The dialog the user closed, so a dialog opened in its place is not closed along with it. */
    val dialogDismissedIntent: Observable<ComposeDialog>
    val changeSimIntent: Observable<*>
    val sendIntent: Observable<Unit>
    val backPressedIntent: Observable<Unit>
    val confirmDeleteIntent: Observable<List<Long>>
    val confirmDeleteConversationIntent: Observable<Long>
    val confirmHideConversationIntent: Observable<Long>
    /** Whether the user gave the phone's lock [unlockHidden] asked for */
    val hiddenUnlockedIntent: Observable<Boolean>
    val clearCurrentMessageIntent: Subject<Boolean>
    val messageLinkAskIntent: Observable<Uri>
    val reactionClickIntent: Subject<Long>
    /** The emoji picked for a message, see [ComposeState.reactable] */
    val reactionPickedIntent: Observable<Pair<Long, String>>
    /** The scheduled message tapped in the conversation. */
    val scheduledMessageClickIntent: Observable<Long>
    val speechRecogniserIntent: Observable<*>
    val shadeIntent: Observable<Unit>
    /** The conversation scrolled up close to the oldest message loaded */
    val loadOlderMessagesIntent: Observable<Unit>
    /** The entry picked in the conversation's menu, see [showConversationMenu] */
    val conversationMenuIntent: Observable<Int>
    /** The conversation's title, as typed in [ComposeDialog.RenameConversation] */
    val conversationNameIntent: Observable<String>
    val recordAudioStartStopRecording: Subject<Boolean>
    val recordAnAudioMessage: Observable<Unit>
    val recordAudioAbort: Observable<Unit>
    val recordAudioAttach: Observable<Unit>
    val recordAudioPlayerPlayPause: Observable<AppMediaPlayer.PlayingState>
    val recordAudioPlayerConfigUI: Subject<AppMediaPlayer.PlayingState>
    val recordAudioPlayerVisible: Subject<Boolean>
    val recordAudioMsgRecordVisible: Subject<Boolean>
    val recordAudioRecord: Subject<MicInputCloudView.ViewState>
    val recordAudioChronometer: Subject<Boolean>

    fun clearSelection()
    fun toggleSelectAll()
    fun expandMessages(messageIds: List<Long>, expand: Boolean)
    fun requestDefaultSms()
    fun requestStoragePermission()
    fun requestRecordAudioPermission()
    fun requestSmsPermission()
    fun showContacts(sharing: Boolean, chips: List<Recipient>)
    fun themeChanged()
    fun showKeyboard()
    fun requestCamera()
    fun requestGallery(mimeType: String)
    fun requestFile()
    fun requestContact()
    fun setDraft(draft: String)
    fun showTemplatePicker(threadId: Long)
    fun scrollToMessage(id: Long)
    fun startSpeechRecognition()
    fun focusMessage()
    fun unlockHidden()
    fun showBlockingDialog(threadIds: List<Long>, block: Boolean)

    /**
     * The conversation's options, in a menu floating under its ⋮: who is in it, its media, its title,
     * notifications, and marking it unread, archiving, hiding, blocking or deleting it
     */
    fun showConversationMenu(conversation: Conversation)
}