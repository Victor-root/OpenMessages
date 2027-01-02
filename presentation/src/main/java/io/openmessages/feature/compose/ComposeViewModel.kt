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

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.SoundPool
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.telephony.SmsMessage
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.getSystemService
import androidx.core.net.toFile
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import com.google.android.mms.pdu_alt.ContentType
import io.openmessages.common.AppMediaPlayer
import io.openmessages.contentproviders.MmsPartProvider
import io.openmessages.interactor.MarkUnarchived
import io.openmessages.manager.BluetoothMicManager
import io.openmessages.manager.MediaRecorderManager
import io.openmessages.manager.MessageTransaction
import io.openmessages.manager.MediaRecorderManager.AUDIO_FILE_PREFIX
import io.openmessages.manager.MediaRecorderManager.AUDIO_FILE_SUFFIX
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.base.BaseViewModel
import io.openmessages.common.hidden.HiddenAccess
import io.openmessages.common.util.ClipboardUtils
import io.openmessages.common.util.MessageDetailsFormatter
import io.openmessages.common.util.extensions.makeToast
import io.openmessages.common.util.sendSoundAudioAttributes
import io.openmessages.common.util.sendSoundRes
import io.openmessages.common.widget.MicInputCloudView
import io.openmessages.compat.SendingSim
import io.openmessages.compat.SubscriptionManagerCompat
import io.openmessages.extensions.Optional
import io.openmessages.extensions.getAttachments
import io.openmessages.extensions.isAudio
import io.openmessages.extensions.isImage
import io.openmessages.extensions.isOnlyMedia
import io.openmessages.extensions.isVCard
import io.openmessages.extensions.isVideo
import io.openmessages.extensions.mapNotNull
import io.openmessages.interactor.ActionDelayedMessage
import io.openmessages.interactor.AddScheduledMessage
import io.openmessages.interactor.DeleteConversations
import io.openmessages.interactor.DeleteMessages
import io.openmessages.interactor.MarkArchived
import io.openmessages.interactor.MarkRead
import io.openmessages.interactor.MarkUnread
import io.openmessages.interactor.SetHidden
import io.openmessages.interactor.SendExistingMessage
import io.openmessages.interactor.SaveImage
import io.openmessages.interactor.SendNewMessage
import io.openmessages.manager.ActiveConversationManager
import io.openmessages.manager.PermissionManager
import io.openmessages.model.Attachment
import io.openmessages.model.Conversation
import io.openmessages.model.Message
import io.openmessages.model.Recipient
import io.openmessages.model.getText
import io.openmessages.repository.ContactRepository
import io.openmessages.repository.ConversationRepository
import io.openmessages.repository.MessageRepository
import io.openmessages.repository.ScheduledMessageRepository
import io.openmessages.util.DisplayNames
import io.openmessages.util.FileUtils
import io.openmessages.util.PhoneNumberUtils
import io.openmessages.extensions.getResourceBytes
import io.openmessages.util.Constants.Companion.DELAY_CANCELLED_CACHED_ATTACHMENTS_FILE_PREFIX
import io.openmessages.util.Constants.Companion.SAVED_MESSAGE_TEXT_FILE_PREFIX
import io.openmessages.util.Preferences
import io.openmessages.util.ReactionText
import io.openmessages.util.kb
import io.openmessages.util.mime
import io.openmessages.util.note
import io.openmessages.util.noteFailure
import io.openmessages.util.tryOrNull
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.functions.BiFunction
import io.reactivex.rxjava3.functions.Function3
import io.reactivex.rxjava3.functions.Function4
import io.reactivex.rxjava3.functions.Function5
import io.reactivex.rxjava3.kotlin.Observables
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.kotlin.withLatestFrom
import io.reactivex.rxjava3.schedulers.Schedulers
import io.reactivex.rxjava3.subjects.BehaviorSubject
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Named

