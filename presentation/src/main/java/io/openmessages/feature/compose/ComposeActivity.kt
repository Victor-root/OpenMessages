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

import android.Manifest
import android.animation.LayoutTransition
import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.ContextThemeWrapper
import android.view.DragEvent.ACTION_DRAG_ENDED
import android.view.DragEvent.ACTION_DRAG_EXITED
import android.view.DragEvent.ACTION_DROP
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.os.BundleCompat
import androidx.core.view.WindowCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.iterator
import androidx.core.view.updateLayoutParams
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import autodispose2.ObservableSubscribeProxy
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.jakewharton.rxbinding4.view.clicks
import com.jakewharton.rxbinding4.widget.textChanges
import io.openmessages.common.AppMediaPlayer
import dagger.android.AndroidInjection
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.ViewModelFactory
import io.openmessages.common.base.ThemedActivity
import io.openmessages.common.glass.GLASS_BAR_GAP_DP
import io.openmessages.common.glass.GlassDrawable
import io.openmessages.common.glass.GlassLook
import io.openmessages.common.glass.GlassPanelEdge
import io.openmessages.common.glass.StatusBarScrim
import io.openmessages.common.glass.asGlassButton
import io.openmessages.common.glass.floatAsGlassBar
import io.openmessages.common.glass.setGlassBackground
import io.openmessages.common.glass.setGlassBarMargins
import io.openmessages.common.glass.wrapInGlassSource
import io.openmessages.common.hidden.DeviceUnlock
import io.openmessages.common.hidden.hideDialog
import io.openmessages.common.journal.TouchWatch
import io.openmessages.common.util.DateFormatter
import io.openmessages.common.util.DialogHost
import io.openmessages.common.util.extensions.applyInsetBottomMargin
import io.openmessages.common.util.extensions.applyInsetMargins
import io.openmessages.common.util.extensions.autoScrollToStart
import io.openmessages.common.util.extensions.applyInsetPadding
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.getColorCompat
import io.openmessages.common.util.extensions.hideKeyboard
import io.openmessages.common.util.extensions.keepRowsForReuse
import io.openmessages.common.util.extensions.launchOrTell
import io.openmessages.common.util.extensions.makeToast
import io.openmessages.common.util.extensions.resolveThemeAttribute
import io.openmessages.common.util.extensions.resolveThemeColor
import io.openmessages.common.util.extensions.scrapViews
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.common.util.extensions.setPadding
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.util.extensions.setVisible
import io.openmessages.common.util.extensions.showKeyboard
import io.openmessages.common.util.extensions.themeButtons
import io.openmessages.common.util.extensions.tintTextHandles
import io.openmessages.common.widget.MenuCard
import io.openmessages.common.widget.MicInputCloudView
import io.openmessages.common.widget.TextInputDialog
import io.openmessages.databinding.ConversationMenuBinding
import io.openmessages.databinding.ConversationRecipientListItemBinding
import io.openmessages.extensions.mapNotNull
import io.openmessages.extensions.isImage
import io.openmessages.extensions.isVideo
import io.openmessages.feature.blocking.BlockingDialog
import io.openmessages.feature.compose.editing.ChipsAdapter
import io.openmessages.feature.contacts.ContactsActivity
import io.openmessages.feature.settings.ThemePickerDialog
import io.openmessages.feature.templates.TemplatesActivity
import io.openmessages.manager.MediaRecorderManager
import io.openmessages.model.Attachment
import io.openmessages.model.Conversation
import io.openmessages.model.MmsPart
import io.openmessages.model.Recipient
import io.openmessages.databinding.ComposeActivityBinding
import io.openmessages.databinding.ComposeAttachSheetBinding
import io.openmessages.util.DisplayNames
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.openmessages.util.noteFailure
import io.openmessages.util.tryOrNull
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.disposables.Disposable
import io.reactivex.rxjava3.schedulers.Schedulers
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject


class ComposeActivity : ThemedActivity(), ComposeView {

    // The message box sits at the bottom, so the conversation stays clear of the navigation bar
    override val extendsBehindNavigationBar = false

    override fun onApplyEdgeToEdgeInsets(top: Int, bottom: Int) {
        if (isGlass && isEdgeToEdge()) {
            extendGlassBehindSystemBars(top, bottom)
            return
        }
        super.onApplyEdgeToEdgeInsets(top, bottom)
        // The full-screen editor covers the toolbar, so its own bar keeps clear of the status bar
        if (isEdgeToEdge()) binding.fullscreenEditor.applyInsetPadding(top = top)
    }

    /** The messages run on behind both bars, and what floats over them keeps clear of the bars */
    private fun extendGlassBehindSystemBars(top: Int, bottom: Int) = with(binding) {
        contentView.applyInsetPadding(left = sideInsetLeft, right = sideInsetRight)
        toolbar.applyInsetMargins(top = top)
        statusBarScrim?.setBarHeight(top)
        messageBackground.applyInsetBottomMargin(bottom)
        noValidRecipients.applyInsetBottomMargin(bottom)
        audioMsgBackground.applyInsetPadding(bottom = bottom)
        fullscreenEditor.applyInsetPadding(top = top, bottom = bottom)
    }

    private var statusBarScrim: StatusBarScrim? = null

    /** The toolbar and the message bar float over the messages, which run on behind them */
    @RequiresApi(Build.VERSION_CODES.S)
    override fun layOutGlass(content: ViewGroup): View = with(binding) {
        val context = root.context
        val messages = messageList.wrapInGlassSource()
        messages.updateLayoutParams<ConstraintLayout.LayoutParams> {
            topToBottom = ConstraintLayout.LayoutParams.UNSET
            topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            bottomToTop = ConstraintLayout.LayoutParams.UNSET
            bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            bottomMargin = 0
        }
        messageList.clipToPadding = false
        toolbar.floatAsGlassBar(messages, glassTint)

        val field = GlassLook.text(22.dpToPx(context).toFloat())
        messageBackground.setGlassBackground(messages, field)
        listOf(attach, send, scheduledSend, recordAudioMsg).forEach { button -> button.asGlassButton(messages, 12) }
        speechToTextIconBorder.asGlassButton(messages, 39)
        listOf(counter, noValidRecipients).forEach { text -> text.setGlassBackground(messages, field, glassTint) }

        // As wide as what it says, in the narrow room over the send button
        counter.updateLayoutParams { width = ViewGroup.LayoutParams.WRAP_CONTENT }
        counter.setPadding(left = 6.dpToPx(context), top = 2.dpToPx(context), right = 6.dpToPx(context), bottom = 2.dpToPx(context))

        noValidRecipients.setPadding(left = 20.dpToPx(context), right = 20.dpToPx(context))

        sendAsGroupBackground.updateLayoutParams<ViewGroup.MarginLayoutParams> { setGlassBarMargins(context) }
        sendAsGroupBackground.setGlassBackground(messages, field, glassTint)
        reactionBar.card.setGlassBackground(messages, GlassLook.text(24.dpToPx(context).toFloat()))
        sendAsGroupBackground.clipToOutline = true
        sendAsGroupShadow.background = null
        titleBarShadow.isVisible = false

        audioMsgBackground.setGlassBackground(messages,
            GlassLook.panel(GlassPanelEdge.TOP, 20.dpToPx(context).toFloat()), resolveThemeColor(android.R.attr.windowBackground))

        val scrim = StatusBarScrim(context)
        contentView.addView(scrim, ConstraintLayout.LayoutParams(ConstraintLayout.LayoutParams.MATCH_PARENT, 0))
        statusBarScrim = scrim

        contentView.viewTreeObserver.addOnPreDrawListener(::leaveRoomForGlass)
        root
    }

    /**
     * Keeps the first and last messages clear of what floats over them, whose height follows the
     * text typed, the attachments and the keyboard. False when they have to be laid out again first.
     */
    private fun leaveRoomForGlass(): Boolean = with(binding) {
        val bar = listOf(messageBackground, noValidRecipients).firstOrNull { it.isVisible }
        val top = headerBottom() + GLASS_BAR_GAP_DP.dpToPx(root.context)
        val bottom = if (bar == null) 0 else contentView.height - bar.top + BAR_TO_MESSAGES_DP.dpToPx(root.context)
        if (messageList.paddingTop == top && messageList.paddingBottom == bottom) return true
        messageList.setPadding(top = top, bottom = bottom)
        false
    }