class ComposeViewModel @Inject constructor(
    private val displayNames: DisplayNames,
    @Named("query") private val query: String,
    @Named("threadId") private val threadId: Long,
    @Named("addresses") private val addresses: List<String>,
    @Named("text") private val sharedText: String,
    @Named("attachments") val sharedAttachments: List<Attachment>,
    @Named("mode") private val mode: String,
    @Named("subscriptionId") val sharedSubscriptionId: Int,
    @Named("sendAsGroup") val sharedSendAsGroup: Boolean?,
    @Named("scheduleDateTime") val sharedScheduledDateTime: Long,
    private val contactRepo: ContactRepository,
    private val context: Context,
    private val hiddenAccess: HiddenAccess,
    private val activeConversationManager: ActiveConversationManager,
    private val addScheduledMessage: AddScheduledMessage,
    private val actionDelayedMessage: ActionDelayedMessage,
    private val conversationRepo: ConversationRepository,
    private val deleteConversations: DeleteConversations,
    private val deleteMessages: DeleteMessages,
    private val markArchived: MarkArchived,
    private val markUnarchived: MarkUnarchived,
    private val markRead: MarkRead,
    private val markUnread: MarkUnread,
    private val messageDetailsFormatter: MessageDetailsFormatter,
    private val messageRepo: MessageRepository,
    private val scheduledMessageRepo: ScheduledMessageRepository,
    private val setHidden: SetHidden,
    private val navigator: Navigator,
    private val permissionManager: PermissionManager,
    private val phoneNumberUtils: PhoneNumberUtils,
    private val prefs: Preferences,
    private val sendExistingMessage: SendExistingMessage,
    private val sendNewMessage: SendNewMessage,
    private val sendingSim: SendingSim,
    private val subscriptionManager: SubscriptionManagerCompat,
    private val saveImage: SaveImage,
) : BaseViewModel<ComposeView, ComposeState>(ComposeState(
        editingMode = threadId == 0L && addresses.isEmpty(),
        threadId = threadId,
        query = query)
) {
    private val chipsReducer: Subject<(List<Recipient>) -> List<Recipient>> = PublishSubject.create()
    private val conversation = BehaviorSubject.create<Conversation>()

    /** Holds something once this screen needs the hidden conversations unlocked to show its own */
    private val unlockNeeded = BehaviorSubject.create<Unit>()
    private var unlockedHere = false
    private val messages: Subject<List<Message>> = BehaviorSubject.create()

    /**
     * Messages sent but not written yet, shown from the tap on send rather than once the provider
     * has them, see [MessageRepository.outgoingSmsPreview]. Only ever changed on the main thread.
     */
    private val pendingMessages = BehaviorSubject.createDefault(listOf<Message>())
    private var lastPendingId = 0L
    /**
     * The date the conversation is shown from: its newest messages at first, reaching further back as
     * it is scrolled up. A date rather than a count, so a new message joins the list without pushing
     * the oldest one out of it.
     */
    private val shownSince: Subject<Long> = BehaviorSubject.create()
    private val selectedChips: Subject<List<Recipient>> = BehaviorSubject.createDefault(listOf())
    private val searchResults: Subject<List<Message>> = BehaviorSubject.create()
    private val searchSelection: Subject<Long> = BehaviorSubject.createDefault(-1)

    /** The SIM picked on this screen, or the one of the scheduled message being edited */
    private val pickedSim = BehaviorSubject.createDefault(
        Optional(subscriptionManager.activeSubscriptionInfoList.firstOrNull { sim ->
            sim.subscriptionId == sharedSubscriptionId
        })
    )

    private var shouldShowContacts = threadId == 0L && addresses.isEmpty()
    private var showScheduledToast = false
    private var sharedTextThreadId: Long? = null

    /** What the message box was last filled with: anything else it holds was typed */
    private var filledText: String? = null

    /** Between a tap on send and the message box being cleared, when a second tap would send it again */
    private val sendInProgress = AtomicBoolean()

    /** Whether the text the screen was opened with has been put in the message box, where it is the user's from then on */
    val isSharedTextUsed: Boolean get() = sharedTextThreadId != null

    /** Whether what the screen was opened with was sent */
    var isSharedContentSent = false
        private set

    @Volatile private var renumberedThreadId: Long? = null

    private var bluetoothMicManager: BluetoothMicManager? = null

    // "Sound on send" tone: a synthesized two-note chime in the same style as the AOSP reference
    // Messaging app's message_sent.wav (platform/packages/apps/Messaging, Apache 2.0), so every user
    // hears the same sound. SoundPool.load() decodes asynchronously, so loading is kicked off eagerly
    // in init (below) rather than on first send: playing before the load completes is a documented
    // silent no-op, which was making the very first send in each opened conversation play nothing.
    private val sentSoundPool = SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(sendSoundAudioAttributes)
        .build()
    // playSentSound() can run on Schedulers.io() (the main send path); the load-complete callback
    // fires on the main thread, so these need to be visible across threads.
    @Volatile private var sentSoundId = 0
    @Volatile private var sentSoundLoaded = false

    init {
        note {
            "conversation opened: existing=${threadId != 0L}, recipients given=${addresses.size}, " +
                "shared text=${sharedText.isNotEmpty()}, shared files=${sharedAttachments.size}, " +
                "search=${query.isNotEmpty()}, scheduling=${mode == "scheduling"}, " +
                "scheduled time given=${sharedScheduledDateTime != 0L}"
        }
        sentSoundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status != 0) note { "send sound did not load, status $status" }
            if (sampleId == sentSoundId && status == 0) sentSoundLoaded = true
        }
        disposables += prefs.sendSoundId.asObservable()
            .subscribe { id ->
                sentSoundLoaded = false
                sentSoundPool.unload(sentSoundId)
                sentSoundId = sentSoundPool.load(context, sendSoundRes(id), 1)
            }

        // set shared scheduled datetime into state if set
        if (sharedScheduledDateTime != 0L)
            newState { copy (scheduled = sharedScheduledDateTime) }

        // set shared sendAsGroup into state if set
        if (sharedSendAsGroup != null)
            newState { copy(sendAsGroup = sharedSendAsGroup) }

        // set shared attachments into state, once the videos among them are known to fit
        disposables += Observable.fromIterable(sharedAttachments)
            .subscribeOn(Schedulers.io())
            .filter { attachment -> fitsInMms(attachment, -1) }
            .toList()
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe { kept ->
                if (sharedAttachments.isNotEmpty()) {
                    note { "shared files attached: ${kept.size} of ${sharedAttachments.size}" }
                }
                newState { copy(attachments = kept + attachments) }
            }

        val initialConversation = threadId.takeIf { it != 0L }
            ?.let(::followConversation)
            ?: Observable.empty()

        val selectedConversation = selectedChips
            .skipWhile { recipients -> recipients.isEmpty() }
            .map { recipients -> recipients.map { it.address } }
            .distinctUntilChanged()
            .doOnNext { newState { copy(loading = true) } }
            .doOnNext { note { "looking up the conversation of ${it.size} recipients" } }
            .observeOn(Schedulers.io())  // background thread for possible long telephony running
            // Keep what this resolves to. It is the provider's answer, and the one the message
            // will be written against, so holding on to it is what ties this screen to the
            // conversation the message actually joins.
            .mapNotNull { addresses ->
                conversationRepo.getOrCreateConversation(addresses)?.id ?: run {
                    note { "no conversation found or made for these recipients, the screen stays loading" }
                    null
                }
            }
            .observeOn(AndroidSchedulers.mainThread())
            .switchMap { threadId ->
                // Watch that conversation, so the first message to arrive on it appears here.
                //
                // Watching the conversation list and picking out of it by address instead, as this
                // did, cannot work for a conversation being started: that list only carries
                // conversations that already have a message or a draft, so a new one is absent
                // from it, and the search by address is loose enough to answer with a different
                // conversation or with none. Hence a message that flickered and then left the
                // screen empty until it was reopened from the list.
                followConversation(threadId)
                    .doOnNext { newState { copy(loading = false) } }
            }
            .doOnError { e ->
                Timber.e(e, "Error while resolving conversation")
                newState { copy(loading = false) }
            }


        // Merges two potential conversation sources (constructor threadId and contact selection)
        // into a single stream of conversations. If the conversation was deleted, notify the
        // activity to shut down. The database answers on its own thread, and the conversation is
        // handed on from the main one, where the view can be told about it.
        disposables += selectedConversation
            .mergeWith(initialConversation)
            .mapNotNull { (conversation) ->
                if (conversation == null) {
                    note { "conversation deleted or not found, closing" }
                    newState { copy(hasError = true) }
                }
                conversation
            }
            .observeOn(AndroidSchedulers.mainThread())
            .switchMap(::onceUnlocked)
            .subscribe(conversation::onNext)

        if (addresses.isNotEmpty())
            selectedChips.onNext(addresses.map { address -> Recipient(address = address) })

        disposables += chipsReducer
                .scan(listOf<Recipient>()) { previousState, reducer -> reducer(previousState) }
                .doOnNext { chips -> newState { copy(selectedChips = chips) } }
                .skipUntil(state.filter { state -> state.editingMode })
                .takeUntil(state.filter { state -> !state.editingMode })
                .subscribe(selectedChips::onNext)

        // update state sendAsGroup when conversation sendAsGroup value changes
        disposables += conversation
            .map { conversation -> conversation.sendAsGroup }
            .distinctUntilChanged()
            // A scheduled message being edited keeps the way it was to be sent
            .skip(if (sharedSendAsGroup != null) 1 else 0)
            .doOnNext { sendAsGroup -> newState { copy(sendAsGroup = sendAsGroup) } }
            .subscribe()

        // update recipient count whenever conversation changes
        disposables += conversation
            .map { conversation -> conversation.recipients.size }
            .distinctUntilChanged()
            .subscribe { recipientCount -> newState { copy(recipientCount = recipientCount) } }

        // A conversation opens on its newest messages
        disposables += conversation
                .distinctUntilChanged { conversation -> conversation.id }
                .doOnNext { shown ->
                    note {
                        "showing conversation ${shown.id}: recipients=${shown.recipients.size}, blocked=${shown.blocked}, " +
                            "archived=${shown.archived}"
                    }
                }
                .observeOn(Schedulers.io())
                .map { conversation -> messageRepo.getDateOfLatest(conversation.id, MESSAGE_PAGE) }
                .subscribe(shownSince::onNext)

        // When the conversation changes, update the threadId and the messages for the adapter, which
        // shows them along with the conversation as it stands
        disposables += conversation
                .distinctUntilChanged { conversation -> conversation.id }
                .switchMap { current ->
                    Observables.combineLatest(
                        conversation.filter { conversation -> conversation.id == current.id },
                        shownSince
                            .distinctUntilChanged()
                            .switchMap { since -> messageRepo.getMessagesSince(current.id, since) }
                            .doOnNext(messages::onNext),
                        pendingMessages)
                }
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe { (conversation, messages, pending) ->
                    // Each pending message gives way to itself once written
                    val unsettled = pending.filter { message -> messages.none { it.settles(message) } }
                    if (unsettled.size != pending.size) pendingMessages.onNext(unsettled)
                    val shown = messages + unsettled.filter { message -> message.threadId == conversation.id }
                    note { "conversation shows ${shown.size} messages, ${unsettled.size} still being written" }
                    newState { copy(threadId = conversation.id, messages = Pair(conversation, shown)) }
                }

        disposables += conversation
                .map(displayNames::of)
                .distinctUntilChanged()
                .subscribe { title -> newState { copy(conversationtitle = title) } }

        disposables += conversation
                .map { conversation -> conversation.id }
                .distinctUntilChanged()
                .withLatestFrom(state, BiFunction { id, state -> messageRepo.getMessages(id, state.query) })
                .switchMap { messages -> messages }
                .takeUntil(state.map { it.query }.filter { it.isEmpty() })
                .observeOn(AndroidSchedulers.mainThread())
                .doOnNext { note { "search in the conversation: ${it.size} matches" } }
                .subscribe(searchResults::onNext)

        // on conversation change/init, work out how many non-me participants of the conversation
        // have a valid address (subscriber number) for replying/sending to
        disposables += conversation
            .distinctUntilChanged { conversation -> conversation.id }
            .observeOn(AndroidSchedulers.mainThread())
            .map { conversation ->
                var possibleNumbers = 0
                conversation.recipients.forEach { recipient ->
                    if (phoneNumberUtils.isPossibleNumber(recipient.address))
                        ++possibleNumbers
                }
                possibleNumbers
            }
            .subscribe { validRecipientNumbers ->
                note { "recipients that can be sent to: $validRecipientNumbers, none hides the message bar" }
                newState { copy(validRecipientNumbers = validRecipientNumbers) }
            }

        disposables += Observables.combineLatest(searchSelection, searchResults)
            .subscribe { (selected, messages) ->
                if (selected == -1L) {
                    messages.lastOrNull()?.let { message -> searchSelection.onNext(message.id) }
                } else {
                    val position = messages.indexOfFirst { it.id == selected } + 1
                    newState { copy(searchSelectionPosition = position, searchResults = messages.size) }
                }
            }

        disposables += Observables.combineLatest(sendingSim.observe(conversation), pickedSim)
            .subscribe { (sim, picked) ->
                val shown = sim.value?.let { picked.value ?: it }
                note {
                    "SIM of the conversation: subscription ${shown?.subscriptionId}, slot ${shown?.simSlotIndex}, " +
                        "picked here=${picked.value != null}"
                }
                newState { copy(subscription = shown) }
            }

        // Scheduled messages come from their own collection, shown after the real ones
        disposables += conversation
            .distinctUntilChanged { conversation -> conversation.id }
            .switchMap { conversation ->
                scheduledMessageRepo.getScheduledMessagesForConversation(conversation.id)
            }
            .subscribe { scheduled ->
                note { "scheduled messages in the conversation: ${scheduled.size}" }
                newState { copy(scheduledMessages = scheduled, hasScheduledMessages = scheduled.isNotEmpty()) }
            }

        // actions
        if (mode == "scheduling")
            newState { copy(scheduling = true) }
    }

    /**
     * The conversation as it changes, or none once it is deleted. One emptied of its messages can
     * go on under another id, see ConversationRepository.getConversationToSendIn: it is then
     * followed there, along with what is being written and sent in it.
     */
    private fun followConversation(threadId: Long): Observable<Optional<Conversation>> {
        var emptied: Conversation? = null
        return conversationRepo.observeConversation(threadId)
            .takeUntil { (conversation) -> conversation == null }
            .concatMap { current ->
                val renumbered = emptied
                    ?.takeIf { current.value == null }
                    ?.let { previous -> conversationRepo.getConversation(previous.recipients.map { it.address }) }
                emptied = current.value?.takeIf { conversation -> conversation.lastMessage == null }

                if (renumbered == null) return@concatMap Observable.just(current)
                note { "conversation emptied, followed under its new id" }
                renumberedThreadId = renumbered.id
                pendingMessages.value?.forEach { message -> message.threadId = renumbered.id }
                followConversation(renumbered.id)
            }
    }

    /**
     * [next] once it can be shown: a hidden conversation waits for the user to unlock it, however
     * this screen was opened. One already shown stays, as when it is being hidden from here.
     */
    private fun onceUnlocked(next: Conversation): Observable<Conversation> {
        if (!next.hidden || next.id == conversation.value?.id) return Observable.just(next)
        if (!hiddenAccess.isOpen && !unlockNeeded.hasValue()) unlockNeeded.onNext(Unit)
        return hiddenAccess.opened.take(1).map { next }
    }

    /** A short confirmation tone right as a message is handed off to send, if enabled in Settings. */
    private fun playSentSound() {
        if (prefs.sendSoundId.get() == Preferences.SEND_SOUND_OFF || !sentSoundLoaded) {
            note { "no send sound: turned off or not loaded yet, loaded=$sentSoundLoaded" }
            return
        }
        val volume = prefs.sendSoundVolume.get() / 100f
        sentSoundPool.play(sentSoundId, volume, volume, 1, 0, 1f)
    }

    @SuppressLint("StringFormatInvalid")
    override fun bindView(view: ComposeView) {
        super.bindView(view)

        unlockNeeded
            .filter { !hiddenAccess.isOpen }
            .autoDispose(view.scope())
            .subscribe { view.unlockHidden() }

        view.hiddenUnlockedIntent
            .autoDispose(view.scope())
            .subscribe { unlocked ->
                if (unlocked) {
                    unlockedHere = true
                    hiddenAccess.open()
                } else {
                    newState { copy(hasError = true) }
                }
            }

        val sharing = (sharedText.isNotEmpty() || sharedAttachments.isNotEmpty())
        if (shouldShowContacts) {
            shouldShowContacts = false
            view.showContacts(sharing, selectedChips.blockingFirst())
        }

        view.chipsSelectedIntent
                .withLatestFrom(selectedChips, BiFunction { hashmap, chips ->
                    // If there's no contacts already selected, and the user cancelled the contact
                    // selection, close the activity
                    if (hashmap.isEmpty() && chips.isEmpty()) {
                        note { "no recipient chosen, closing" }
                        newState { copy(hasError = true) }
                    }
                    // Filter out any numbers that are already selected
                    hashmap.filter { (address) ->
                        chips.none { recipient -> phoneNumberUtils.compare(address, recipient.address) }
                    }
                })
                .filter { hashmap ->
                    hashmap.isNotEmpty().also { if (!it) note { "no new recipient picked" } }
                }
                .doOnNext { note { "recipients picked: ${it.size} new" } }
                .observeOn(Schedulers.io())
                .map { hashmap ->
                    val recipients = conversationRepo.getRecipients()
                    hashmap.map { (address, lookupKey) ->
                        recipients
                                .asSequence()
                                .filter { recipient -> recipient.contact?.lookupKey == lookupKey }
                                .firstOrNull { recipient -> phoneNumberUtils.compare(recipient.address, address) }
                                ?: Recipient(address = address).apply {
                                    contact = lookupKey?.let(contactRepo::getUnmanagedContact)
                                }
                    }
                }
                .observeOn(AndroidSchedulers.mainThread())
                .autoDispose(view.scope())
                .subscribe { chips ->
                    chipsReducer.onNext { list -> list + chips }
                    view.showKeyboard()
                }

        // Set the contact suggestions list to visible when the add button is pressed
        view.optionsItemIntent
                .filter { it == R.id.add }
                .withLatestFrom(selectedChips, BiFunction { _, chips ->
                    newState { copy(saveDraft = false) }  // do not save draft on next activity invisibility
                    view.showContacts(sharing, chips)
                })
                .autoDispose(view.scope())
                .subscribe()

        // Update the list of selected contacts when a new contact is selected or an existing one is deselected
        view.chipDeletedIntent
                .autoDispose(view.scope())
                .subscribe { contact ->
                    chipsReducer.onNext { contacts ->
                        val result = contacts.filterNot { it == contact }
                        note { "recipient removed, ${result.size} left" }
                        if (result.isEmpty()) {
                            view.showContacts(sharing, result)
                        }
                        result
                    }
                }

        // When the menu is loaded, trigger a new state so that the menu options can be rendered correctly
        view.menuReadyIntent
                .autoDispose(view.scope())
                .subscribe { newState { copy() } }

        // Show scheduled messages, from the toolbar or by tapping one of them in the conversation
        Observable.merge(
                view.optionsItemIntent.filter { it == R.id.viewScheduledMessages }.map { Unit },
                view.scheduledMessageClickIntent.map { Unit })
            .withLatestFrom(conversation, BiFunction { _: Unit, conversation: Conversation -> conversation.id })
            .autoDispose(view.scope())
            .subscribe { conversationId -> navigator.showScheduled(conversationId) }

        // toggle select all / select none
        view.optionsItemIntent
            .filter { it == R.id.select_all }
            .autoDispose(view.scope())
            .subscribe { view.toggleSelectAll() }

        // Open the phone dialer if the call button is clicked
        view.optionsItemIntent
            .filter { it == R.id.call }
            .withLatestFrom(state, conversation)
            .mapNotNull { (_, state, conversation) ->
                state.messages?.second?.lastOrNull { !it.isMe() }?.address // most recent non-me msg address
                    ?: conversation.recipients.firstOrNull()?.address  // first recipient in convo
                    ?: run {
                        note { "call: no number in this conversation" }
                        null
                    }
            }
            .autoDispose(view.scope())
            .subscribe { navigator.makePhoneCall(it) }

        // Header quick-action button: perform whichever action is configured in Settings. Archive
        // and delete leave nothing to look at, so they close the screen, as does mark unread, which
        // looked at would be read again at once.
        view.optionsItemIntent
            .filter { it == R.id.headerQuickAction }
            .withLatestFrom(conversation, BiFunction { _, conversation -> conversation.id })
            .autoDispose(view.scope())
            .subscribe { threadId ->
                when (prefs.headerQuickAction.get().also { note { "header quick action $it" } }) {
                    Preferences.HEADER_ACTION_ARCHIVE ->
                        markArchived.execute(listOf(threadId)) { newState { copy(hasError = true) } }
                    Preferences.HEADER_ACTION_UNREAD -> {
                        markUnread.execute(listOf(threadId))
                        newState { copy(hasError = true) }
                    }
                    Preferences.HEADER_ACTION_BLOCK -> view.showBlockingDialog(listOf(threadId), true)
                    Preferences.HEADER_ACTION_DELETE ->
                        newState { copy(dialog = ComposeDialog.DeleteConversation(threadId)) }
                }
            }

        view.confirmDeleteConversationIntent
            .autoDispose(view.scope())
            .subscribe { threadId ->
                deleteConversations.execute(listOf(threadId)) { newState { copy(hasError = true) } }
            }

        view.confirmHideConversationIntent
            .autoDispose(view.scope())
            .subscribe { threadId ->
                setHidden.execute(SetHidden.Params(listOf(threadId), true)) { newState { copy(hasError = true) } }
            }

        // The conversation's options float under its ⋮ rather than taking a page of their own
        view.optionsItemIntent
                .filter { it == R.id.info }
                .withLatestFrom(conversation, BiFunction { _, conversation -> conversation })
                .autoDispose(view.scope())
                .subscribe(view::showConversationMenu)

        view.conversationMenuIntent
                .withLatestFrom(conversation, BiFunction { itemId: Int, conversation: Conversation -> itemId to conversation })
                .autoDispose(view.scope())
                .subscribe { (itemId, conversation) ->
                    val ids = listOf(conversation.id)
                    when (itemId) {
                        R.id.rename -> newState { copy(dialog = ComposeDialog.RenameConversation(conversation.name)) }

                        // Looked at, it would be read again at once, so the screen closes on it
                        R.id.unread -> {
                            markUnread.execute(ids)
                            newState { copy(hasError = true) }
                        }

                        // Archived, it leaves nothing to look at here, as with the header's quick action
                        R.id.archive -> markArchived.execute(ids) { newState { copy(hasError = true) } }
                        R.id.unarchive -> markUnarchived.execute(ids)

                        R.id.hide -> newState { copy(dialog = ComposeDialog.HideConversation(conversation.id)) }
                        R.id.unhide -> setHidden.execute(SetHidden.Params(ids, false))

                        R.id.block -> view.showBlockingDialog(ids, !conversation.blocked)

                        R.id.delete -> when (permissionManager.isDefaultSms()) {
                            true -> newState { copy(dialog = ComposeDialog.DeleteConversation(conversation.id)) }
                            false -> {
                                note { "not deleted: not the default SMS app, asking to be" }
                                view.requestDefaultSms()
                            }
                        }
                    }
                }

        view.conversationNameIntent
                .withLatestFrom(conversation, BiFunction { name: String, conversation: Conversation ->
                    note { "conversation name saved, cleared=${name.isEmpty()}" }
                    conversationRepo.setConversationName(conversation.id, name)
                })
                .flatMapCompletable { setName -> setName }
                .autoDispose(view.scope())
                .subscribe()

        // Copy the message contents
        view.optionsItemIntent
                .filter { it == R.id.copy }
                .withLatestFrom(view.messagesSelectedIntent, messages) { _, messageIds, messages ->
                    note { "copying ${messageIds.size} messages" }
                    ClipboardUtils.copy(context, messages.withIds(messageIds).getText())
                }
                .autoDispose(view.scope())
                .subscribe { view.clearSelection() }

        // share the message text contents
        view.optionsItemIntent
            .filter { it == R.id.share }
            .observeOn(Schedulers.io())
            .withLatestFrom(view.messagesSelectedIntent, messages) { _, messageIds, messages ->
                messages.withIds(messageIds)
            }
            .doOnNext { selectedMessages -> note { "sharing ${selectedMessages.size} messages" } }
            .doOnNext { selectedMessages -> shareText(selectedMessages.getText()) }
            .observeOn(AndroidSchedulers.mainThread())
            .autoDispose(view.scope())
            .subscribe { view.clearSelection() }

        // Show the message details
        view.optionsItemIntent
                .filter { it == R.id.details }
                .withLatestFrom(view.messagesSelectedIntent, messages) { _, messageIds, messages ->
                    messages.withIds(messageIds.take(1))
                }
                .mapNotNull { messages -> messages.firstOrNull().also { view.clearSelection() } }
                .doOnNext { note { "showing details of message ${it.id}" } }
                .map(messageDetailsFormatter::format)
                .autoDispose(view.scope())
                .subscribe { details -> newState { copy(dialog = ComposeDialog.MessageDetails(details)) } }

        // Show the delete message dialog if one or more messages selected
        view.optionsItemIntent
            .filter { it == R.id.delete }
            .withLatestFrom(view.messagesSelectedIntent, BiFunction { _, selectedMessages -> selectedMessages })
            .filter {
                permissionManager.isDefaultSms().also {
                    if (!it) {
                        note { "not deleted: not the default SMS app, asking to be" }
                        view.requestDefaultSms()
                    }
                }
            }
            .autoDispose(view.scope())
            .subscribe { messages -> newState { copy(dialog = ComposeDialog.DeleteMessages(messages.toList())) } }

        // show the clear current message dialog if no messages selected
        view.optionsItemIntent
            .filter { it == R.id.delete }
            .withLatestFrom(state, BiFunction { _, state -> state })
            .filter { it.selectedMessages == 0 }
            .autoDispose(view.scope())
            .subscribe { newState { copy(dialog = ComposeDialog.ClearMessage) } }

        // Forward the message
        view.optionsItemIntent
            .filter { it == R.id.forward }
            .withLatestFrom(view.messagesSelectedIntent, messages) { _, messageIds, messages ->
                messages.withIds(messageIds.take(1)).firstOrNull()?.let { message ->
                    // A message of mine carries the signature it was sent with, which sending adds again
                    val text = message.getText().let { if (message.isMe()) it.removeSignature() else it }
                    note {
                        val files = message.getAttachments().size
                        "forwarding message ${message.id} with $files files"
                    }
                    navigator.showCompose(
                        text,
                        message.getAttachments().mapNotNull { it.getUri() }
                    )
                } ?: note { "no message to forward" }
                Unit
            }
            .autoDispose(view.scope())
            .subscribe { view.clearSelection() }

        // expand message to show additional info
        view.optionsItemIntent
            .filter { it == R.id.show_status }
            .withLatestFrom(view.messagesSelectedIntent, BiFunction { _, messages -> messages })
            .autoDispose(view.scope())
            .subscribe { messageIds ->
                view.expandMessages(messageIds, true)
                view.clearSelection()
            }

        // Show the previous search result
        view.optionsItemIntent
                .filter { it == R.id.previous }
                .withLatestFrom(searchSelection, searchResults, Function3 { _, selection, messages ->
                    val currentPosition = messages.indexOfFirst { it.id == selection }
                    if (currentPosition <= 0L) messages.lastOrNull()?.id ?: -1
                    else messages.getOrNull(currentPosition - 1)?.id ?: -1
                })
                .filter { id ->
                    (id != -1L).also { if (!it) note { "no search result to move to" } }
                }
                .autoDispose(view.scope())
                .subscribe(searchSelection)

        // Show the next search result
        view.optionsItemIntent
                .filter { it == R.id.next }
                .withLatestFrom(searchSelection, searchResults, Function3 { _, selection, messages ->
                    val currentPosition = messages.indexOfFirst { it.id == selection }
                    if (currentPosition >= messages.size - 1) messages.firstOrNull()?.id ?: -1
                    else messages.getOrNull(currentPosition + 1)?.id ?: -1
                })
                .filter { id ->
                    (id != -1L).also { if (!it) note { "no search result to move to" } }
                }
                .autoDispose(view.scope())
                .subscribe(searchSelection)

        // Clear the search
        view.optionsItemIntent
                .filter { it == R.id.clear }
                .autoDispose(view.scope())
                .subscribe { newState { copy(query = "", searchSelectionId = -1) } }

        // attachment menu - save
        view.attachmentMenuIntent
            .filter { (picked) -> picked == R.id.save }
            .filter {
                permissionManager.hasStorage().also {
                    if (!it) {
                        note { "not saved: no storage permission, asking" }
                        view.requestStoragePermission()
                    }
                }
            }
            .autoDispose(view.scope())
            .subscribe { (_, part) ->
                note { "saving attachment part ${part.id}, ${mime(part.type)}" }
                saveImage.execute(part.id) {
                    context.makeToast(
                        if (part.isImage() || part.isVideo()) R.string.gallery_toast_saved
                        else R.string.save_toast_downloads
                    )
                }
            }

        // attachment menu - share
        view.attachmentMenuIntent
            .filter { (picked) -> picked == R.id.share }
            .autoDispose(view.scope())
            .subscribe { (_, part) ->
                note { "sharing attachment part ${part.id}, ${mime(part.type)}" }
                navigator.shareFile(
                    MmsPartProvider().getUriForMmsPartId(context, part.id, part.getBestFilename()),
                    part.type
                )
            }

        // attachment menu - forward
        view.attachmentMenuIntent
            .filter { (picked) -> picked == R.id.forward }
            .autoDispose(view.scope())
            .subscribe { (_, part) ->
                note { "forwarding attachment part ${part.id}, ${mime(part.type)}" }
                navigator.showCompose("", listOf(part.getUri()))
            }

        // attachment menu - open externally
        view.attachmentMenuIntent
            .filter { (picked) -> picked == R.id.openExternally }
            .autoDispose(view.scope())
            .subscribe { (_, part) ->
                note { "opening attachment part ${part.id} in another app, ${mime(part.type)}" }
                navigator.viewFile(
                    MmsPartProvider().getUriForMmsPartId(context, part.id, part.getBestFilename()),
                    part.type
                )
            }

        // toggle the group sending mode and update the conversation saved value
        view.sendAsGroupIntent
            .observeOn(Schedulers.io())
            .withLatestFrom(conversation, state, Function3 { _, conversation, state ->
                note { "group sending set to ${!state.sendAsGroup}" }
                conversationRepo.updateSendAsGroup(conversation.id, !state.sendAsGroup)
                Unit
            })
            .autoDispose(view.scope())
            .subscribe()

        // Older messages load as the conversation is scrolled up to the oldest one shown, unless
        // it is shown whole already. A burst of scroll events while the next page is on its way
        // asks for the same date each time, which changes nothing.
        view.loadOlderMessagesIntent
                .withLatestFrom(conversation, messages, shownSince, Function4 { _, conversation, messages, since ->
                    Triple(conversation.id, messages.size, since)
                })
                .filter { (_, _, since) -> since > 0 }
                .observeOn(Schedulers.io())
                .map { (threadId, shown, _) -> messageRepo.getDateOfLatest(threadId, shown + MESSAGE_PAGE) }
                .autoDispose(view.scope())
                .subscribe(shownSince::onNext)

        // A search result older than the messages shown brings them back to it
        disposables += Observables.combineLatest(searchSelection.filter { id -> id != -1L }, shownSince)
                .observeOn(Schedulers.io())
                .mapNotNull { (id, since) -> messageRepo.getMessage(id)?.date?.takeIf { date -> date < since } }
                .subscribe(shownSince::onNext)

        // Scroll to search position. The last result is still held once the search is cleared, so
        // a screen rebuilt then (turned sideways) must not mark it and jump back to it
        searchSelection
                .filter { id -> id != -1L }
                .withLatestFrom(state) { id, state -> id to state.query }
                .filter { (_, query) -> query.isNotEmpty() }
                .map { (id, _) -> id }
                .doOnNext { id -> newState { copy(searchSelectionId = id) } }
                .autoDispose(view.scope())
                .subscribe(view::scrollToMessage)

        // Theme changes
        prefs.keyChanges
                .filter { key -> key.contains("theme") }
                .doOnNext { view.themeChanged() }
                .autoDispose(view.scope())
                .subscribe()

        // Attachment clicks: media opens in the gallery, anything else in the app that handles it
        view.messagePartClickIntent
                .observeOn(Schedulers.io())
                .mapNotNull { partId ->
                    messageRepo.getPart(partId) ?: run {
                        note { "attachment part $partId not found" }
                        null
                    }
                }
                .observeOn(AndroidSchedulers.mainThread())
                .autoDispose(view.scope())
                .subscribe { part ->
                    note { "attachment part ${part.id} opened, ${mime(part.type)}" }
                    when {
                        part.isImage() || part.isVideo() -> navigator.showMedia(part.id)
                        else -> navigator.viewFile(
                            MmsPartProvider().getUriForMmsPartId(context, part.id, part.getBestFilename()),
                            part.type
                        )
                    }
                }

        // Update the State when the message selected count changes
        view.messagesSelectedIntent
                .withLatestFrom(messages) { selectedMessageIds, messages ->
                    Pair(
                        selectedMessageIds,
                        messages.withIds(selectedMessageIds).any { it.hasNonWhitespaceText() }
                    )
                }
                .autoDispose(view.scope())
                .subscribe {
                    newState {
                        copy(
                            selectedMessages = it.first.size,
                            selectedMessage = it.first.singleOrNull(),
                            selectedMessagesHaveText = it.second,
                            editingMode = false
                        )
                    }
                }

        // cancel sending a delayed message
        view.cancelDelayedIntent
            // most important thing first - stop it from being sent, unless it has been
            .filter(messageRepo::endDelay)
            .doOnNext { note { "delayed message $it: cancel asked, alarm cancelled" } }
            .withLatestFrom(messages) { messageId, messages -> messages.withIds(listOf(messageId)) }
            .mapNotNull { messages -> messages.firstOrNull() }
            // copy text from copy of message being cancelled, without the signature it was saved with,
            // or sending it again would add the signature a second time
            .withLatestFrom(view.textChangedIntent) { message, typed ->
                // what was typed since the message was sent stays, after the cancelled text
                view.setDraft(listOf(message.getText(false).removeSignature(), typed.toString())
                    .filter { it.isNotBlank() }
                    .joinToString("\n"))
                message
            }
            .observeOn(Schedulers.io())
            .map { message ->
                // get attachments from copy of message and save locally to be attached to current
                // message. it's done this way because the original message is being deleted and
                // it's mms:// provider attachment uris will go away from
                // it's understood that images re-attached this way could be lower quality than the
                // originals because they may have been reduced to fit in the cancelled mms.
                // in, hopefully, rare cases they could become ridiculously low res if sent and
                // cancelled multiple times with other attachments that force them small.
                // but what can you do.
                message.getAttachments()
                    .mapNotNull { messagePart ->
                        try {
                            // get best name of attachment uri
                            val filename = messagePart.getBestFilename()

                            val (cacheFileUri, e) = FileUtils.createAndWrite(
                                context,
                                FileUtils.Location.Cache,
                                "$DELAY_CANCELLED_CACHED_ATTACHMENTS_FILE_PREFIX-" +
                                                    "${UUID.randomUUID()}/${filename}",
                                messagePart.type,
                                messagePart.getUri().getResourceBytes(context)
                            )
                            if (e is Exception)
                                throw e

                            Attachment(context, cacheFileUri)
                        } catch (e: Exception) {
                            noteFailure(e) { "keeping an attachment of the cancelled message" }
                            null
                        }
                    }
                    .let {
                        listOfAttachments ->
                        note { "cancelled message: ${listOfAttachments.size} attachments put back" }
                        newState { copy(attachments = listOfAttachments + attachments) }
                    }

                message.id
            }
            .autoDispose(view.scope())
            .subscribe { messageId ->
                // cancel/delete the message
                actionDelayedMessage.execute(
                    ActionDelayedMessage.Params(messageId, ActionDelayedMessage.Action.Cancel)
                )
            }

        // send a delayed message now
        view.sendDelayedNowIntent
            .autoDispose(view.scope())
            .subscribe { messageId ->
                note { "sending delayed message $messageId now" }
                actionDelayedMessage.execute(
                    ActionDelayedMessage.Params(messageId, ActionDelayedMessage.Action.Send)
                )
                playSentSound()
            }

        // resend a failed message
        view.resendIntent
            .withLatestFrom(messages) { messageId, messages -> messages.withIds(listOf(messageId)) }
            .mapNotNull { messages -> messages.firstOrNull() }
            .filter { message ->
                message.isFailedMessage().also { if (!it) note { "not resent: message ${message.id} has not failed" } }
            }
            .doOnNext { message ->
                note { "resending message ${message.id}" }
                sendExistingMessage.execute(message.id)
                playSentSound()
            }
            .autoDispose(view.scope())
            .subscribe()

        // Show the message details
        view.messageLinkAskIntent
            .autoDispose(view.scope())
            .subscribe { uri ->
                note { "link touched: asking before opening it" }
                newState { copy(dialog = ComposeDialog.OpenLink(uri)) }
            }

        // Show reaction details popup
        view.reactionClickIntent
            .withLatestFrom(messages, conversation) { messageId, messages, conv ->
                messages.withIds(listOf(messageId)).flatMap { message -> message.emojiReactions }.map { reaction ->
                    if (reaction.senderAddress.isEmpty()) {
                        return@map "${reaction.emoji} ${context.getString(R.string.reaction_you)}"
                    }
                    val contactName = conv.recipients
                        .firstOrNull { recipient ->
                            phoneNumberUtils.compare(recipient.address, reaction.senderAddress)
                        }
                        ?.let(displayNames::of)
                        ?: displayNames.number(reaction.senderAddress)
                    "${reaction.emoji} $contactName"
                }
            }
            .autoDispose(view.scope())
            .subscribe { reactions ->
                note { "showing ${reactions.size} reactions" }
                newState { copy(dialog = ComposeDialog.Reactions(reactions)) }
            }

        // Offer to react to messages
        prefs.reactions.asObservable()
            .autoDispose(view.scope())
            .subscribe { enabled -> newState { copy(reactions = enabled) } }

        // React to a message, or take back the reaction it already has
        view.reactionPickedIntent
            .withLatestFrom(state, conversation, messages) { (messageId, emoji), state, conversation, messages ->
                val target = messages.withIds(listOf(messageId)).firstOrNull()
                val reactable = state.reactable(messageId)
                if (target == null || reactable == null || !canSend(view)) return@withLatestFrom
                val addresses = conversation.recipients.map { it.address }
                val asGroup = addresses.size > 1 && state.sendAsGroup
                val removed = reactable.reaction == emoji
                val body = reactionText(target, emoji, removed, state, separate = addresses.size > 1 && !asGroup)
                note { "reacting to message ${target.id}: taken back=$removed, recipients=${addresses.size}" }
                sendNewMessage.execute(
                    SendNewMessage.Params(state.subscription?.subscriptionId ?: -1, conversation.id, addresses, body,
                        sendAsGroup = asGroup, reactionTo = target.id)
                )
                playSentSound()
                view.clearSelection()
            }
            .autoDispose(view.scope())
            .subscribe()

        // Set the current conversation
        Observable
                .combineLatest(
                        view.activityVisibleIntent.distinctUntilChanged(),
                        conversation.map { conversation -> conversation.id }.distinctUntilChanged())
                { visible, threadId ->
                    when (visible) {
                        true -> {
                            activeConversationManager.setActiveConversation(threadId)
                            markRead.execute(listOf(threadId))
                        }

                        false -> activeConversationManager.setActiveConversation(null)
                    }
                }
                .autoDispose(view.scope())
                .subscribe()

        // Save draft when the activity goes into the background
        view.activityVisibleIntent
                .filter { visible -> !visible }
                .withLatestFrom(conversation, BiFunction { _, conversation -> conversation.id })
                .observeOn(Schedulers.io())
                .withLatestFrom(view.textChangedIntent, state, Function3 { threadId, draftText, state ->
                    if (state.saveDraft) {
                        conversationRepo.saveDraft(
                            threadId,
                            if (draftText.isNotBlank()) draftText.toString()
                            else ""
                        )
                        note { if (draftText.isNotBlank()) "draft saved" else "draft cleared" }
                    } else {
                        note { "draft not saved: leaving to pick recipients" }
                    }

                    newState { copy(saveDraft = true) }
                })
                .autoDispose(view.scope())
                .subscribe()

        // Attach a photo from camera
        view.cameraIntent
                .autoDispose(view.scope())
                .subscribe {
                    newState { copy(attaching = false) }
                    view.requestCamera()
                }

        // pick a photo (specifically) from image provider apps
        view.attachImageFileIntent
            .doOnNext { newState { copy(attaching = false) } }
            .autoDispose(view.scope())
            .subscribe { view.requestGallery("image/*") }

        // pick any file from any provider apps
        view.attachAnyFileIntent
            .doOnNext { newState { copy(attaching = false) } }
            .autoDispose(view.scope())
            .subscribe { view.requestFile() }

        // Choose a time to schedule the message
        view.scheduleIntent
                .doOnNext { newState { copy(attaching = false) } }
                .autoDispose(view.scope())
                .subscribe { newState { copy(dialog = ComposeDialog.Schedule) } }

        view.scheduleAction
            .take(1)
            .doOnNext{ newState { copy(scheduling = false) } }
            .autoDispose(view.scope())
            .subscribe { newState { copy(dialog = ComposeDialog.Schedule) } }

        // Clear the dialog once it is gone, unless it has already been replaced by another one
        view.dialogDismissedIntent
                .autoDispose(view.scope())
                .subscribe { dismissed ->
                    newState { if (dialog == dismissed) copy(dialog = null) else this }
                }

        // an attachment was picked by the user
        Observable.merge(view.attachAnyFileSelectedIntent, view.inputContentIntent)
            .observeOn(Schedulers.io())
            .withLatestFrom(state) { uri, state ->
                Attachment(context, uri) to (state.subscription?.subscriptionId ?: -1)
            }
            .doOnNext { (attachment) ->
                note {
                    runCatching { "file picked: ${mime(attachment.getType(context))}, ${kb(attachment.getSize(context))}" }
                        .getOrDefault("file picked, type and size unreadable")
                }
            }
            .filter { (attachment, subId) -> fitsInMms(attachment, subId) }
            .observeOn(AndroidSchedulers.mainThread())
            .autoDispose(view.scope())
            .subscribe { (attachment) ->
                note { "file attached" }
                newState { copy(attachments = attachments + attachment, attaching = false) }
            }

        // Set the scheduled time
        view.scheduleSelectedIntent
                .filter { scheduled ->
                    (scheduled > System.currentTimeMillis()).also { future ->
                        if (!future) {
                            note { "schedule refused: the time picked is not in the future" }
                            context.makeToast(R.string.compose_scheduled_future)
                        }
                    }
                }
                .autoDispose(view.scope())
                .subscribe { scheduled ->
                    note { "message to be scheduled in ${(scheduled - System.currentTimeMillis()) / 60_000} minutes" }
                    newState { copy(scheduled = scheduled) }
                }

        // Attach a contact
        view.attachContactIntent
                .doOnNext { newState { copy(attaching = false) } }
                .autoDispose(view.scope())
                .subscribe { view.requestContact() }

        view.templateIntent
                .doOnNext { newState { copy(attaching = false) } }
                .map { Unit }
                .withLatestFrom(state) { _, state -> state.threadId }
                .autoDispose(view.scope())
                .subscribe { threadId -> view.showTemplatePicker(threadId) }

        // Contact was selected for attachment
        view.contactSelectedIntent
                .subscribeOn(Schedulers.io())
                .autoDispose(view.scope())
                .subscribe(
                    {
                        note { "contact picked, attaching its card" }
                        newState {
                            copy(attachments = attachments + Attachment(context, uri = it))
                        }
                    }
                ) { error ->
                    context.makeToast(R.string.compose_contact_error)
                    Timber.w(error)
                }

        // Detach an attachment
        view.attachmentDeletedIntent
                .autoDispose(view.scope())
                .subscribe {
                    note { "attachment removed" }
                    newState { copy(attachments = attachments - it) }

                    // if the attachment is backed by a local file, delete the file
                    it.removeCacheFile(context)
                }

        conversation
                .map { conversation -> conversation.id to conversation.draft }
                .distinctUntilChanged()
                .withLatestFrom(view.textChangedIntent) { (threadId, draft), text ->
                    Triple(threadId, draft, text.toString())
                }
                .autoDispose(view.scope())
                .subscribe { (threadId, draft, text) ->
                    // Text shared into a conversation takes the place of its draft when it is first
                    // shown. Its edits are saved as the draft from then on, and must not be undone.
                    if (threadId == renumberedThreadId) {
                        // Still the same conversation, being written in
                        renumberedThreadId = null
                        note { "message box left as it is: same conversation under a new id" }
                    } else if (text.isNotBlank() && text != filledText) {
                        // As when another recipient is added, which makes it another conversation
                        note { "message box left as it is: it holds something typed" }
                    } else if (sharedText.isNotBlank() && threadId != sharedTextThreadId) {
                        note { "message box filled with the shared text" }
                        fillMessage(view, sharedText)
                    } else {
                        note { "message box filled with the saved draft, there is one=${draft.isNotEmpty()}" }
                        fillMessage(view, draft)
                    }
                    sharedTextThreadId = threadId
                }

        // set canSend state depending on if there is text input or an attachment
        Observables.combineLatest(
            view.textChangedIntent,
            state
                .distinctUntilChanged { state -> state.attachments }
                .map { it.attachments.size }
        )
            .autoDispose(view.scope())
            .subscribe {
                newState {
                    copy(
                        canSend = (it.first.isNotBlank() || (it.second > 0))
                    )
                }
            }

        // Show the remaining character counter when necessary
        view.textChangedIntent
                .observeOn(Schedulers.computation())
                // counted as it will be sent, signature included
                .map { draft -> MessageTransaction.outgoingText(draft.toString(), prefs.signature.get(), prefs.unicode.get()).orEmpty() }
                .mapNotNull { text -> tryOrNull { SmsMessage.calculateLength(text, prefs.unicode.get()) } }
                .map { array ->
                    val messages = array[0]
                    val remaining = array[2]

                    when {
                        messages <= 1 && remaining > 10 -> ""
                        messages <= 1 && remaining <= 10 -> "$remaining"
                        else -> "$remaining / $messages"
                    }
                }
                .distinctUntilChanged()
                .autoDispose(view.scope())
                .subscribe { remaining -> newState { copy(remaining = remaining) } }

        // Cancel the scheduled time
        view.scheduleCancelIntent
                .autoDispose(view.scope())
                .subscribe { newState { copy(scheduled = 0) } }

        // Toggle to the next sim slot
        view.changeSimIntent
                .withLatestFrom(state, BiFunction { _, state ->
                    val subscription = sendingSim.next(state.subscription)
                    note {
                        "SIM switch: from subscription ${state.subscription?.subscriptionId} " +
                            "to ${subscription?.subscriptionId}"
                    }

                    if (subscription != null) {
                        val vibrator = context.getSystemService<Vibrator>()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            vibrator?.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
                        } else {
                            // The only way before Android 8
                            @Suppress("DEPRECATION")
                            vibrator?.vibrate(40)
                        }
                        context.makeToast(context.getString(R.string.compose_sim_changed_toast,
                                subscription.simSlotIndex + 1, subscription.displayName))

                        pickedSim.onNext(Optional(subscription))
                        // A new message has its recipients once sent
                        if (!state.editingMode) sendingSim.keep(state.threadId, subscription)
                    }
                })
                .autoDispose(view.scope())
                .subscribe()

        // speech recognition button clicked
        view.speechRecogniserIntent
            .autoDispose(view.scope())
            .subscribe { view.startSpeechRecognition() }

        // shade clicked
        view.shadeIntent
            .autoDispose(view.scope())
            .subscribe { newState { copy(attaching = false) } }

        // starting or stopping (change state) of audio message ui
        state
            .distinctUntilChanged { state -> state.audioMsgRecording }
            .skip(1)    // skip initial value
            .autoDispose(view.scope())
            .subscribe {
                // stop any audio playback (ie from mms attachment or audio recorder)
                AppMediaPlayer.reset()
                note { if (it.audioMsgRecording) "voice recorder opened" else "voice recorder closed" }

                // if leaving audio recording mode
                if (!it.audioMsgRecording) {
                    // ensure recording stopped and delete any recording file
                    FileUtils.deleteFile(MediaRecorderManager.stopRecording())
                    view.recordAudioStartStopRecording.onNext(false)
                }
            }

        // starting or stopping the recording of audio
        view.recordAudioStartStopRecording
            .autoDispose(view.scope())
            .subscribe { start ->
                // if start recording
                if (start == true) {
                    view.recordAudioPlayerVisible.onNext(false)  // hide audio player

                    // create bluetooth mic device manager
                    bluetoothMicManager?.close()
                    bluetoothMicManager = BluetoothMicManager(
                        context,
                        object : BluetoothMicManager.Callbacks {
                            override fun onNoDeviceFound() {
                                // no bluetooth sco device found, use built-in mic
                                note { "no bluetooth mic, using the phone's" }
                                this.onConnected(null)
                            }
                            override fun onDeviceFound(device: AudioDeviceInfo?) {
                                // show bluetooth placeholder until bluetooth connected
                                note { "bluetooth mic found, connecting" }
                                view.recordAudioMsgRecordVisible.onNext(false)
                            }
                            override fun onConnecting(device: AudioDeviceInfo?) { /* nothing */ }
                            override fun onConnected(device: AudioDeviceInfo?) {
                                // show record button and chronometer, hide bluetooth placeholder
                                view.recordAudioMsgRecordVisible.onNext(true)
                                MediaRecorderManager.startRecording(context, device)
                                note {
                                    "recording started=${MediaRecorderManager.isRecording}, " +
                                        "bluetooth mic=${device != null}"
                                }
                                view.recordAudioChronometer.onNext(true)  // start chronometer
                            }
                            override fun onDisconnected(device: AudioDeviceInfo?) {
                                // if bluetooth disconnects, stop recording
                                if (device != null) {
                                    note { "bluetooth mic disconnected, stopping the recording" }
                                    view.recordAudioRecord.onNext(
                                        MicInputCloudView.ViewState.PAUSED_STATE
                                    )
                                }
                            }
                        }
                    )
                    bluetoothMicManager?.startBluetoothDevice()
                } else {
                    // stop recording
                    bluetoothMicManager?.close()
                    view.recordAudioChronometer.onNext(false)  // stop chronometer
                    MediaRecorderManager.stopRecording()
                    note { "recording stopped, ${MediaRecorderManager.duration} ms" }
                }
            }

        // record an audio message menu item or main mic icon
        view.recordAnAudioMessage
            // Asked before the recorder opens, which comes back here once granted
            .filter {
                permissionManager.hasRecordAudio()
                    .also { granted ->
                        if (!granted) {
                            note { "not recording: no microphone permission, asking" }
                            view.requestRecordAudioPermission()
                        }
                    }
            }
            .autoDispose(view.scope())
            .subscribe {
                view.recordAudioStartStopRecording.onNext(true)  // start recording
                newState { copy( attaching = false, audioMsgRecording = true) }
            }

        // A rotation brings a new screen to an open recorder, which it shows as it stands
        view.activityVisibleIntent
            .filter { visible -> visible }
            .take(1)
            .withLatestFrom(state) { _, state -> state.audioMsgRecording }
            .filter { open -> open }
            .autoDispose(view.scope())
            .subscribe {
                view.recordAudioChronometer.onNext(MediaRecorderManager.isRecording)
                view.recordAudioPlayerVisible.onNext(!MediaRecorderManager.isRecording)
            }

        // abort recording audio message button
        view.recordAudioAbort
            .observeOn(Schedulers.io())
            .autoDispose(view.scope())
            .subscribe { newState { copy( audioMsgRecording = false) } }

        // main record/stop recording audio message button
        view.recordAudioRecord
            .autoDispose(view.scope())
            .subscribe {
                if (it == MicInputCloudView.ViewState.PAUSED_STATE) {
                    view.recordAudioStartStopRecording.onNext(false)  // stop recording
                    view.recordAudioPlayerVisible.onNext(true)  // show audio player
                } else {  // state = start recording
                    FileUtils.deleteFile(MediaRecorderManager.uri)  // delete old recording file
                    view.recordAudioStartStopRecording.onNext(true)  // start new recording
                }
            }

        // attach recorded audio message button
        view.recordAudioAttach
            .autoDispose(view.scope())
            .subscribe {
                MediaRecorderManager.stopRecording()

                note { "attaching the recording, ${MediaRecorderManager.duration} ms" }

                try {
                    // create new filename for recorded file because leaving the recording ui
                    // will delete the original filename as a catch-all to not leave orphaned files
                    val (newUri, e) = FileUtils.create(
                        FileUtils.Location.Cache,
                        context,
                        "$AUDIO_FILE_PREFIX-${UUID.randomUUID()}$AUDIO_FILE_SUFFIX",
                        ""
                    )
                    if (e is Exception)
                        throw e

                    // rename recorded file to new name
                    FileUtils.renameTo(MediaRecorderManager.uri, newUri)

                    // attach newly named file to message
                    newState {
                        copy(
                            audioMsgRecording = false,
                            attachments = attachments + Attachment(context, newUri)
                        )
                    }
                }
                catch (e: Exception) {
                    noteFailure(e) { "attaching the recording" }
                }
            }

        // audio recording player play/pause button
        view.recordAudioPlayerPlayPause
            .autoDispose(view.scope())
            .subscribe {
                note { "recording playback button, player was $it" }
                when (it) {
                    AppMediaPlayer.PlayingState.Paused ->
                        view.recordAudioPlayerConfigUI.onNext(
                            AppMediaPlayer.PlayingState.Playing
                        )
                    AppMediaPlayer.PlayingState.Playing ->
                        view.recordAudioPlayerConfigUI.onNext(
                            AppMediaPlayer.PlayingState.Paused
                        )
                    else -> {
                        if (MediaRecorderManager.uri == Uri.EMPTY) note { "no recording to play" }
                        if (MediaRecorderManager.uri != Uri.EMPTY) {
                            AppMediaPlayer.setOnErrorListener { _, what, extra ->
                                note { "recording playback failed: $what, $extra" }
                                false
                            }
                            AppMediaPlayer.setOnPreparedListener {
                                view.recordAudioPlayerConfigUI.onNext(
                                    AppMediaPlayer.PlayingState.Playing
                                )
                            }
                            AppMediaPlayer.setOnCompletionListener {
                                view.recordAudioPlayerConfigUI.onNext(
                                    AppMediaPlayer.PlayingState.Stopped
                                )
                            }

                            // start the media player play sequence
                            AppMediaPlayer.setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .build()
                            )

                            AppMediaPlayer.reset()

                            AppMediaPlayer.setDataSource(context, MediaRecorderManager.uri)

                            AppMediaPlayer.prepareAsync()
                        }
                    }
                }
            }

        // Send a message when the send button is clicked, and disable editing mode if it's enabled
        view.sendIntent
            // The screen may have been rebuilt in the middle of one
            .doOnSubscribe { sendInProgress.set(false) }
            // Dropped below without a conversation, which would leave it in progress
            .filter { conversation.hasValue() && sendInProgress.compareAndSet(false, true) }
            .observeOn(Schedulers.io())
            .doOnNext { note { "send asked" } }
            .withLatestFrom(
                view.textChangedIntent,
                state,
                conversation,
                selectedChips,
                Function5 { _, body, state, conversation, chips ->
                    if (body.isBlank() && state.attachments.isEmpty()) {
                        note { "not sent: nothing to send" }
                        return@Function5 false
                    }
                    if (!canSend(view)) return@Function5 false

                    val delay = when (prefs.sendDelay.get()) {
                        Preferences.SEND_DELAY_SHORT -> 3000
                        Preferences.SEND_DELAY_MEDIUM -> 5000
                        Preferences.SEND_DELAY_LONG -> 10000
                        else -> 0
                    }

                    if ((delay != 0 || state.scheduled != 0L) && !permissionManager.hasExactAlarms()) {
                        note { "not sent: exact alarms not allowed, needed for delay=$delay ms or a schedule" }
                        newState { copy(dialog = ComposeDialog.ExactAlarms(state.scheduled != 0L)) }
                        return@Function5 false
                    }

                    val subId = state.subscription?.subscriptionId ?: -1
                    val conversationId = (conversation.id)
                    if (state.editingMode) pickedSim.value?.value?.let { sim -> sendingSim.keep(conversationId, sim) }
                    val addresses = when (conversation.recipients.isNotEmpty()) {
                        true -> conversation.recipients.map { it.address }
                        false -> chips.map { chip -> chip.address }
                    }
                    val sendAsGroup = ((addresses.size > 1) && state.sendAsGroup)

                    var scheduled = false

                    when {
                        // Scheduling a message
                        state.scheduled != 0L -> {
                            note {
                                "scheduling: in ${(state.scheduled - System.currentTimeMillis()) / 60_000} minutes, " +
                                    "subscription $subId, recipients=${addresses.size}, group=$sendAsGroup, " +
                                    "attachments=${state.attachments.size}"
                            }
                            addScheduledMessage.execute(
                                AddScheduledMessage.Params(
                                    state.scheduled,
                                    subId,
                                    addresses,
                                    sendAsGroup,
                                    body.toString(),
                                    state.attachments.map { it.uri },
                                    conversationId
                            )
                        ).also {
                            newState { copy(scheduled = 0) }
                            showScheduledToast = true
                        }

                            scheduled = true
                        }

                        // send message
                        else -> {
                            // A plain SMS shows at once, ahead of the provider writing it
                            val pending = addresses.singleOrNull()
                                ?.takeIf { delay == 0 && state.attachments.isEmpty() && conversationId != 0L }
                                ?.let { address ->
                                    messageRepo.outgoingSmsPreview(subId, conversationId, address, body.toString())
                                }
                            pending?.let { message ->
                                AndroidSchedulers.mainThread().scheduleDirect {
                                    message.id = --lastPendingId
                                    pendingMessages.onNext(pendingMessages.value.orEmpty() + message)
                                }
                            }
                            note {
                                "sending: subscription $subId, recipients=${addresses.size}, group=$sendAsGroup, " +
                                    "delay=$delay ms, attachments=${state.attachments.size}, " +
                                    "shown ahead=${pending != null}"
                            }
                            sendNewMessage.execute(
                                // The conversation this was written in, so the message joins it
                                // rather than whichever one the addresses resolve to next.
                                SendNewMessage.Params(subId, conversationId, addresses,
                                    body.toString(), sendAsGroup, state.attachments.toList(), delay)
                            ) {
                                // Written by now, or never to be: either way no longer pending
                                pending?.let { message ->
                                    pendingMessages.onNext(pendingMessages.value.orEmpty() - message)
                                }
                            }
                            playSentSound()
                        }
                    }

                    isSharedContentSent = true

                    // clear the current message ready for new message composition
                    view.clearCurrentMessageIntent.onNext(false)

                    scheduled
                })
            .observeOn(AndroidSchedulers.mainThread())
            .doOnNext { _ ->
                sendInProgress.set(false)
                view.focusMessage()

                if (showScheduledToast) {
                    context.makeToast(R.string.compose_scheduled_toast)
                    showScheduledToast = false
                }
            }
            .autoDispose(view.scope())
            .subscribe()

        // Navigate back
        view.optionsItemIntent
                .filter { it == android.R.id.home }
                .map { }
                .mergeWith(view.backPressedIntent)
                .withLatestFrom(state, BiFunction { _, state ->
                    when {
                        state.selectedMessages > 0 -> view.clearSelection()
                        // Closing the recorder stops the microphone and drops the recording
                        state.audioMsgRecording -> newState { copy(audioMsgRecording = false) }
                        else -> newState { copy(hasError = true) }
                    }
                })
                .autoDispose(view.scope())
                .subscribe()

        // Delete the message
        // The ids come from the dialog itself, not from the adapter's selection: that selection is
        // gone if the screen was rebuilt while the dialog was up, and confirming would delete nothing.
        view.confirmDeleteIntent
                .withLatestFrom(conversation, BiFunction { messages: List<Long>, conversation: Conversation ->
                    deleteMessages.execute(DeleteMessages.Params(messages, conversation.id))
                    Unit
                })
                .autoDispose(view.scope())
                .subscribe { view.clearSelection() }

        // clear the current message schedule, text and attachments
        view.clearCurrentMessageIntent
            .observeOn(AndroidSchedulers.mainThread())
            .withLatestFrom(state, BiFunction { removeCacheFiles, state ->
                // remove attachments cache files if they exist and flagged to do so
                if (removeCacheFiles) {
                    note { "text, attachments and schedule cleared by the user" }
                    state.attachments.forEach { it.removeCacheFile(context) }
                }

                fillMessage(view, "")
                newState {
                    copy(
                        editingMode = false,
                        attachments = listOf(),
                        scheduled = 0,
                    )
                }
            })
            .autoDispose(view.scope())
            .subscribe()
    }

    private fun fillMessage(view: ComposeView, text: String) {
        filledText = text
        view.setDraft(text)
    }

    /** Whether messages can be sent, asking for what is missing where they cannot */
    private fun canSend(view: ComposeView): Boolean = when {
        !permissionManager.isDefaultSms() -> {
            note { "not sent: not the default SMS app, asking to be" }
            view.requestDefaultSms()
            false
        }
        !permissionManager.hasSendSms() -> {
            note { "not sent: no permission to send SMS, asking" }
            view.requestSmsPermission()
            false
        }
        else -> true
    }

    /** The SMS reacting to [target] with [emoji], or taking it back */
    private fun reactionText(target: Message, emoji: String, removed: Boolean, state: ComposeState, separate: Boolean): String {
        val wording = context.getString(if (removed) R.string.reaction_removed else R.string.snippet_reaction)
        val text = target.getText(false)
        if (text.isNotBlank()) {
            return if (removed) ReactionText.removed(wording, emoji, text) else ReactionText.added(wording, emoji, text)
        }

        val attachment = target.getAttachments().first()
        val name = when {
            attachment.isImage() -> context.getString(R.string.snippet_picture)
            attachment.isVideo() -> context.getString(R.string.snippet_video)
            attachment.isAudio() -> context.getString(R.string.snippet_audio)
            attachment.isVCard() -> context.getString(R.string.snippet_contact_card)
            else -> attachment.getBestFilename()
        }
        // Each one getting the message on their own has other messages with me than those here
        val place = state.messages?.second.orEmpty()
            .dropWhile { it.id != target.id }
            .count { it.isOnlyMedia() }
            .takeUnless { separate }
        return if (removed) ReactionText.removedFromMedia(wording, emoji, name, place)
            else ReactionText.addedToMedia(wording, emoji, name, place)
    }

    private fun String.removeSignature(): String {
        val signature = prefs.signature.get()
        return when {
            signature.isEmpty() -> this
            this == signature -> ""
            else -> removeSuffix("\n$signature")
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (unlockedHere) hiddenAccess.close()
        sentSoundPool.release()
        // Leaving the screen in any other way must not leave the microphone on either; an unsent
        // recording is left to the cache clean-up
        MediaRecorderManager.stopRecording()
    }

    /**
     * Whether [attachment] can go in an MMS on [subId]: anything but a video too long to be brought
     * down to size, which is turned away with the longest one that would fit
     */
    private fun fitsInMms(attachment: Attachment, subId: Int): Boolean {
        if (!attachment.isVideo(context)) return true

        val maxDuration = messageRepo.getMaxVideoDuration(subId)
        val duration = attachment.getDuration(context) ?: 0
        if (duration <= maxDuration) return true

        note {
            "video refused: ${duration / 1000} s, longest that fits ${maxDuration / 1000} s, subscription $subId"
        }

        newState { copy(dialog = ComposeDialog.VideoTooLong((maxDuration / 1000).toInt())) }
        return false
    }

    /**
     * Shares [text] as it is, or as a file when it is too long for one app to hand to another
     */
    private fun shareText(text: String) {
        if (text.length <= MAX_SHARED_TEXT_LENGTH) {
            note { "sharing as text" }
            navigator.shareText(text)
            return
        }

        val date = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.getDefault()).format(System.currentTimeMillis())
        val (uri, e) = FileUtils.createAndWrite(
            context,
            FileUtils.Location.Cache,
            "$SAVED_MESSAGE_TEXT_FILE_PREFIX$date.txt",
            ContentType.TEXT_PLAIN,
            text.toByteArray()
        )

        if (e is Exception) {
            Timber.e(e, "Error writing to messages text cache file")
            context.makeToast(R.string.messages_text_share_file_error, Toast.LENGTH_LONG)
        } else {
            note { "too long to share as text, shared as a file" }
            navigator.shareFile(
                FileProvider.getUriForFile(context, "${context.packageName}.messagesText", uri.toFile()),
                ContentType.TEXT_PLAIN
            )
        }
    }

    /**
     * The messages with these ids, in the order of the conversation
     */
    private fun List<Message>.withIds(ids: Collection<Long>): List<Message> {
        return filter { message -> message.id in ids }
    }

    companion object {
        /** Messages loaded at a time: several screens of them, and cheap to read again on every change */
        private const val MESSAGE_PAGE = 200

        /** Well under the megabyte Android lets one app hand to another at once */
        private const val MAX_SHARED_TEXT_LENGTH = 100_000
    }

}