    private fun headerBottom() =
        with(binding) { if (sendAsGroupBackground.isVisible) sendAsGroupBackground else toolbar }.bottom

    /** Has the emojis follow the bubble they are for as it moves, out of sight along with it */
    private fun placeReactionBar(): Boolean = with(binding) {
        val message = shownReactable ?: return true
        val body = messageList.children
            .firstOrNull { row ->
                val holder = messageList.getChildViewHolder(row)
                holder.bindingAdapter === messageAdapter &&
                        messageAdapter.getItemOrNull(holder.bindingAdapterPosition)?.id == message.id
            }
            ?.findViewById<View>(R.id.body)
        if (body == null) reactionBar.leave()
        else reactionBar.placeBy(body, message.isMe, headerBottom(), messageBackground.top)
        true
    }

    private var shownReactable: ReactableMessage? = null

    @Inject lateinit var composeAttachmentAdapter: ComposeAttachmentAdapter
    @Inject lateinit var chipsAdapter: ChipsAdapter
    @Inject lateinit var dateFormatter: DateFormatter
    @Inject lateinit var displayNames: DisplayNames
    @Inject lateinit var messageAdapter: MessagesAdapter
    @Inject lateinit var scheduledMessagesAdapter: ScheduledMessagesAdapter
    @Inject lateinit var navigator: Navigator
    @Inject lateinit var viewModelFactory: ViewModelFactory
    @Inject lateinit var blockingDialog: BlockingDialog

    private lateinit var binding: ComposeActivityBinding

    /** Modern attachment picker: a bottom sheet opened by the "+" button. */
    private val attachSheetBinding by lazy { ComposeAttachSheetBinding.inflate(layoutInflater) }
    // Held as the delegate rather than a plain `by lazy` so onDestroy can ask whether the sheet was
    // ever opened: reading it there would otherwise inflate the layout and build a dialog to throw
    // straight away, on every conversation the user closes without touching the "+" button.
    private val attachSheetDelegate = lazy {
        // The app runs on a Theme.AppCompat base; Material's BottomSheetDialog needs a Material
        // context, so wrap the activity the same way the other Material components here do.
        // Down behind the navigation bar from Android 8, the first that draws dark buttons on a light
        // bar; before that it stops above the bar, whose buttons could only be light.
        BottomSheetDialog(
            ContextThemeWrapper(this, R.style.Theme_OpenMessages_Material3Context),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) R.style.ThemeOverlay_OpenMessages_EdgeToEdgeSheet else 0
        ).apply {
            setContentView(attachSheetBinding.root)
            TouchWatch.watch(this)
            // The sheet opens over a keyboard that is on its way out, and a window that makes room
            // for a keyboard is measured when it appears rather than when the keyboard finally
            // goes. It was therefore given the height the screen had while the keyboard was still
            // up, and kept it: the sheet sat marooned in mid-screen with the dimmed conversation
            // showing underneath where the keyboard used to be. It asks for the keyboard to be put
            // away as it opens, and for its own height to take no notice of the keyboard either
            // way.
            window?.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            )
            // Dragging down closes rather than snapping back to the half-open height, which for a
            // seven-item menu is only ever a truncated version of the same thing.
            behavior.skipCollapsed = true
            setOnShowListener {
                // The sheet's own frame wears our rounded background, so it reaches down through the
                // room the frame keeps for the navigation bar instead of leaving a dimmed band there
                findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                    ?.let(::paintAttachSheet)
                window?.let { sheetWindow ->
                    WindowCompat.getInsetsController(sheetWindow, sheetWindow.decorView).isAppearanceLightNavigationBars =
                        colors.useDarkSystemBarIcons(this@ComposeActivity.resolveThemeColor(android.R.attr.windowBackground))
                    // Nor the veil the system lays behind the buttons, which showed as a band of
                    // another shade under the sheet
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) sheetWindow.isNavigationBarContrastEnforced = false
                }
                // Open at full height. The default is a peek height derived from the screen, which in
                // landscape is shorter than the two rows and cut the options off at the screen edge.
                // Set on every show: BottomSheetDialog.onStart() puts the sheet back to collapsed.
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
    }
    private val attachSheet by attachSheetDelegate

    private fun paintAttachSheet(sheet: View) {
        val screen = glassSource
        when {
            screen == null || !isGlass -> sheet.background = ContextCompat.getDrawable(this, R.drawable.bg_bottom_sheet)
            // Shown again, it already has it
            sheet.background !is GlassDrawable -> sheet.setGlassBackground(screen,
                GlassLook.panel(GlassPanelEdge.TOP, 20.dpToPx(this).toFloat()), resolveThemeColor(android.R.attr.windowBackground))
        }
    }

    override val activityVisibleIntent: Subject<Boolean> = PublishSubject.create()
    override val chipsSelectedIntent: Subject<HashMap<String, String?>> = PublishSubject.create()
    override val chipDeletedIntent: Subject<Recipient> by lazy { chipsAdapter.chipDeleted }
    override val menuReadyIntent: Observable<Unit> = menu.map { }
    override val optionsItemIntent: Subject<Int> = PublishSubject.create()
    override val attachmentMenuIntent: Subject<Pair<Int, MmsPart>> = PublishSubject.create()
    override val scheduleAction: Subject<Boolean> = PublishSubject.create()
    override val sendAsGroupIntent by lazy { binding.sendAsGroupSwitch.clicks() }
    override val messagePartClickIntent: Subject<Long> by lazy { messageAdapter.partClicks }
    override val messagesSelectedIntent by lazy { messageAdapter.selectionChanges }
    override val cancelDelayedIntent: Subject<Long> by lazy { messageAdapter.cancelSendingClicks }
    override val sendDelayedNowIntent: Subject<Long> by lazy { messageAdapter.sendNowClicks }
    override val resendIntent: Subject<Long> by lazy { messageAdapter.resendClicks }
    override val attachmentDeletedIntent: Subject<Attachment> by lazy { composeAttachmentAdapter.attachmentDeleted }
    override val textChangedIntent by lazy { binding.message.textChanges() }
    // The attach options live in a bottom sheet now (attachSheet); each item feeds its intent below.
    override val cameraIntent: Subject<Unit> = PublishSubject.create()
    override val attachImageFileIntent: Subject<Unit> = PublishSubject.create()
    override val attachAnyFileIntent: Subject<Unit> = PublishSubject.create()
    override val scheduleIntent: Subject<Unit> = PublishSubject.create()
    override val attachContactIntent: Subject<Unit> = PublishSubject.create()
    override val templateIntent: Subject<Unit> = PublishSubject.create()
    override val attachAnyFileSelectedIntent: Subject<Uri> = PublishSubject.create()
    override val contactSelectedIntent: Subject<Uri> = PublishSubject.create()
    override val inputContentIntent by lazy { binding.message.inputContentSelected }
    override val scheduleSelectedIntent: Subject<Long> = PublishSubject.create()
    override val dialogDismissedIntent: Subject<ComposeDialog> = PublishSubject.create()
    override val changeSimIntent by lazy { binding.sim.clicks() }
    override val scheduleCancelIntent by lazy { binding.scheduledCancel.clicks() }
    override val sendIntent by lazy {  Observable.merge(binding.send.clicks(), binding.scheduledSend.clicks()) }
    override val backPressedIntent: Subject<Unit> = PublishSubject.create()
    override val confirmDeleteIntent: Subject<List<Long>> = PublishSubject.create()
    override val confirmDeleteConversationIntent: Subject<Long> = PublishSubject.create()
    override val confirmHideConversationIntent: Subject<Long> = PublishSubject.create()
    override val hiddenUnlockedIntent: Subject<Boolean> = PublishSubject.create()
    override val clearCurrentMessageIntent: Subject<Boolean> = PublishSubject.create()
    override val messageLinkAskIntent: Subject<Uri> by lazy { messageAdapter.messageLinkClicks }
    override val reactionClickIntent: Subject<Long> by lazy { messageAdapter.reactionClicks }
    override val reactionPickedIntent: Observable<String> by lazy { binding.reactionBar.picks }
    override val scheduledMessageClickIntent: Subject<Long> by lazy { scheduledMessagesAdapter.clicks }
    override val speechRecogniserIntent by lazy { binding.speechToTextIcon.clicks() }
    override val shadeIntent by lazy { binding.shadeBackground.clicks() }
    override val loadOlderMessagesIntent: Subject<Unit> = PublishSubject.create()
    override val conversationMenuIntent: Subject<ConversationMenuAction> = PublishSubject.create()
    override val conversationNameIntent: Subject<String> = PublishSubject.create()
    override val recordAudioStartStopRecording: Subject<Boolean> = PublishSubject.create()
    /** Fed by the input-bar mic and the bottom sheet's "audio" item. */
    override val recordAnAudioMessage: Observable<Unit> by lazy {
        Observable.merge(binding.recordAudioMsg.clicks(), recordAudioFromSheet)
            // The recorder takes the keyboard's place at the bottom of the screen
            .doOnNext { binding.message.hideKeyboard() }
    }
    private val recordAudioFromSheet: Subject<Unit> = PublishSubject.create()
    override val recordAudioAbort by lazy { binding.audioMsgAbort.clicks() }
    override val recordAudioAttach by lazy { binding.audioMsgAttach.clicks() }
    override val recordAudioPlayerPlayPause: Subject<AppMediaPlayer.PlayingState> = PublishSubject.create()
    override val recordAudioPlayerConfigUI: Subject<AppMediaPlayer.PlayingState> = PublishSubject.create()
    override val recordAudioPlayerVisible: Subject<Boolean> = PublishSubject.create()
    override val recordAudioMsgRecordVisible: Subject<Boolean> = PublishSubject.create()
    override val recordAudioChronometer: Subject<Boolean> = PublishSubject.create()
    override val recordAudioRecord: Subject<MicInputCloudView.ViewState> = PublishSubject.create()

    private val dialogHost = DialogHost<ComposeDialog>(
        build = { spec ->
            buildDialog(spec).also { dialog ->
                // In the conversation's colour, as the rest of the screen
                (dialog as? AlertDialog)?.themeButtons(conversationColor.takeIf { it != 0 } ?: colors.theme().theme)
            }
        },
        onClosed = dialogDismissedIntent::onNext)

    private var seekBarUpdater: Disposable? = null

    /** A message asked to be scrolled to before the list held it, see [scrollToMessage] */
    private var pendingScrollId = -1L

    /** The message the list was scrolled up to when the screen was last taken down, to go back to it */
    private var restoredScrollId = -1L

    /** The conversation's colour, as its toolbar wears it */
    private var conversationColor = 0

    private val viewModel by lazy { ViewModelProvider(this, viewModelFactory)[ComposeViewModel::class.java] }

    private var cameraDestination: Uri? = null

    private val contactPicker = launcher { data -> data?.data?.let(contactSelectedIntent::onNext) }

    private val chipsPicker = launcher { data -> chipsSelectedIntent.onNext(ContactsActivity.getChips(data)) }

    private val speechRecognizer = launcher { data ->
        // check returned results are good
        val match = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        note { "speech recognition gave text=${!match?.firstOrNull().isNullOrEmpty()}" }
        if ((match !== null) && (match.size > 0) && (!match[0].isNullOrEmpty())) {
            // populate message box with data returned by STT, set cursor to end, and focus
            binding.message.append(match[0])
            binding.message.setSelection(binding.message.text?.length ?: 0)
            binding.message.requestFocus()
        }
    }

    private val hiddenUnlock = DeviceUnlock(this) { unlocked -> hiddenUnlockedIntent.onNext(unlocked) }

    private val camera = registerForActivityResult(StartActivityForResult()) { result ->
        val destination = cameraDestination ?: run {
            note { "camera closed but there is no place for the photo, nothing attached" }
            return@registerForActivityResult
        }
        note { "camera closed with result ${result.resultCode}" }
        if (result.resultCode == Activity.RESULT_OK) attachAnyFileSelectedIntent.onNext(destination)
        // The entry made for a photo never taken would stay in the phone's gallery, empty
        else tryOrNull { contentResolver.delete(destination, null, null) }
    }

    private val recordAudioPermission = registerForActivityResult(RequestPermission()) { granted ->
        note { "microphone permission granted=$granted" }
        if (granted) recordAudioFromSheet.onNext(Unit)
    }

    private val gallery = launcher { data ->
        note { "files picked: ${data?.clipData?.itemCount ?: if (data?.data != null) 1 else 0}" }
        data?.clipData?.itemCount
            ?.let { count -> 0 until count }
            ?.mapNotNull { i -> data.clipData?.getItemAt(i)?.uri }
            ?.forEach(attachAnyFileSelectedIntent::onNext)
            ?: data?.data?.let(attachAnyFileSelectedIntent::onNext)
    }

    private val templatePicker = launcher { data ->
        note { "template picker returned a template=${data?.hasExtra(TemplatesActivity.EXTRA_BODY) == true}" }
        data?.getStringExtra(TemplatesActivity.EXTRA_BODY)?.let(::insertIntoMessage)
    }

    private fun getSeekBarUpdater(): ObservableSubscribeProxy<Long> {
        return Observable.interval(500, TimeUnit.MILLISECONDS)
            .subscribeOn(Schedulers.single())
            .observeOn(AndroidSchedulers.mainThread())
            .autoDispose(scope())
    }

    /**
     * Starts activities for a result, handing [onResult] what they return when they succeed
     */
    private fun launcher(onResult: (Intent?) -> Unit) = registerForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) onResult(result.data)
        else note { "picker closed with result ${result.resultCode}, nothing taken" }
    }

    private fun isSpeechRecognitionAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidInjection.inject(this)
        super.onCreate(savedInstanceState)
        binding = ComposeActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        showBackButton(true)
        viewModel.bindView(this)
        onBackPressedDispatcher.addCallback(this) {
            if (binding.fullscreenEditor.isVisible) collapseFullscreen()
            else backPressedIntent.onNext(Unit)
        }

        binding.contentView.layoutTransition = LayoutTransition().apply {
            disableTransitionType(LayoutTransition.CHANGING)
            addTransitionListener(object : LayoutTransition.TransitionListener {
                override fun startTransition(
                    transition: LayoutTransition, container: ViewGroup, view: View, type: Int) = Unit

                // The list is stretched along with the compose bar without being laid out: a message
                // changing meanwhile would leave it laid out for a height it only passed through
                override fun endTransition(
                    transition: LayoutTransition, container: ViewGroup, view: View, type: Int) {
                    if (view === binding.messageList) view.requestLayout()
                }
            })
        }
            chipsAdapter.view = binding.chips
            // The whole row turns group sending on and off, not just its switch
            binding.sendAsGroupBackground.setOnClickListener { binding.sendAsGroupSwitch.performClick() }

            binding.chips.itemAnimator = null
            binding.chips.layoutManager = FlexboxLayoutManager(this)

            messageAdapter.emptyView = binding.messagesEmpty

            binding.messageList.setHasFixedSize(true)
            binding.messageList.keepRowsForReuse(kinds = 3)
            binding.messageList.itemAnimator = MessageItemAnimator()
            binding.messageList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
                    if (dy < 0 && layoutManager.findFirstVisibleItemPosition() < LOAD_OLDER_AHEAD) {
                        loadOlderMessagesIntent.onNext(Unit)
                    }
                }
            })
            // Two lists in one: the conversation's messages, then the ones still waiting for their
            // send time. Scheduled messages are always in the future, so appending them keeps them
            // last without anything having to reorder when a message is sent in the meantime.
            binding.messageList.adapter = ConcatAdapter(messageAdapter, scheduledMessagesAdapter)
                .apply { autoScrollToStart(binding.messageList) }

            binding.contentView.viewTreeObserver.addOnPreDrawListener(::placeReactionBar)

            binding.messageAttachments.adapter = composeAttachmentAdapter

            binding.message.supportsInputContent = true

            // "+" opens the attachment sheet; each sheet item feeds its existing intent, then closes.
            binding.attach.clicks()
                .autoDispose(scope())
                .subscribe { attachSheet.show() }
            attachSheetBinding.sheetGallery.setOnClickListener { attachImageFileIntent.onNext(Unit); attachSheet.dismiss() }
            attachSheetBinding.sheetCamera.setOnClickListener { cameraIntent.onNext(Unit); attachSheet.dismiss() }
            attachSheetBinding.sheetFile.setOnClickListener { attachAnyFileIntent.onNext(Unit); attachSheet.dismiss() }
            attachSheetBinding.sheetAudio.setOnClickListener { recordAudioFromSheet.onNext(Unit); attachSheet.dismiss() }
            attachSheetBinding.sheetContact.setOnClickListener { attachContactIntent.onNext(Unit); attachSheet.dismiss() }
            attachSheetBinding.sheetSchedule.setOnClickListener { scheduleIntent.onNext(Unit); attachSheet.dismiss() }
            attachSheetBinding.sheetTemplates.setOnClickListener { templateIntent.onNext(Unit); attachSheet.dismiss() }

            // Full-screen editor: the expand chevron opens it; collapse/send sync back to the bubble.
            binding.expand.clicks()
                .autoDispose(scope())
                .subscribe { showFullscreen() }
            binding.fullscreenCollapse.clicks()
                .autoDispose(scope())
                .subscribe { collapseFullscreen() }
            binding.fullscreenSend.clicks()
                .autoDispose(scope())
                .subscribe { sendFromFullscreen() }
            binding.message.textChanges()
                .autoDispose(scope())
                .subscribe { binding.message.post { updateExpandButton() } }

            headerTheme
                .doOnNext {
                    binding.loading.setTint(it.theme)

                    // The avatar beside the title sits on the toolbar, which wears this colour
                    binding.toolbarAvatars.barColor = it.theme.takeIf { isHeaderColored }
                    conversationColor = it.theme

                    // Attach button + the bottom-sheet option circles follow the conversation theme.
                    binding.attach.setBackgroundTint(it.theme); binding.attach.setTint(it.textPrimary)
                    listOf(
                        attachSheetBinding.sheetGalleryIcon, attachSheetBinding.sheetCameraIcon,
                        attachSheetBinding.sheetFileIcon, attachSheetBinding.sheetAudioIcon,
                        attachSheetBinding.sheetContactIcon, attachSheetBinding.sheetScheduleIcon,
                        attachSheetBinding.sheetTemplatesIcon
                    ).forEach { icon -> icon.setBackgroundTint(it.theme); icon.setTint(it.textPrimary) }

                    // Send button and the mic (shown instead, before anything is typed) follow the
                    // conversation theme too.
                    binding.send.setBackgroundTint(it.theme); binding.send.setTint(it.textPrimary)
                    binding.scheduledSend.setBackgroundTint(it.theme); binding.scheduledSend.setTint(it.textPrimary)
                    binding.recordAudioMsg.setBackgroundTint(it.theme); binding.recordAudioMsg.setTint(it.textPrimary)

                    // The text cursor too, rather than the app's colour it was given at inflation
                    binding.message.tintTextHandles(colors.readableOnBackground(this, it.theme))

                    // speech to text floating button
                    binding.speechToTextIconBorder.setBackgroundTint(it.theme)
                    binding.speechToTextIcon.setBackgroundTint(it.textPrimary)
                    binding.speechToTextIcon.setTint(it.theme)

                    // audio message recording
                    binding.audioMsgRecord.setColors(it.theme, it.textPrimary)
                    binding.audioMsgAbort.setBackgroundTint(ColorUtils.setAlphaComponent(it.theme, 0x33))
                    binding.audioMsgAbort.setTint(colors.readableOnBackground(this, it.theme))
                    binding.audioMsgAttach.setBackgroundTint(it.theme)
                    binding.audioMsgAttach.setTint(it.textPrimary)
                    binding.audioMsgPlayerBackground.setBackgroundTint(ColorUtils.setAlphaComponent(it.theme, 0x26))
                    binding.audioMsgPlayerPlayPause.setTint(colors.readableOnBackground(this, it.theme))
                    binding.audioMsgPlayerSeekBar.apply {
                        thumbTintList = ColorStateList.valueOf(it.theme)
                        progressBackgroundTintList = ColorStateList.valueOf(it.theme)
                        progressTintList = ColorStateList.valueOf(it.theme)
                    }

                    messageAdapter.theme = it
                    chipsAdapter.textColor = headerContentColorOf(it.theme)
                }
                .autoDispose(scope())
                .subscribe()

            messageAdapter.partLongClicks
                .autoDispose(scope())
                .subscribe { (attachment, part) -> showAttachmentMenu(attachment, part) }

            // drag drop handlers for speech-to-text icon
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                binding.speechToTextIcon.setOnLongClickListener {
                    it.startDragAndDrop(null, View.DragShadowBuilder(binding.speechToTextFrame), null, 0)
                    binding.speechToTextFrame.isVisible = false

                    binding.contentView.setOnDragListener { _, event ->
                        when (event.action) {
                            ACTION_DROP -> {
                                binding.speechToTextFrame.x = (event.x - (binding.speechToTextFrame.width / 2))
                                binding.speechToTextFrame.y = (event.y - (binding.speechToTextFrame.height / 2))

                                // get offset from root view as a percentage of root view for saving
                                prefs.showSttOffsetX.set((binding.speechToTextFrame.x - binding.contentView.x) / binding.contentView.width)
                                prefs.showSttOffsetY.set((binding.speechToTextFrame.y - binding.contentView.y) / binding.contentView.height)
                            }

                            ACTION_DRAG_ENDED, ACTION_DRAG_EXITED -> {
                                binding.speechToTextFrame.isVisible = true
                            }
                        }
                        true
                    }
                    true
                }
            }

            // start/stop audio message recording
            binding.audioMsgRecord.setOnClickListener {
                recordAudioRecord.onNext(binding.audioMsgRecord.getState())
            }

            recordAudioChronometer
                .observeOn(AndroidSchedulers.mainThread())
                .distinctUntilChanged()
                .autoDispose(scope())
                .subscribe {
                    binding.audioMsgDuration.base =
                        SystemClock.elapsedRealtime() - MediaRecorderManager.duration
                    if (it) binding.audioMsgDuration.start() else binding.audioMsgDuration.stop()
                }

            // audio record playback play/pause button
            binding.audioMsgPlayerPlayPause.setOnClickListener {
                recordAudioPlayerPlayPause.onNext(
                    binding.audioMsgPlayerPlayPause.tag as AppMediaPlayer.PlayingState
                )
            }

            recordAudioMsgRecordVisible
                .observeOn(AndroidSchedulers.mainThread())
                .distinctUntilChanged()
                .autoDispose(scope())
                .subscribe {
                    binding.audioMsgRecord.isVisible = it
                    binding.audioMsgDuration.isVisible =
                        it   // chronometer follows record button visibility
                    binding.audioMsgBluetooth.isVisible = !it
                }

            recordAudioPlayerVisible
                .observeOn(AndroidSchedulers.mainThread())
                .distinctUntilChanged()
                .autoDispose(scope())
                .subscribe {
                    binding.audioMsgPlayerBackground.isVisible = it
                    binding.audioMsgRecord.setState(
                        if (it) MicInputCloudView.ViewState.PAUSED_STATE
                        else MicInputCloudView.ViewState.PLAY_STATE
                    )
                    recordAudioPlayerConfigUI.onNext(AppMediaPlayer.PlayingState.Stopped)
                }

            recordAudioPlayerConfigUI
                .observeOn(AndroidSchedulers.mainThread())
                .distinctUntilChanged()
                .autoDispose(scope())
                .subscribe {
                    when (it) {
                        AppMediaPlayer.PlayingState.Playing -> {
                            binding.audioMsgPlayerPlayPause.tag = AppMediaPlayer.PlayingState.Playing
                            AppMediaPlayer.start()
                            binding.audioMsgPlayerPlayPause.setImageResource(R.drawable.ic_pause_white_32dp)
                            seekBarUpdater = getSeekBarUpdater().subscribe {
                                binding.audioMsgPlayerSeekBar.progress = AppMediaPlayer.currentPosition
                                binding.audioMsgPlayerSeekBar.max = AppMediaPlayer.duration
                            }
                            binding.audioMsgPlayerSeekBar.isEnabled = true
                        }

                        AppMediaPlayer.PlayingState.Paused -> {
                            binding.audioMsgPlayerPlayPause.tag = AppMediaPlayer.PlayingState.Paused
                            AppMediaPlayer.pause()
                            binding.audioMsgPlayerPlayPause.setImageResource(R.drawable.ic_play_arrow_white_32dp)
                            seekBarUpdater?.dispose()
                        }

                        else -> {
                            binding.audioMsgPlayerPlayPause.tag = AppMediaPlayer.PlayingState.Stopped
                            AppMediaPlayer.reset()
                            binding.audioMsgPlayerPlayPause.setImageResource(R.drawable.ic_play_arrow_white_32dp)
                            seekBarUpdater?.dispose()
                            binding.audioMsgPlayerSeekBar.progress = 0
                            binding.audioMsgPlayerSeekBar.isEnabled = false
                        }
                    }
                }
            // audio msg player seek bar handler
            binding.audioMsgPlayerSeekBar.setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(p0: SeekBar?, progress: Int, fromUser: Boolean) {
                        // if seek was initiated by the user and this part is currently playing
                        if (fromUser)
                            AppMediaPlayer.seekTo(progress)
                    }
                    override fun onStartTrackingTouch(p0: SeekBar?) {}
                    override fun onStopTrackingTouch(p0: SeekBar?) {}
                }
            )

            window.callback = ComposeWindowCallback(window.callback, this)
    }

    override fun onStart() {
        super.onStart()

        // if first time stt icon is shown (since setting reset), pop up an instruction toast
        if (prefs.showStt.get() &&
            (prefs.showSttOffsetX.get() == Float.MIN_VALUE) &&
            (prefs.showSttOffsetY.get() == Float.MIN_VALUE)) {
            makeToast(R.string.compose_toast_drag_stt, Toast.LENGTH_LONG)
            // reset to new flag value that indicates 'not first time through, but not customised'
            prefs.showSttOffsetX.set(Float.MAX_VALUE)
            prefs.showSttOffsetY.set(Float.MAX_VALUE)
        }
    }

    // Paired with onPause, which a dialog or the share sheet over the conversation brings without a
    // stop: from onStart, the conversation stayed inactive once back, and its new messages unread.
    override fun onResume() {
        super.onResume()
        activityVisibleIntent.onNext(true)
    }

    override fun onPause() {
        super.onPause()
        activityVisibleIntent.onNext(false)
    }

    override fun onDestroy() {
        super.onDestroy()

        // stop any playing audio
        AppMediaPlayer.reset()

        seekBarUpdater?.dispose()

        // The attachment sheet is a Dialog attached to this window. Left showing when the activity
        // goes away, most often on a rotation, its window outlives it: Android reports a leaked
        // window and it keeps the dead activity alive behind it.
        if (attachSheetDelegate.isInitialized()) attachSheet.dismiss()

        // Same for the dialog on screen, but without reporting it closed: the state keeps it, and
        // that is what lets the rebuilt screen show it again.
        dialogHost.close()
    }


    override fun render(state: ComposeState) {
        if (state.hasError) {
            note { "closing the conversation screen" }
            finish()
            return
        }

        threadId.onNext(state.threadId)
        if (state.messages?.first?.hidden == true) showsHidden = true

        dialogHost.render(state.dialog)

        title = when {
            state.selectedMessages > 0 -> resources.getQuantityString(R.plurals.compose_title_selected, state.selectedMessages, state.selectedMessages)
            state.query.isNotEmpty() -> state.query
            else -> state.conversationtitle
        }

        // Who the conversation is with, beside its name: the avatar, and under a contact's name its
        // number and company. A group, or a number with no contact, already says it all in the name.
        val conversation = state.messages?.first
        val showIdentity = !state.editingMode && state.selectedMessages == 0 && state.query.isEmpty() &&
                conversation != null
        binding.toolbarAvatars.setVisible(showIdentity)
        if (showIdentity && binding.toolbarAvatars.recipients != conversation?.recipients) {
            binding.toolbarAvatars.recipients = conversation?.recipients.orEmpty()
        }
        val number = conversation?.recipients?.singleOrNull()
            ?.takeIf { recipient -> recipient.contact != null }
            ?.let { recipient -> displayNames.number(recipient.address) }
        // The number first, whole, the company after it giving way when the line runs short
        val identity = listOfNotNull(number, conversation?.let(displayNames::company))
            .joinToString(" · ").takeIf { it.isNotEmpty() }
        binding.toolbarSubtitle.setVisible(state.query.isNotEmpty() || (showIdentity && identity != null))
        binding.toolbarSubtitle.text = when {
            state.query.isNotEmpty() -> resources.getQuantityString(R.plurals.compose_subtitle_results,
                state.searchResults, state.searchSelectionPosition, state.searchResults)
            else -> identity
        }

        binding.toolbarTitle.setVisible(!state.editingMode)
        binding.chips.setVisible(state.editingMode)
        binding.composeBar.setVisible(!state.loading)
        binding.message.post { updateExpandButton() }

        // Don't set the adapters unless needed
        if (state.editingMode && binding.chips.adapter == null) binding.chips.adapter = chipsAdapter

        binding.toolbar.menu.findItem(R.id.viewScheduledMessages)?.isVisible = !state.editingMode && state.selectedMessages == 0
                && state.query.isEmpty() && state.hasScheduledMessages
        binding.toolbar.menu.findItem(R.id.select_all)?.isVisible = !state.editingMode && (messageAdapter.itemCount > 1) && state.selectedMessages != 0
        binding.toolbar.menu.findItem(R.id.add)?.isVisible = state.editingMode
        binding.toolbar.menu.findItem(R.id.call)?.isVisible = !state.editingMode && state.selectedMessages == 0
                && state.query.isEmpty()
        binding.toolbar.menu.findItem(R.id.headerQuickAction)?.apply {
            val quickAction = prefs.headerQuickAction.get()
            // In no list, a hidden conversation has none to be archived from
            val isUseless = quickAction == Preferences.HEADER_ACTION_ARCHIVE && state.messages?.first?.hidden == true
            isVisible = quickAction != Preferences.HEADER_ACTION_NONE && !isUseless && !state.editingMode &&
                state.selectedMessages == 0 && state.query.isEmpty()
            if (isVisible) {
                val (iconRes, titleRes) = when (quickAction) {
                    Preferences.HEADER_ACTION_ARCHIVE -> R.drawable.ic_archive_white_24dp to R.string.main_menu_archive
                    Preferences.HEADER_ACTION_UNREAD -> R.drawable.ic_markunread_black_24dp to R.string.main_menu_unread
                    Preferences.HEADER_ACTION_BLOCK -> R.drawable.ic_block_white_24dp to R.string.main_menu_block
                    else -> R.drawable.ic_delete_white_24dp to R.string.main_menu_delete
                }
                // Menu icons are auto-tinted by ThemedActivity, but only when the shared
                // `menu`/`theme` observable fires; reassigning the drawable here (a fresh instance,
                // since the action can change) needs its own tint so it doesn't render untinted.
                icon = ContextCompat.getDrawable(this@ComposeActivity, iconRes)
                        ?.apply { setTint(toolbarContentColor) }
                title = getString(titleRes)
            }
        }
        binding.toolbar.menu.findItem(R.id.info)?.isVisible = !state.editingMode && state.selectedMessages == 0
                && state.query.isEmpty()
        binding.toolbar.menu.findItem(R.id.copy)?.isVisible =
            !state.editingMode && state.selectedMessages > 0 && state.selectedMessagesHaveText
        binding.toolbar.menu.findItem(R.id.share)?.isVisible =
            !state.editingMode && state.selectedMessages > 0 && state.selectedMessagesHaveText
        binding.toolbar.menu.findItem(R.id.details)?.isVisible = !state.editingMode && state.selectedMessages == 1
        // Clearing the draft has no place among the search's controls
        binding.toolbar.menu.findItem(R.id.delete)?.isVisible = !state.editingMode &&
                ((state.selectedMessages > 0) || (state.canSend && state.query.isEmpty()))
        binding.toolbar.menu.findItem(R.id.forward)?.isVisible = !state.editingMode && state.selectedMessages == 1
        binding.toolbar.menu.findItem(R.id.show_status)?.isVisible = !state.editingMode && state.selectedMessages > 0
        binding.toolbar.menu.findItem(R.id.previous)?.isVisible = state.selectedMessages == 0 && state.query.isNotEmpty()
        binding.toolbar.menu.findItem(R.id.next)?.isVisible = state.selectedMessages == 0 && state.query.isNotEmpty()
        binding.toolbar.menu.findItem(R.id.clear)?.isVisible = state.selectedMessages == 0 && state.query.isNotEmpty()

        chipsAdapter.data = state.selectedChips

        binding.loading.setVisible(state.loading)

        binding.sendAsGroup.setVisible(state.recipientCount > 1)
        binding.sendAsGroupSwitch.isChecked = state.sendAsGroup
        binding.sendAsGroupSummary.setText(
            if (binding.sendAsGroupSwitch.isChecked) R.string.compose_send_group_summary_on
            else R.string.compose_send_group_summary_off
        )

        binding.messageList.setVisible(!state.editingMode || state.sendAsGroup || state.selectedChips.size == 1)
        state.messages?.let { (conversation, messages) ->
            messageAdapter.conversation = conversation
            messageAdapter.data = messages
        }
        messageAdapter.highlight = state.searchSelectionId
        shownReactable = state.reactable
        binding.reactionBar.render(state.reactable, conversationColor)
        state.scheduledMessages?.let { scheduledMessagesAdapter.data = it }
        // Once both lists are in, or the scheduled ones would take the list back to its end
        if (state.messages != null) {
            // Left at the end if it is no longer among the messages loaded: they start over from the
            // latest ones once the app has been closed meanwhile
            if (pendingScrollId == -1L && messageAdapter.data.any { it.id == restoredScrollId }) {
                pendingScrollId = restoredScrollId
            }
            restoredScrollId = -1L
            if (pendingScrollId != -1L) scrollToMessage(pendingScrollId)
        }

        binding.scheduledGroup.isVisible = state.scheduled != 0L
        binding.scheduledTime.text = dateFormatter.getScheduledTimestamp(state.scheduled)

        // Shown with the rest of the compose bar, but not part of its group: a group sets its
        // views visible again on every layout pass, so these two flickered in and out at each key
        // typed, and every flicker animated the whole bar, a new line included, over a third of a
        // second
        binding.messageAttachments.setVisible(!state.loading && state.attachments.isNotEmpty())
        composeAttachmentAdapter.data = state.attachments

        binding.shadeBackground.apply {
            if (state.audioMsgRecording) {
                visibility = View.VISIBLE
                elevation = 5.dpToPx(context).toFloat() // dim behind the audio recorder
            } else {
                visibility = View.GONE
            }
        }

        // show or hide audio message recording panel and shade background
        binding.audioMsgBackground.isVisible = state.audioMsgRecording
        // The recorder's sheet runs on into the navigation bar, which wears its colour meanwhile
        val sheetOverBar = state.audioMsgRecording && !(isGlass && isEdgeToEdge())
        setNavigationBarBackdrop(resolveThemeColor(android.R.attr.windowBackground).takeIf { sheetOverBar })

        binding.counter.text = state.remaining
        binding.counter.setVisible(!state.loading && binding.counter.text.isNotBlank())

        binding.sim.setVisible(state.subscription != null)
        binding.sim.contentDescription = getString(R.string.compose_sim_cd, state.subscription?.displayName)
        binding.simIndex.text = state.subscription?.simSlotIndex?.plus(1)?.toString()
        colors.paintSimButton(binding.sim, binding.simIndex, state.subscription,
            resolveThemeColor(android.R.attr.textColorPrimary), resolveThemeColor(android.R.attr.textColorPrimaryInverse))

        // show either send, audio msg record, or sendScheduled button
        binding.send.swapShown(state.canSend && !state.loading && state.scheduled == 0L)
        binding.recordAudioMsg.swapShown(!(state.canSend && !state.loading))
        binding.scheduledSend.swapShown(state.canSend && (state.scheduled != 0L) && !state.loading)

        // if not in editing mode, and there are no non-me participants that can be sent to,
        // hide controls that allow constructing a reply and inform user no valid recipients
        if (!state.editingMode && (state.validRecipientNumbers == 0)) {
            binding.composeBar.visibility = View.GONE
            binding.sim.visibility = View.GONE
            binding.recordAudioMsg.visibility = View.GONE
            binding.noValidRecipients.visibility = View.VISIBLE

            // change constraint of messageList to constrain bottom to top of noValidRecipients, unless
            // the messages run on behind it
            if (!isGlass) ConstraintSet().apply {
                clone(binding.contentView)
                connect(
                    R.id.messageList,
                    ConstraintSet.BOTTOM,
                    R.id.noValidRecipients,
                    ConstraintSet.TOP,
                    0
                )
                applyTo(binding.contentView)
            }
        }

        // if scheduling mode is set, show schedule dialog
        if (state.scheduling)
            scheduleAction.onNext(true)

        // if stt is available and preference is set to show stt button
        if (isSpeechRecognitionAvailable() && prefs.showStt.get()) {
            binding.speechToTextFrame.isVisible = true

            val xPercent = prefs.showSttOffsetX.get()
            val yPercent = prefs.showSttOffsetY.get()

            // if the stt icon has a custom position, move it
            if ((xPercent != Float.MAX_VALUE) && (yPercent != Float.MAX_VALUE)) {
                binding.speechToTextFrame.x = (binding.contentView.x + (xPercent * binding.contentView.width))
                binding.speechToTextFrame.y = (binding.contentView.y + (yPercent * binding.contentView.height))
            }
        }
    }

    override fun clearSelection() = messageAdapter.clearSelection()

    override fun toggleSelectAll() {
        messageAdapter.toggleSelectAll()
    }

    override fun expandMessages(messageIds: List<Long>, expand: Boolean) {
        messageAdapter.expandMessages(messageIds, expand)
    }

    override fun showBlockingDialog(threadIds: List<Long>, block: Boolean) {
        // Blocking a conversation from the "suspected spam" banner removes it from the inbox, so
        // bounce back to the conversation list once the block has been applied.
        blockingDialog.show(threadIds, block) { if (block) finish() }
    }

    override fun showConversationMenu(conversation: Conversation) {
        val menu = ConversationMenuBinding.inflate(layoutInflater)
        val card = MenuCard(this, menu.root)

        fun pick(action: ConversationMenuAction) {
            // Hiding is left out, it would tell which conversations are hidden
            if (action != ConversationMenuAction.Hide) note { "conversation menu: ${action.javaClass.simpleName}" }
            card.dismiss()
            conversationMenuIntent.onNext(action)
        }

        conversation.recipients.forEach { recipient ->
            val row = ConversationRecipientListItemBinding.inflate(layoutInflater, menu.recipients, true)
            row.avatar.setRecipient(recipient)
            row.name.text = displayNames.of(recipient)
            row.address.text = displayNames.number(recipient.address)
            row.address.setVisible(recipient.contact != null)
            row.add.setVisible(recipient.contact == null)
            row.theme.setTint(colors.theme(recipient).theme)
            // A recipient the provider never numbered has no colour of its own to choose: the one
            // kept under no number is the app's
            row.theme.setVisible(recipient.id != 0L)
            row.root.setBackgroundResource(resolveThemeAttribute(android.R.attr.selectableItemBackground))
            row.root.setOnClickListener { pick(ConversationMenuAction.Contact(recipient.id)) }
            row.root.setOnLongClickListener { pick(ConversationMenuAction.CopyAddress(recipient.id)); true }
            row.theme.setOnClickListener {
                note { "conversation menu: theme" }
                card.dismiss()
                // Opens on the conversation's colour as it stands, which may be an automatic one
                ThemePickerDialog.newInstance(recipient.id, conversationColor.takeIf { it != 0 })
                    .show(supportFragmentManager, "theme_picker")
            }
        }

        if (conversation.hidden) {
            menu.hide.setText(R.string.hidden_unhide)
            menu.hide.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_eye_24dp, 0, 0, 0)
        }

        val accent = ColorStateList.valueOf(menuAccent)
        listOf(menu.media, menu.rename, menu.notifications, menu.markUnread, menu.archive, menu.hide, menu.block)
            .forEach { item -> TextViewCompat.setCompoundDrawableTintList(item, accent) }
        TextViewCompat.setCompoundDrawableTintList(menu.delete, ColorStateList.valueOf(getColorCompat(R.color.destructive)))

        // A blocked conversation sends no notifications, and leaves the inbox for the blocked list.
        // A hidden one leaves every list, and all of them notify alike.
        menu.notifications.setVisible(!conversation.blocked && !conversation.hidden)
        menu.archive.setVisible(!conversation.blocked && !conversation.hidden)
        menu.archive.setText(if (conversation.archived) R.string.info_unarchive else R.string.info_archive)
        menu.block.setText(if (conversation.blocked) R.string.info_unblock else R.string.info_block)

        menu.media.setOnClickListener { pick(ConversationMenuAction.Media) }
        menu.rename.setOnClickListener { pick(ConversationMenuAction.Rename) }
        menu.notifications.setOnClickListener { pick(ConversationMenuAction.Notifications) }
        menu.markUnread.setOnClickListener { pick(ConversationMenuAction.MarkUnread) }
        menu.archive.setOnClickListener { pick(ConversationMenuAction.Archive) }
        menu.hide.setOnClickListener { pick(ConversationMenuAction.Hide) }
        menu.block.setOnClickListener { pick(ConversationMenuAction.Block) }
        menu.delete.setOnClickListener { pick(ConversationMenuAction.Delete) }

        card.showFrom(binding.toolbar.findViewById<View>(R.id.info) ?: binding.toolbar)
    }

    override fun unlockHidden() = hiddenUnlock.ask()

    override fun requestDefaultSms() {
        navigator.showDefaultSmsDialog(this)
    }

    override fun requestStoragePermission() {
        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 0)
    }

    override fun requestRecordAudioPermission() {
        recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    override fun requestSmsPermission() {
        ActivityCompat.requestPermissions(this, arrayOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS), 0)
    }

    override fun requestContact() {
        val intent = Intent(Intent.ACTION_PICK)
            .setType(ContactsContract.Contacts.CONTENT_TYPE)

        contactPicker.launch(Intent.createChooser(intent, null))
    }

    override fun showContacts(sharing: Boolean, chips: List<Recipient>) {
        binding.message.hideKeyboard()
        val serialized = HashMap(chips.associate { chip -> chip.address to chip.contact?.lookupKey })
        val intent = Intent(this, ContactsActivity::class.java)
            .putExtra(ContactsActivity.SHARING_KEY, sharing)
            .putExtra(ContactsActivity.CHIPS_KEY, serialized)
        chipsPicker.launch(intent)
    }

    override fun startSpeechRecognition() {
        if (isSpeechRecognitionAvailable()) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            }
            try {
                speechRecognizer.launch(intent)
            } catch (e: ActivityNotFoundException) {
                noteFailure(e) { "starting speech recognition" }
                Toast.makeText(this, getString(R.string.error_stt_toast), Toast.LENGTH_SHORT).show()
            }
        } else {
            note { "speech recognition not available on this phone" }
        }
    }

    override fun themeChanged() {
        binding.messageList.scrapViews()
    }

    override fun showKeyboard() {
        binding.message.postDelayed({
            binding.message.showKeyboard()
        }, 200)
    }

    override fun requestCamera() {
        cameraDestination = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            .let { timestamp -> ContentValues().apply { put(MediaStore.Images.Media.TITLE, timestamp) } }
            .let { cv -> contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) }
        note { "asking the camera for a photo, place made for it=${cameraDestination != null}" }

        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, cameraDestination)
        camera.launch(Intent.createChooser(intent, null))
    }

    override fun requestGallery(mimeType: String) {
        note { "asking for files of type $mimeType" }
        val intent = Intent(Intent.ACTION_PICK)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            .putExtra(Intent.EXTRA_LOCAL_ONLY, false)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .setType(mimeType)
        gallery.launch(Intent.createChooser(intent, null))
    }

    // Picking is for media apps only; documents come from the system file picker
    override fun requestFile() {
        note { "asking for any file" }
        val intent = Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .setType("*/*")
        gallery.launchOrTell(this, intent)
    }

    override fun setDraft(draft: String) {
        binding.message.setText(draft)
        binding.message.setSelection(draft.length)
    }

    /** Opens the full Templates screen in pick mode; the chosen template returns to [templatePicker]. */
    override fun showTemplatePicker(threadId: Long) {
        templatePicker.launch(Intent(this, TemplatesActivity::class.java)
            .putExtra(TemplatesActivity.EXTRA_PICK, true)
            .putExtra("threadId", threadId))
    }

    /** Show/hide the bubble's expand chevron — only useful once the message spans multiple lines. */
    private fun updateExpandButton() {
        binding.expand.isVisible = binding.message.isVisible && binding.message.lineCount > 1
    }

    /** Opens the full-screen editor, seeded with the current message text. */
    private fun showFullscreen() {
        binding.fullscreenMessage.setText(binding.message.text)
        binding.fullscreenMessage.setSelection(binding.fullscreenMessage.length())
        setFullscreenEditorShown(true)
        binding.fullscreenMessage.requestFocus()
        binding.fullscreenMessage.showKeyboard()
    }

    /** Closes the full-screen editor, syncing its text back into the bubble. */
    private fun collapseFullscreen() {
        binding.message.setText(binding.fullscreenMessage.text)
        binding.message.setSelection(binding.message.length())
        setFullscreenEditorShown(false)
        binding.message.requestFocus()
    }

    /** Syncs the full-screen text into the bubble and triggers the normal send. */
    private fun sendFromFullscreen() {
        binding.message.setText(binding.fullscreenMessage.text)
        setFullscreenEditorShown(false)
        binding.send.performClick()
    }

    /**
     * Shows or hides one of the buttons sharing the end of the compose bar: the one leaving shrinks
     * and fades, and once it has mostly gone the one taking its place grows in with a slight bounce.
     * Set at once until the bar has been laid out, so the screen doesn't open on an animation.
     */
    private fun View.swapShown(show: Boolean) {
        if (getTag(R.id.swapShown) == show) return
        setTag(R.id.swapShown, show)
        note { "${resources.getResourceEntryName(id)} button shown=$show" }
        animate().cancel()

        if (!isLaidOut) {
            visibility = if (show) View.VISIBLE else View.INVISIBLE
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
            return
        }

        if (show) {
            if (visibility != View.VISIBLE) {
                alpha = 0f
                scaleX = SWAP_SCALE
                scaleY = SWAP_SCALE
                visibility = View.VISIBLE
            }
            animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setStartDelay(SWAP_IN_DELAY_MS)
                .setDuration(SWAP_IN_MS)
                .setInterpolator(OvershootInterpolator(SWAP_OVERSHOOT))
                .withEndAction(null)
                .start()
        } else {
            animate().alpha(0f).scaleX(SWAP_SCALE).scaleY(SWAP_SCALE)
                .setStartDelay(0)
                .setDuration(SWAP_OUT_MS)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { visibility = View.INVISIBLE }
                .start()
        }
    }

    /**
     * Shows or hides the full-screen editor. Edge to edge it reaches up behind the status bar, whose
     * icons are told so they stay legible on it rather than on the toolbar's colour.
     */
    private fun setFullscreenEditorShown(shown: Boolean) {
        binding.fullscreenEditor.isVisible = shown
        if (isEdgeToEdge()) {
            setStatusBarBackdrop(if (shown) resolveThemeColor(android.R.attr.windowBackground) else null)
        }
    }

    /** Inserts [text] into the message field at the cursor, replacing any selection. */
    private fun insertIntoMessage(text: String) {
        val field = binding.message
        val editable = field.text ?: run {
            note { "template not inserted: the message box has no text to edit" }
            return
        }
        val start = field.selectionStart.coerceIn(0, editable.length)
        val end = field.selectionEnd.coerceIn(0, editable.length)
        editable.replace(minOf(start, end), maxOf(start, end), text)
        field.setSelection((minOf(start, end) + text.length).coerceAtMost(field.length()))
        field.requestFocus()
        field.showKeyboard()
    }

    override fun scrollToMessage(id: Long) {
        val position = messageAdapter.data.indexOfLast { message -> message.id == id }
        // An older message than those shown yet is loaded first, and scrolled to once it is in
        pendingScrollId = if (position == -1) id else -1L
        if (position != -1) binding.messageList.scrollToPosition(position)
    }

    private fun buildDialog(spec: ComposeDialog): Dialog = when (spec) {
        is ComposeDialog.DeleteMessages -> {
            val count = spec.messageIds.size
            AlertDialog.Builder(this)
                .setTitle(R.string.dialog_delete_title)
                .setMessage(resources.getQuantityString(R.plurals.dialog_delete_chat, count, count))
                .setPositiveButton(R.string.button_delete) { _, _ -> confirmDeleteIntent.onNext(spec.messageIds) }
                .setNegativeButton(R.string.button_cancel, null)
                .create()
        }

        is ComposeDialog.RenameConversation -> TextInputDialog(
            this, colors, conversationColor, getString(R.string.info_name), listener = conversationNameIntent::onNext
        ).setText(spec.name)

        is ComposeDialog.DeleteConversation -> AlertDialog.Builder(this)
            .setTitle(R.string.dialog_delete_title)
            .setMessage(resources.getQuantityString(R.plurals.dialog_delete_message, 1, 1))
            .setPositiveButton(R.string.button_delete) { _, _ ->
                confirmDeleteConversationIntent.onNext(spec.threadId)
            }
            .setNegativeButton(R.string.button_cancel, null)
            .create()

        is ComposeDialog.HideConversation -> hideDialog(this) { confirmHideConversationIntent.onNext(spec.threadId) }

        ComposeDialog.ClearMessage -> AlertDialog.Builder(this)
            .setTitle(R.string.dialog_clear_compose_title)
            .setMessage(R.string.dialog_clear_compose)
            .setPositiveButton(R.string.button_clear) { _, _ -> clearCurrentMessageIntent.onNext(true) }
            .setNegativeButton(R.string.button_cancel, null)
            .create()

        is ComposeDialog.OpenLink -> AlertDialog.Builder(this)
            .setTitle(R.string.messageLinkHandling_dialog_title)
            .setMessage(getString(R.string.messageLinkHandling_dialog_body, spec.uri.toString()))
            .setPositiveButton(R.string.messageLinkHandling_dialog_positive) { _, _ ->
                // A number on a tablet without a dialer, or an address without a mail app
                try {
                    startActivity(Intent(Intent.ACTION_VIEW).setData(spec.uri))
                    note { "link opened, kind ${spec.uri.scheme}" }
                } catch (e: ActivityNotFoundException) {
                    noteFailure(e) { "opening a link of kind ${spec.uri.scheme}, no app for it" }
                    Toast.makeText(this, R.string.messageLinkHandling_no_app, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.messageLinkHandling_dialog_negative, null)
            .create()

        is ComposeDialog.MessageDetails -> AlertDialog.Builder(this)
            .setTitle(R.string.compose_details_title)
            .setMessage(spec.details)
            .setCancelable(true)
            .create()

        is ComposeDialog.Reactions -> AlertDialog.Builder(this)
            .setTitle(R.string.compose_reactions_title)
            .setMessage(spec.lines.joinToString("\n"))
            .create()

        // A dialog rather than a toast, which Android cuts to two lines, before the length allowed
        is ComposeDialog.VideoTooLong -> AlertDialog.Builder(this)
            .setMessage(resources.getQuantityString(R.plurals.compose_video_too_long, spec.maxSeconds, spec.maxSeconds))
            .setPositiveButton(android.R.string.ok, null)
            .create()

        is ComposeDialog.ExactAlarms -> AlertDialog.Builder(this)
            .setTitle(R.string.backup_exact_alarm_title)
            .setMessage(if (spec.scheduled) R.string.compose_exact_alarm_scheduled else R.string.compose_exact_alarm_delay)
            .setPositiveButton(R.string.backup_exact_alarm_grant) { _, _ -> navigator.showExactAlarmsSettings() }
            .setNegativeButton(R.string.button_cancel, null)
            .create()

        ComposeDialog.Schedule -> {
            binding.message.hideKeyboard()
            ScheduleDialog(this, colors, conversationColor.takeIf { it != 0 } ?: colors.theme().theme, scheduleSelectedIntent::onNext)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.compose, menu)
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        optionsItemIntent.onNext(item.itemId)
        return true
    }

    override fun getColoredMenuItems(): List<Int> {
        return super.getColoredMenuItems()
    }

    /** Opens what can be done with the attachment held, from its corner */
    private fun showAttachmentMenu(attachment: View, part: MmsPart) {
        val menu = PopupMenu(this, attachment).menu
        menuInflater.inflate(R.menu.mms_part_menu, menu)
        // Only pictures and videos go to the gallery
        if (!part.isImage() && !part.isVideo()) menu.findItem(R.id.save)?.setTitle(R.string.button_save)

        MenuCard.of(this, menu.iterator().asSequence(), menuAccent) { entry ->
            note { "attachment menu: ${resources.getResourceEntryName(entry.itemId)}" }
            attachmentMenuIntent.onNext(entry.itemId to part)
        }.showFrom(attachment)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putParcelable(ComposeView.CAMERA_DESTINATION_KEY, cameraDestination)
        messageAdapter.saveSelection(outState)
        outState.putLong(SCROLL_ID_KEY, scrolledUpMessageId())
        super.onSaveInstanceState(outState)
    }

    /** The last message on screen where the list is scrolled up, -1 where it shows its end */
    private fun scrolledUpMessageId(): Long {
        val position = (binding.messageList.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
        return messageAdapter.data.getOrNull(position)?.id
            ?.takeIf { binding.messageList.canScrollVertically(1) } ?: -1L
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        cameraDestination = BundleCompat.getParcelable(savedInstanceState, ComposeView.CAMERA_DESTINATION_KEY, Uri::class.java)
        super.onRestoreInstanceState(savedInstanceState)
        messageAdapter.restoreSelection(savedInstanceState)
        restoredScrollId = savedInstanceState.getLong(SCROLL_ID_KEY, -1L)
    }

    override fun focusMessage() {
        binding.message.requestFocus()
    }

    companion object {
        /** How many messages short of the oldest one loaded the next older page is asked for */
        private const val LOAD_OLDER_AHEAD = 40
        private const val SCROLL_ID_KEY = "scrollId"
        /** How far the last message stays from the message bar */
        private const val BAR_TO_MESSAGES_DP = 12
        /** How the buttons at the end of the compose bar take each other's place, see swapShown */
        private const val SWAP_SCALE = 0.5f
        private const val SWAP_OVERSHOOT = 2f
        private const val SWAP_IN_DELAY_MS = 80L
        private const val SWAP_IN_MS = 260L
        private const val SWAP_OUT_MS = 120L
    }

}
