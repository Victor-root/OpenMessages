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

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.addCallback
import androidx.annotation.PluralsRes
import androidx.annotation.RequiresApi
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AlertDialog
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.animation.doOnEnd
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.GravityCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.drawerlayout.widget.DrawerLayout
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.snackbar.Snackbar
import com.jakewharton.rxbinding4.drawerlayout.drawerOpen
import com.jakewharton.rxbinding4.view.clicks
import com.jakewharton.rxbinding4.view.longClicks
import com.jakewharton.rxbinding4.widget.textChanges
import dagger.android.AndroidInjection
import io.openmessages.BuildConfig
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.ViewModelFactory
import io.openmessages.common.base.ThemedActivity
import io.openmessages.common.glass.GLASS_BAR_GAP_DP
import io.openmessages.common.glass.GLASS_BAR_RADIUS_DP
import io.openmessages.common.glass.GlassHeaderSlide
import io.openmessages.common.glass.GlassLook
import io.openmessages.common.glass.GlassPanelEdge
import io.openmessages.common.glass.GlassSource
import io.openmessages.common.glass.StatusBarScrim
import io.openmessages.common.glass.asGlassButton
import io.openmessages.common.glass.setGlassBackground
import io.openmessages.common.glass.setGlassBarMargins
import io.openmessages.common.glass.wrapInGlassSource
import io.openmessages.common.journal.Journal
import io.openmessages.common.journal.People
import io.openmessages.common.util.ClipboardUtils
import io.openmessages.common.util.Colors
import io.openmessages.common.util.DialogHost
import io.openmessages.common.util.extensions.applyHeaderInset
import io.openmessages.common.util.extensions.applyInsetBottomMargin
import io.openmessages.common.util.extensions.applyInsetMargins
import io.openmessages.common.util.extensions.applyInsetPadding
import io.openmessages.common.util.extensions.applyInsetTop
import io.openmessages.common.util.extensions.autoScrollToStart
import io.openmessages.common.util.extensions.dismissKeyboard
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.getColorCompat
import io.openmessages.common.util.extensions.keepRowsForReuse
import io.openmessages.common.util.extensions.makeToast
import io.openmessages.common.util.extensions.resolveThemeColor
import io.openmessages.common.util.extensions.scrapViews
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.common.util.extensions.setSidePadding
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.util.extensions.setVisible
import io.openmessages.common.util.extensions.showKeyboard
import io.openmessages.common.util.extensions.themeButtons
import io.openmessages.common.hidden.DeviceUnlock
import io.openmessages.common.hidden.hideDialog
import io.openmessages.common.util.extensions.tintTextHandles
import io.openmessages.common.widget.GroupHeadingDecoration
import io.openmessages.common.widget.TextInputDialog
import io.openmessages.feature.blocking.BlockingDialog
import io.openmessages.databinding.MainActivityBinding
import io.openmessages.databinding.MainPermissionHintBinding
import io.openmessages.databinding.MainSyncingBinding
import io.openmessages.feature.conversations.ConversationItemTouchCallback
import io.openmessages.feature.conversations.ConversationMenu
import io.openmessages.feature.conversations.ConversationsAdapter
import io.openmessages.repository.SyncRepository
import io.openmessages.util.note
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.schedulers.Schedulers
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import javax.inject.Inject

/** How long the search row takes to unroll over the toolbar, or to roll back */
private const val SEARCH_REVEAL_MILLIS = 300L

class MainActivity : ThemedActivity(), MainView {

    @Inject lateinit var blockingDialog: BlockingDialog
    @Inject lateinit var disposables: CompositeDisposable
    @Inject lateinit var navigator: Navigator
    @Inject lateinit var people: People
    @Inject lateinit var conversationsAdapter: ConversationsAdapter
    @Inject lateinit var conversationMenu: ConversationMenu
    @Inject lateinit var searchAdapter: SearchAdapter
    @Inject lateinit var itemTouchCallback: ConversationItemTouchCallback
    @Inject lateinit var viewModelFactory: ViewModelFactory

    private lateinit var binding: MainActivityBinding
    private lateinit var snackbarBinding: MainPermissionHintBinding
    private lateinit var syncingBinding: MainSyncingBinding

    private var searchExpanded = false

    /** Whether the search row is out, or on its way out */
    private var searchBarShown = false
    private var searchReveal: ValueAnimator? = null
    private var lastState: MainState? = null
    private var nextUnreadIndex = 0
    private var scrollToTopVisible = false

    /** What decides what shows behind the system bars, see [updateSystemBarBackdrops] */
    private var statusBarHeight = 0
    private var appBarOffset = 0
    private var drawerOffset = 0f

    private var statusBarScrim: StatusBarScrim? = null

    /** What the menu is glass over, everything else of this screen */
    private var glassPage: GlassSource? = null

    /** What the glass of this screen is over, its list */
    private var glassList: GlassSource? = null

    /** Slides the header away as the list scrolls, where it is glass over it */
    private var headerSlide: GlassHeaderSlide? = null

    /** What the drawer was last told to do, so that it is only ever told when that changes. */
    private var appliedDrawerOpen: Boolean? = null

    override val onNewIntentIntent: Subject<Intent> = PublishSubject.create()
    override val activityResumedIntent: Subject<Boolean> = PublishSubject.create()
    override val queryChangedIntent by lazy { binding.toolbarSearch.textChanges() }
    override val composeIntent by lazy { binding.compose.clicks() }
    override val drawerToggledIntent: Observable<Boolean> by lazy {
        binding.drawerLayout.drawerOpen(Gravity.START)
    }
    override val homeIntent: Subject<Unit> = PublishSubject.create()
    override val navigationIntent: Observable<NavItem> by lazy {
        Observable.merge(listOf(
                backPressedSubject,
                binding.drawer.inbox.clicks().map { NavItem.INBOX },
                binding.drawer.archived.clicks().map { NavItem.ARCHIVED },
                binding.drawer.backup.clicks().map { NavItem.BACKUP },
                binding.drawer.scheduled.clicks().map { NavItem.SCHEDULED },
                binding.drawer.blocking.clicks().map { NavItem.BLOCKING },
                binding.drawer.messageUtils.clicks().map { NavItem.MESSAGE_UTILS },
                binding.drawer.templates.clicks().map { NavItem.TEMPLATES },
                binding.drawer.settings.clicks().map { NavItem.SETTINGS },
                binding.drawer.about.clicks().map { NavItem.ABOUT },
//                help.clicks().map { NavItem.HELP },
                binding.drawer.invite.clicks().map { NavItem.INVITE },
                binding.drawer.journal.clicks().map { NavItem.JOURNAL }))
    }
    override val optionsItemIntent: Subject<Int> = PublishSubject.create()
    override val dismissRatingIntent by lazy { binding.drawer.rateDismiss.clicks() }
    override val rateIntent by lazy { binding.drawer.rateOkay.clicks() }
    override val conversationsSelectedIntent by lazy { conversationsAdapter.selectionChanges }
    override val conversationMenuIntent: Subject<Pair<Int, Long>> = PublishSubject.create()
    override val confirmDeleteIntent: Subject<List<Long>> = PublishSubject.create()
    override val confirmHideIntent: Subject<List<Long>> = PublishSubject.create()
    override val titleLongClickIntent by lazy { binding.toolbarLogoGroup.longClicks() }
    override val hiddenUnlockedIntent: Subject<Unit> = PublishSubject.create()
    override val hiddenNotificationsIntent: Subject<Boolean> = PublishSubject.create()
    override val dialogDismissedIntent: Subject<MainDialog> = PublishSubject.create()
    override val renameConversationIntent: Subject<Pair<Long, String>> = PublishSubject.create()
    override val swipeConversationIntent by lazy { itemTouchCallback.swipes }
    override val undoArchiveIntent: Subject<Unit> = PublishSubject.create()
    override val snackbarButtonIntent: Subject<Unit> = PublishSubject.create()

    private val viewModel by lazy {
        ViewModelProvider(this, viewModelFactory)[MainViewModel::class.java]
    }
    private val toggle by lazy {
        ActionBarDrawerToggle(
            this,
            binding.drawerLayout,
            binding.toolbar,
            R.string.main_drawer_open_cd,
            0
        )
    }
    private val backChevron by lazy { ContextCompat.getDrawable(this, R.drawable.ic_chevron_back_24dp)!!.mutate() }
    private val itemTouchHelper by lazy { ItemTouchHelper(itemTouchCallback) }
    private val progressAnimator by lazy {
        ObjectAnimator.ofInt(syncingBinding.syncingProgress, "progress", 0, 0)
    }

    private val dialogHost = DialogHost<MainDialog>(
        build = { spec -> buildDialog(spec).themeButtons(colors.theme().theme) },
        onClosed = dialogDismissedIntent::onNext)

    private val hiddenUnlock = DeviceUnlock(this) { unlocked -> if (unlocked) hiddenUnlockedIntent.onNext(Unit) }

    private val backPressedSubject: Subject<NavItem> = PublishSubject.create()

    /**
     * The toolbar floats over the conversations as a glass bar, the buttons are glass over them too,
     * and the menu over the whole screen
     */
    @RequiresApi(Build.VERSION_CODES.S)
    override fun layOutGlass(content: ViewGroup): View = with(binding) {
        val screen = mainContent.wrapInGlassSource().also { glassPage = it }
        drawer.root.setGlassBackground(screen,
            GlassLook.panel(GlassPanelEdge.END, 20.dpToPx(root.context).toFloat()), resolveThemeColor(R.attr.bubbleColor))

        (contentLayout.layoutParams as CoordinatorLayout.LayoutParams).behavior = null
        val list = contentLayout.wrapInGlassSource().also { glassList = it }
        // Over the conversations, which it was above
        appBarLayout.bringToFront()
        scrollToTop.bringToFront()
        compose.bringToFront()

        appBarLayout.background = null
        appBarLayout.outlineProvider = null
        appBarLayout.clipChildren = false
        mainContent.clipChildren = false
        toolbar.background = null
        toolbarFrame.updateLayoutParams<AppBarLayout.LayoutParams> {
            setGlassBarMargins(root.context)
            // Slides with the list instead, see GlassHeaderSlide
            scrollFlags = 0
        }
        toolbarFrame.setGlassBackground(list,
            GlassLook(GLASS_BAR_RADIUS_DP.dpToPx(root.context).toFloat()), glassTint)
        scrollToTop.asGlassButton(list, 20)
        compose.asGlassButton(list, 16)

        val scrim = StatusBarScrim(root.context)
        mainContent.addView(scrim, CoordinatorLayout.LayoutParams(CoordinatorLayout.LayoutParams.MATCH_PARENT, 0))
        statusBarScrim = scrim
        headerSlide = GlassHeaderSlide(appBarLayout).also(recyclerView::addOnScrollListener)
        leaveRoomForHeader(0)
        root
    }

    override val glassHeader: View get() = binding.toolbarFrame

    /** The banners at the bottom float over the list too, as cards the compose button stands on */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun floatBanners() {
        val list = glassList ?: return
        binding.bottom.isVisible = false
        listOf(binding.recyclerView, binding.empty).forEach { view ->
            view.updateLayoutParams<ConstraintLayout.LayoutParams> {
                bottomToTop = ConstraintLayout.LayoutParams.UNSET
                bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            }
        }
        listOf(snackbarBinding.root, syncingBinding.root).forEach { banner ->
            (banner.parent as ViewGroup).removeView(banner)
            binding.mainContent.addView(banner, binding.mainContent.indexOfChild(list) + 1,
                CoordinatorLayout.LayoutParams(CoordinatorLayout.LayoutParams.MATCH_PARENT, CoordinatorLayout.LayoutParams.WRAP_CONTENT)
                    .apply { gravity = Gravity.BOTTOM; setGlassBarMargins(this@MainActivity) })
            banner.setGlassBackground(list, GlassLook.text(24.dpToPx(this).toFloat()), glassTint)
        }
    }

    /** The list runs on behind a glass header, under a status bar [top] tall */
    private fun leaveRoomForHeader(top: Int) = binding.recyclerView.applyHeaderInset(
        top + binding.toolbar.layoutParams.height + 2 * GLASS_BAR_GAP_DP.dpToPx(this))

    /** Brings the toolbar back in view if it scrolled away */
    private fun showToolbar(animate: Boolean) {
        headerSlide?.show() ?: binding.appBarLayout.setExpanded(true, animate)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidInjection.inject(this)
        super.onCreate(savedInstanceState)

        binding = MainActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        viewModel.bindView(this)
        onNewIntentIntent.onNext(intent)
        onBackPressedDispatcher.addCallback(this) {
            if (searchExpanded) {
                searchExpanded = false
                binding.toolbarSearch.text = null
                dismissKeyboard()
                updateSearchVisibility()
            } else {
                backPressedSubject.onNext(NavItem.BACK)
            }
        }

        binding.appBarLayout.addOnOffsetChangedListener { _, offset ->
            appBarOffset = offset
            updateSystemBarBackdrops()
        }
        binding.drawerLayout.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) {
                drawerOffset = slideOffset
                if (isGlass) glassPage?.isStill = slideOffset > 0
                updateSystemBarBackdrops()
            }

            override fun onDrawerOpened(drawerView: View) = updateDrawerSwipe()
            override fun onDrawerClosed(drawerView: View) = updateDrawerSwipe()
        })
        prefs.drawerSwipe.asObservable()
            .autoDispose(scope(Lifecycle.Event.ON_DESTROY))
            .subscribe { updateDrawerSwipe() }

        snackbarBinding = MainPermissionHintBinding.bind(binding.snackbar.inflate()).also {
            it.snackbarButton.clicks()
                .autoDispose(scope(Lifecycle.Event.ON_DESTROY))
                .subscribe(snackbarButtonIntent)
        }

        syncingBinding = MainSyncingBinding.bind(binding.syncing.inflate()).also {
            it.syncingProgress.progressTintList = ColorStateList.valueOf(theme.blockingFirst().theme)
            it.syncingProgress.indeterminateTintList = ColorStateList.valueOf(theme.blockingFirst().theme)
        }

        if (isGlass) floatBanners()

        toggle.syncState()
        binding.toolbar.setNavigationOnClickListener {
            dismissKeyboard()
            homeIntent.onNext(Unit)
        }

        binding.toolbarSearchIcon.setOnClickListener {
            searchExpanded = true
            updateSearchVisibility()
            binding.toolbarSearch.showKeyboard()
        }
        binding.searchBack.setOnClickListener { clearSearch() }
        binding.searchClear.setOnClickListener { binding.toolbarSearch.text = null }
        binding.toolbarSearch.textChanges()
            .autoDispose(scope())
            .subscribe { text -> binding.searchClear.isInvisible = text.isEmpty() }

        binding.toolbarUnreadBadge.setOnClickListener {
            scrollToNextUnread()
        }

        binding.toolbarSearch.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && binding.toolbarSearch.text.isNullOrEmpty()) {
                searchExpanded = false
                updateSearchVisibility()
            }
        }

        itemTouchCallback.adapter = conversationsAdapter
        binding.recyclerView.addItemDecoration(GroupHeadingDecoration(binding.recyclerView))
        binding.recyclerView.keepRowsForReuse(kinds = 2)
        conversationsAdapter.autoScrollToStart(binding.recyclerView)
        conversationsAdapter.pictureClicks
            .autoDispose(scope())
            .subscribe { (picture, conversation) ->
                conversationMenu.show(this, conversation, conversationsAdapter.colorOf(conversation), picture, inList = true) { itemId ->
                    conversationMenuIntent.onNext(itemId to conversation.id)
                }
            }

        // Recount unread whenever the list on screen changes
        conversationsAdapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() = updateSearchVisibility()
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = updateSearchVisibility()
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) = updateSearchVisibility()
            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = updateSearchVisibility()
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = updateSearchVisibility()
            override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) = updateSearchVisibility()
        })

        // Scroll-to-top button: appear on first scroll down, vanish when back at top
        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val shouldShow = recyclerView.canScrollVertically(-1) && lastState?.page !is Searching
                if (shouldShow == scrollToTopVisible) return
                scrollToTopVisible = shouldShow
                binding.scrollToTop.animate().cancel()
                if (shouldShow) {
                    binding.scrollToTop.scaleX = 0.7f
                    binding.scrollToTop.scaleY = 0.7f
                    binding.scrollToTop.alpha = 0f
                    binding.scrollToTop.isVisible = true
                    binding.scrollToTop.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).start()
                } else {
                    binding.scrollToTop.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(200)
                        .withEndAction { binding.scrollToTop.isVisible = false }.start()
                }
            }
        })
        binding.scrollToTop.setOnClickListener {
            val lm = binding.recyclerView.layoutManager as? LinearLayoutManager
            if ((lm?.findFirstVisibleItemPosition() ?: 0) > 20) {
                // Jump to position 20 so the smooth scroll covers enough distance to be visible.
                binding.recyclerView.scrollToPosition(20)
                binding.recyclerView.post { binding.recyclerView.smoothScrollToPosition(0) }
            } else {
                binding.recyclerView.smoothScrollToPosition(0)
            }
            showToolbar(animate = true)
        }

        // Don't allow clicks to pass through the drawer layout
        binding.drawer.root.clicks().autoDispose(scope()).subscribe()
        binding.drawer.journal.isVisible = BuildConfig.DEBUG
        listOf(binding.testBadge, binding.drawer.testBadge).forEach { badge -> badge.root.isVisible = BuildConfig.TRIAL }

        // Apply the theme color to all dynamic UI elements
        headerTheme
                .autoDispose(scope())
                .subscribe { theme ->
                    val density = resources.displayMetrics.density
                    // Anything sitting on the theme color follows the status-bar icon rule. Computed
                    // here rather than read from toolbarContentColor: this subscription is registered
                    // in onCreate, so it fires before ThemedActivity's own in onPostCreate.
                    val onTheme = colors.contentColorOnTheme(theme.theme)
                    val onToolbar = headerContentColorOf(theme.theme)

                    // Drawer: the entry showing is a pill in the theme colour, its icon and text in the
                    // colour that reads on it; the others keep their own icon colour
                    val activated = intArrayOf(android.R.attr.state_activated)
                    fun onPill(rest: Int) = ColorStateList(arrayOf(activated, intArrayOf()), intArrayOf(onTheme, rest))
                    binding.drawer.inboxIcon.imageTintList = onPill(theme.theme)
                    binding.drawer.archivedIcon.imageTintList =
                        onPill(ContextCompat.getColor(this, R.color.drawerIconArchived))
                    val textPrimary = resolveThemeColor(android.R.attr.textColorPrimary)
                    binding.drawer.inboxText.setTextColor(onPill(textPrimary))
                    binding.drawer.archivedText.setTextColor(onPill(textPrimary))
                    binding.drawer.inboxSummary.setTextColor(ColorStateList(arrayOf(activated, intArrayOf()),
                        intArrayOf(ColorUtils.setAlphaComponent(onTheme, 0xCC),
                            resolveThemeColor(android.R.attr.textColorSecondary))))

                    // Progress bar and misc drawer views
                    syncingBinding.syncingProgress.progressTintList = ColorStateList.valueOf(theme.theme)
                    syncingBinding.syncingProgress.indeterminateTintList = ColorStateList.valueOf(theme.theme)
                    binding.drawer.rateIcon.setTint(theme.theme)

                    binding.compose.setTint(onTheme)
                    binding.scrollToTop.setTint(onTheme)
                    if (isGlass) {
                        binding.compose.setBackgroundTint(theme.theme)
                        binding.scrollToTop.setBackgroundTint(theme.theme)
                    } else {
                        // Compose FAB, a rounded square in the theme colour
                        val cornerPx = 16f * density
                        val composeBackground = GradientDrawable().apply {
                            setColor(theme.theme)
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = cornerPx
                        }
                        val composeMask = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = cornerPx
                            setColor(Color.WHITE)
                        }
                        binding.compose.background = RippleDrawable(
                            ColorStateList.valueOf(ColorUtils.setAlphaComponent(onTheme, 0x40)),
                            composeBackground, composeMask
                        )

                        // Scroll-to-top, a disc in the theme colour
                        val scrollBackground = GradientDrawable().apply {
                            setColor(theme.theme)
                            shape = GradientDrawable.OVAL
                        }
                        val scrollMask = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.WHITE)
                        }
                        binding.scrollToTop.background = RippleDrawable(
                            ColorStateList.valueOf(ColorUtils.setAlphaComponent(onTheme, 0x40)),
                            scrollBackground, scrollMask
                        )
                    }

                    // Toolbar content: search icon, unread envelope and its count badge all sit on the
                    // themed toolbar, so they take the same color as the status-bar icons above them.
                    binding.toolbarSearchIcon.setTint(onToolbar)
                    binding.toolbarUnreadIcon.setTint(onToolbar)
                    binding.toolbarUnreadCount.setTextColor(onTheme)
                    // The badge is filled with the theme color on a toolbar of that same color, so its
                    // border is the only thing that separates the two: it has to stay legible too.
                    (binding.toolbarUnreadCount.background as? GradientDrawable)?.apply {
                        mutate()
                        setColor(theme.theme)
                        // On neutral glass the colour stands out by itself
                        setStroke(if (isHeaderColored) (1.5f * density).toInt() else 0, onTheme)
                    }

                    // The search row lies on the toolbar's background, so it reads the same way
                    binding.searchBack.setTint(onToolbar)
                    binding.searchClear.setTint(onToolbar)
                    binding.toolbarSearch.setTextColor(onToolbar)
                    binding.toolbarSearch.setHintTextColor(ColorUtils.setAlphaComponent(onToolbar, 0xB3))
                    binding.toolbarSearch.tintTextHandles(onToolbar)

                    // The drawer arrow / hamburger is drawn by ActionBarDrawerToggle, outside the
                    // toolbar's own icon tinting, so it needs the color applied here as well.
                    toggle.drawerArrowDrawable.color = onToolbar

                    // Drawer logo tile, in the theme colour like the compose button
                    binding.drawer.drawerLogo.background = GradientDrawable().apply {
                        setColor(theme.theme)
                        cornerRadius = 14f * density
                    }
                    binding.drawer.drawerLogo.clipToOutline = true

                    // Every drawer entry ripples within its pill; the entry showing fills it
                    val pillRadius = 26f * density
                    fun pill(color: Int) = GradientDrawable().apply { cornerRadius = pillRadius; setColor(color) }
                    val rippleColor = ColorStateList.valueOf(
                        resolveThemeColor(android.R.attr.colorControlHighlight))
                    with(binding.drawer) {
                        listOf(inbox, archived, backup, scheduled, blocking, messageUtils, templates,
                            settings, invite, about, journal)
                    }.forEach { row ->
                        val states = StateListDrawable().apply {
                            addState(activated, pill(theme.theme))
                            addState(intArrayOf(), pill(Color.TRANSPARENT))
                        }
                        row.background = RippleDrawable(rippleColor, states, pill(Color.WHITE))
                    }
                }
    }

    // Edge-to-edge: the toolbar's themed background, and the drawer header's, extend behind the
    // status bar; the list draws behind the transparent nav bar (clipToPadding is already false)
    // while everything interactive is lifted above it. Without it, the screen keeps clear of both
    // bars like any other.
    /** The menu slides in over both system bars, edge to edge or not, as AukDialer's does */
    override val drawsOwnSystemBars: Boolean get() = true

    override fun paintOwnSystemBars(color: Int) {
        if (::binding.isInitialized) binding.drawerLayout.setBackgroundColor(color)
    }

    override fun onApplyEdgeToEdgeInsets(top: Int, bottom: Int) {
        val edgeToEdge = isEdgeToEdge()
        // Out of edge-to-edge the screen reaches the sides itself and paints the bands there like
        // the others, for the menu and its shade to cover them too
        val contentLeft = if (edgeToEdge) sideInsetLeft else 0
        val contentRight = if (edgeToEdge) sideInsetRight else 0
        findViewById<View>(android.R.id.content)?.applyInsetPadding(left = contentLeft, right = contentRight)
        binding.drawer.drawerHeader.applyInsetTop(top)
        binding.drawer.root.applyInsetPadding(left = sideInsetLeft - contentLeft, bottom = bottom)
        if (!edgeToEdge) {
            // Clear of the bars, over the bands of the bar colour painted behind it
            binding.mainContent.applyInsetMargins(sideInsetLeft, top, sideInsetRight, bottom)
            updateSystemBarBackdrops()
            return
        }
        statusBarHeight = top
        if (isGlass) {
            binding.appBarLayout.applyInsetPadding(top = top)
            statusBarScrim?.setBarHeight(top)
            leaveRoomForHeader(top)
        } else {
            binding.toolbar.applyInsetTop(top)
            binding.searchBar.applyInsetTop(top)
        }
        binding.recyclerView.applyInsetPadding(bottom = bottom)
        binding.compose.applyInsetBottomMargin(bottom)
        binding.scrollToTop.applyInsetBottomMargin(bottom)
        listOfNotNull(
            if (::snackbarBinding.isInitialized) snackbarBinding.root else null,
            if (::syncingBinding.isInitialized) syncingBinding.root else null
        ).forEach { banner ->
            if (isGlass) banner.applyInsetBottomMargin(bottom) else banner.applyInsetPadding(bottom = bottom)
        }
        updateSystemBarBackdrops()
    }

    /**
     * Swiping in from the edge opens the menu only when the setting is on; once open, it can always
     * be swiped closed. The hidden conversations have a way back in place of the menu.
     */
    private fun updateDrawerSwipe() {
        val swipe = (prefs.drawerSwipe.get() && !showsHidden) || binding.drawerLayout.isDrawerOpen(GravityCompat.START)
        binding.drawerLayout.setDrawerLockMode(
            if (swipe) DrawerLayout.LOCK_MODE_UNLOCKED else DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
    }

    /**
     * The status bar shows the toolbar, in the theme colour, until the drawer slides in over it, its
     * own background reaching up behind the bar, or in edge-to-edge the toolbar scrolls away from
     * under it, leaving the list. The navigation bar shows what the screen has under it until the
     * drawer covers it too.
     */
    private fun updateSystemBarBackdrops() {
        val drawer = resolveThemeColor(R.attr.bubbleColor).takeIf { drawerOffset >= 0.5f }
        // The menu opens from the left, away from a navigation bar standing on the right
        setNavigationBarBackdrop(drawer.takeUnless { navigationBarOnRight })
        val backdrop = when {
            drawer != null -> drawer
            !isEdgeToEdge() -> null
            // Set by the insets ahead of any layout, unlike the measured height
            binding.toolbar.layoutParams.height + appBarOffset < statusBarHeight / 2 ->
                resolveThemeColor(android.R.attr.windowBackground)
            else -> null
        }
        setStatusBarBackdrop(backdrop)
    }

    override fun onNewIntent(intent: Intent?) =
        intent?.let {
            super.onNewIntent(intent)
            it.run(onNewIntentIntent::onNext)
        } ?: Unit

    override fun render(state: MainState) {
        if (state.hasError) {
            finish()
            return
        }

        dialogHost.render(state.dialog)

        conversationsAdapter.hasScheduledConversation = state.scheduledConversationIds
        conversationsAdapter.unreadCounts = state.unreadCounts

        val listing = state.page as? Listing
        val selectedConversations = listing?.selected ?: 0
        val hidden = listing?.list == ConversationList.HIDDEN
        if (hidden != showsHidden) {
            showsHidden = hidden
            updateDrawerSwipe()
        }

        lastState = state
        updateSearchVisibility(state)

        binding.toolbar.menu.apply {
            findItem(R.id.select_all)?.isVisible =
                (conversationsAdapter.itemCount > 1) && selectedConversations != 0
            findItem(R.id.archive)?.isVisible =
                listing?.list == ConversationList.INBOX && selectedConversations != 0
            findItem(R.id.unarchive)?.isVisible =
                listing?.list == ConversationList.ARCHIVED && selectedConversations != 0
            findItem(R.id.hide)?.isVisible = !hidden && selectedConversations != 0
            findItem(R.id.unhide)?.isVisible = hidden && selectedConversations != 0
            findItem(R.id.hidden_notifications)?.isVisible = hidden && selectedConversations == 0
            findItem(R.id.delete)?.isVisible = selectedConversations != 0
            findItem(R.id.add)?.isVisible = listing?.addContact == true && selectedConversations != 0
            findItem(R.id.pin)?.isVisible = listing?.markPinned == true && selectedConversations != 0
            findItem(R.id.unpin)?.isVisible = listing?.markPinned == false && selectedConversations != 0
            findItem(R.id.read)?.isVisible = (listing?.markRead == true && selectedConversations != 0) ||
                    selectedConversations > 1
            findItem(R.id.unread)?.isVisible = (listing?.markRead == false && selectedConversations != 0) ||
                    selectedConversations > 1
            findItem(R.id.block)?.isVisible = selectedConversations != 0
            findItem(R.id.rename)?.isVisible = selectedConversations == 1
        }

        // rate dialog permanently hidden

        binding.compose.setVisible(listing != null && !hidden)
        conversationsAdapter.emptyView = binding.empty.takeIf { listing != null }
        searchAdapter.emptyView = binding.empty.takeIf { state.page is Searching }

        when (state.page) {
            is Listing -> {
                val list = state.page.list
                showBackButton(selectedConversations > 0 || hidden)
                title = when {
                    selectedConversations > 0 -> resources.getQuantityString(
                        R.plurals.main_title_selected, selectedConversations, selectedConversations)
                    else -> getString(when (list) {
                        ConversationList.INBOX -> R.string.launcher_name
                        ConversationList.ARCHIVED -> R.string.title_archived
                        ConversationList.HIDDEN -> R.string.hidden_title
                    })
                }
                if (binding.recyclerView.adapter !== conversationsAdapter)
                    binding.recyclerView.adapter = conversationsAdapter
                state.page.data?.let { conversationsAdapter.data = it }
                itemTouchCallback.list = list
                itemTouchHelper.attachToRecyclerView(binding.recyclerView)
                binding.empty.setText(when (list) {
                    ConversationList.INBOX -> R.string.inbox_empty_text
                    ConversationList.ARCHIVED -> R.string.archived_empty_text
                    ConversationList.HIDDEN -> R.string.hidden_empty_text
                })
            }

            is Searching -> {
                showBackButton(true)
                if (binding.recyclerView.adapter !== searchAdapter) binding.recyclerView.adapter = searchAdapter
                val before = searchAdapter.data.firstOrNull()
                searchAdapter.data = state.page.data ?: listOf()
                // Another search starts from its first result
                if (before != null && before.query != searchAdapter.data.firstOrNull()?.query) {
                    binding.recyclerView.scrollToPosition(0)
                }
                itemTouchHelper.attachToRecyclerView(null)
                binding.empty.setText(R.string.inbox_search_empty_text)
            }
        }

        // The conversations run edge to edge, as Google Messages lists them; search results keep
        // the gutter their blocks sit in
        val gutter = if (binding.recyclerView.adapter === conversationsAdapter) 0 else LIST_GUTTER_DP.dpToPx(this)
        binding.recyclerView.setSidePadding(gutter)

        // Pin the toolbar during multi-selection, and while a bottom banner (the default-SMS /
        // permission hint or the syncing bar) is shown. Those banners are anchored to the bottom of
        // the scrolling content, which extends below the fold by the toolbar height, so a collapsing
        // toolbar leaves them off screen until the user scrolls. Pinning keeps the content within the
        // visible area so the banner stays put. Restore the collapsing toolbar once neither applies.
        val bannerShown = state.syncing !is SyncRepository.SyncProgress.Idle ||
            !state.defaultSms || !state.smsPermission || !state.contactPermission || !state.notificationPermission
        // A glass header has the content whole under it, banners included.
        val slide = headerSlide
        if (slide != null) {
            slide.pinned = selectedConversations > 0
        } else {
            val toolbarParams = binding.toolbarFrame.layoutParams as? AppBarLayout.LayoutParams
            if (selectedConversations > 0 || bannerShown) {
                toolbarParams?.scrollFlags = 0
                binding.appBarLayout.setExpanded(true, false)
            } else {
                toolbarParams?.scrollFlags = AppBarLayout.LayoutParams.SCROLL_FLAG_SCROLL or
                    AppBarLayout.LayoutParams.SCROLL_FLAG_ENTER_ALWAYS or
                    AppBarLayout.LayoutParams.SCROLL_FLAG_SNAP
            }
            binding.toolbarFrame.layoutParams = toolbarParams
        }

        binding.drawer.inbox.isActivated = listing?.list == ConversationList.INBOX
        binding.drawer.archived.isActivated = listing?.list == ConversationList.ARCHIVED
        // Only the inbox knows how many are unread, so the count stays as it was on other pages
        if (listing?.list == ConversationList.INBOX) {
            val unread = listing.data?.count { conversation -> conversation.unread } ?: 0
            binding.drawer.inboxSummary.setVisible(unread > 0)
            binding.drawer.inboxSummary.text =
                resources.getQuantityString(R.plurals.drawer_unread_count, unread, unread)
        }

        // The drawer is worked by the user as much as by the app, so what is applied here is a
        // change of mind, not the state of mind itself.
        //
        // Restating it on every draw meant asking the drawer to match a state that is only told
        // where the drawer went once the drawer has finished going there. A draw landing in that
        // gap, which a sync makes constant, found the drawer already gone and the state still
        // saying open, and pulled it back out. The two then disagreed the other way round, and
        // since the reopening was read as neither open nor closed while it lasted, nothing put it
        // back: the drawer stayed out and refused to close again.
        if (state.drawerOpen != appliedDrawerOpen) {
            appliedDrawerOpen = state.drawerOpen
            when (state.drawerOpen) {
                true -> binding.drawerLayout.openDrawer(GravityCompat.START)
                false -> binding.drawerLayout.closeDrawer(GravityCompat.START)
            }
        }

        when (state.syncing) {
            is SyncRepository.SyncProgress.Idle -> {
                syncingBinding.root.isVisible = false
                snackbarBinding.root.isVisible = (!state.defaultSms ||
                        !state.smsPermission ||
                        !state.contactPermission ||
                        !state.notificationPermission)
            }

            is SyncRepository.SyncProgress.Running -> {
                syncingBinding.root.isVisible = true
                syncingBinding.syncingProgress.max = state.syncing.max
                progressAnimator.apply {
                    setIntValues(syncingBinding.syncingProgress.progress, state.syncing.progress)
                }.start()
                syncingBinding.syncingProgress.isIndeterminate = state.syncing.indeterminate
                snackbarBinding.root.isVisible = false
            }

            is SyncRepository.SyncProgress.ParsingEmojis -> {
                syncingBinding.root.isVisible = true
                syncingBinding.syncingLabel.setText(getString(R.string.main_sync_emojis))
                syncingBinding.syncingProgress.max = state.syncing.max
                progressAnimator.apply {
                    setIntValues(syncingBinding.syncingProgress.progress, state.syncing.progress)
                }.start()
                syncingBinding.syncingProgress.isIndeterminate = state.syncing.indeterminate
                snackbarBinding.root.isVisible = false
            }
        }

        when {
            !state.defaultSms -> {
                snackbarBinding.snackbarTitle.setText(R.string.main_default_sms_title)
                snackbarBinding.snackbarMessage.setText(R.string.main_default_sms_message)
                snackbarBinding.snackbarButton.setText(R.string.main_default_sms_change)
            }

            !state.smsPermission -> {
                snackbarBinding.snackbarTitle.setText(R.string.main_permission_required)
                snackbarBinding.snackbarMessage.setText(R.string.main_permission_sms)
                snackbarBinding.snackbarButton.setText(R.string.main_permission_allow)
            }

            !state.contactPermission -> {
                snackbarBinding.snackbarTitle.setText(R.string.main_permission_required)
                snackbarBinding.snackbarMessage.setText(R.string.main_permission_contacts)
                snackbarBinding.snackbarButton.setText(R.string.main_permission_allow)
            }

            !state.notificationPermission -> {
                snackbarBinding.snackbarTitle.setText(R.string.main_permission_required)
                snackbarBinding.snackbarMessage.setText(R.string.main_permission_notifications)
                snackbarBinding.snackbarButton.setText(R.string.main_permission_allow)
            }
        }
    }

    /**
     * The list's animator, set aside while the screen is out of sight: what changed meanwhile, like
     * the conversation just written to rising to the top, is laid out on the way back, and would be
     * animated then, in front of the user, rather than when it happened
     */
    private var pausedListAnimator: RecyclerView.ItemAnimator? = null

    override fun onStart() {
        super.onStart()
        pausedListAnimator?.let { animator ->
            // Back once the changes are laid out, for the first frame to show them already done
            binding.recyclerView.doOnPreDraw { (it as RecyclerView).itemAnimator = animator }
            pausedListAnimator = null
        }
    }

    override fun onStop() {
        super.onStop()
        // Already aside when the screen left again before showing a frame
        binding.recyclerView.itemAnimator?.let { pausedListAnimator = it }
        binding.recyclerView.itemAnimator = null
    }

    override fun onResume() {
        super.onResume()
        activityResumedIntent.onNext(true)
        updateSearchVisibility()
    }

    override fun onPause() =
        super.onPause().also { activityResumedIntent.onNext(false) }

    override fun onDestroy() = super.onDestroy().also {
        disposables.dispose()
        // Closed without reporting it: the state keeps the dialog, and that is what lets the
        // rebuilt screen show it again instead of leaving its window behind.
        dialogHost.close()
    }

    /** The drawer's menu button, or the back chevron while selecting or searching */
    override fun showBackButton(show: Boolean) {
        binding.toolbar.navigationIcon = when (show) {
            true -> backChevron.apply { setTint(toolbarContentColor) }
            false -> toggle.drawerArrowDrawable.apply { color = toolbarContentColor }
        }
    }

    override fun requestDefaultSms() =
        navigator.showDefaultSmsDialog(this)

    override fun requestPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_CONTACTS
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            permissions += Manifest.permission.POST_NOTIFICATIONS

        note { "asking for ${permissions.size} permissions, Android ${Build.VERSION.SDK_INT}" }
        ActivityCompat.requestPermissions(this, permissions.toTypedArray(), 0)
    }

    override fun shouldShowNotificationRationale(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.POST_NOTIFICATIONS)

    /**
     * Unrolls the search row from the right edge over the whole toolbar, or rolls it back there,
     * from wherever an unfinished roll left it
     */
    private fun showSearchBar(show: Boolean) {
        if (show == searchBarShown) return
        searchBarShown = show
        val bar = binding.searchBar
        if (show) {
            // A copy of the toolbar's own background. Over glass there is none to cover the toolbar
            // with, which fades away under the row instead.
            bar.background = binding.toolbar.background?.constantState?.newDrawable()?.mutate()
            bar.isVisible = true
        }
        val from = bar.clipBounds?.left ?: if (show) bar.width else 0
        searchReveal?.cancel()
        searchReveal = ValueAnimator.ofInt(from, if (show) 0 else bar.width).apply {
            duration = SEARCH_REVEAL_MILLIS
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener { animator ->
                val left = animator.animatedValue as Int
                bar.clipBounds = Rect(left, 0, bar.width, bar.height)
                if (isGlass) binding.toolbar.alpha = left / bar.width.toFloat()
            }
            doOnEnd {
                bar.clipBounds = null
                if (!searchBarShown) bar.isInvisible = true
            }
            start()
        }
    }

    override fun clearSearch() {
        dismissKeyboard()
        binding.toolbarSearch.text = null
        searchExpanded = false
        updateSearchVisibility()
    }

    override fun clearSelection() = conversationsAdapter.clearSelection()

    override fun toggleSelectAll() = conversationsAdapter.toggleSelectAll()

    override fun themeChanged() = binding.recyclerView.scrapViews()

    override fun blockConversations(conversations: List<Long>) {
        blockingDialog.show(conversations, true) {
            showUndoSnackbar(R.plurals.toast_blocked, conversations.size) {
                blockingDialog.show(conversations, false)
            }
        }
    }

    private fun buildDialog(spec: MainDialog): AlertDialog = when (spec) {
        is MainDialog.DeleteConversations -> {
            val count = spec.conversationIds.size
            AlertDialog.Builder(this)
                .setTitle(R.string.dialog_delete_title)
                .setMessage(resources.getQuantityString(R.plurals.dialog_delete_message, count, count))
                .setPositiveButton(R.string.button_delete) { _, _ ->
                    confirmDeleteIntent.onNext(spec.conversationIds)
                }
                .setNegativeButton(R.string.button_cancel, null)
                .create()
        }

        is MainDialog.HideConversations -> hideDialog(this) { confirmHideIntent.onNext(spec.conversationIds) }

        is MainDialog.HiddenNotifications -> AlertDialog.Builder(this)
            .setTitle(R.string.info_notifications)
            .setSingleChoiceItems(
                arrayOf(getString(R.string.hidden_notifications_none), getString(R.string.hidden_notifications_neutral)),
                if (spec.enabled) 1 else 0
            ) { dialog, choice ->
                hiddenNotificationsIntent.onNext(choice == 1)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.button_cancel, null)
            .create()

        is MainDialog.RenameConversation -> TextInputDialog(
            this,
            colors,
            colors.theme().theme,
            getString(R.string.info_name)
        ) { name -> renameConversationIntent.onNext(spec.conversationId to name) }
            .setText(spec.currentName)
    }

    private fun updateSearchVisibility(state: MainState? = lastState) {
        if (state == null) return
        val listing = state.page as? Listing
        val isInbox = listing?.list == ConversationList.INBOX && listing.selected == 0
        val isSearching = state.page is Searching
        // The toolbar keeps its title and icons under the search row, which uncovers them as it
        // rolls back
        val showInboxIcons = isInbox
        showSearchBar(isSearching || (isInbox && searchExpanded))
        binding.toolbarSearchIcon.setVisible(showInboxIcons)
        binding.toolbarLogoGroup.setVisible(!isSearching)
        val unreadCount = if (showInboxIcons) {
            listing?.data?.count { conversation -> conversation.unread } ?: 0
        } else 0
        if (showInboxIcons) {
            binding.toolbarUnreadCount.text = "$unreadCount"
            // Read out as the count it is, rather than as a bare number
            binding.toolbarUnreadBadge.contentDescription =
                resources.getQuantityString(R.plurals.drawer_unread_count, unreadCount, unreadCount)
        }
        binding.toolbarUnreadBadge.setVisible(showInboxIcons && unreadCount > 0)
        // Hide scroll-to-top when search is active
        if (isSearching || (isInbox && searchExpanded)) {
            scrollToTopVisible = false
            binding.scrollToTop.isVisible = false
        }
    }

    private fun scrollToNextUnread() {
        val unreadPositions = (0 until conversationsAdapter.itemCount)
            .filter { conversationsAdapter.getItem(it).unread }
        if (unreadPositions.isEmpty()) return

        val targetPos = unreadPositions[nextUnreadIndex % unreadPositions.size]
        nextUnreadIndex++

        val lm = binding.recyclerView.layoutManager as? LinearLayoutManager ?: return

        fun flashTarget() {
            binding.recyclerView.findViewHolderForAdapterPosition(targetPos)
                ?.itemView?.let { v ->
                    ObjectAnimator.ofFloat(v, "alpha", 1f, 0.25f, 1f, 0.25f, 1f)
                        .apply { duration = 1800 }
                        .start()
                }
        }

        val scroller = object : LinearSmoothScroller(this) {
            override fun calculateDtToFit(
                viewStart: Int, viewEnd: Int,
                boxStart: Int, boxEnd: Int,
                snapPreference: Int
            ): Int = (boxStart + (boxEnd - boxStart) / 2) - (viewStart + (viewEnd - viewStart) / 2)
        }

        val idleListener = object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    recyclerView.removeOnScrollListener(this)
                    flashTarget()
                }
            }
        }
        binding.recyclerView.addOnScrollListener(idleListener)
        scroller.targetPosition = targetPos
        lm.startSmoothScroll(scroller)

        // Fallback: if item is already at the target (no scroll needed), animate immediately
        binding.recyclerView.post {
            if (binding.recyclerView.scrollState == RecyclerView.SCROLL_STATE_IDLE) {
                binding.recyclerView.removeOnScrollListener(idleListener)
                flashTarget()
            }
        }
    }

    override fun copyJournal() {
        Single.fromCallable { Journal.forPaste(applicationContext, people.names()) }
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .autoDispose(scope())
            .subscribe { journal ->
                ClipboardUtils.copy(this, journal)
                // Android says so itself from 13 on
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) makeToast(R.string.journal_copied)
            }
    }

    override fun showArchivedSnackbar(countConversationsArchived: Int, isArchiving: Boolean) =
        showUndoSnackbar(
            if (isArchiving) R.plurals.toast_archived else R.plurals.toast_unarchived,
            countConversationsArchived
        ) { undoArchiveIntent.onNext(Unit) }

    /** Says what was just done to [count] conversations, and offers to undo it */
    private fun showUndoSnackbar(@PluralsRes text: Int, count: Int, undo: () -> Unit) =
        Snackbar.make(
            binding.mainContent,
            resources.getQuantityString(text, count, count),
            if (count < 10) Snackbar.LENGTH_LONG else Snackbar.LENGTH_INDEFINITE
        ).let {
            it.setAction(R.string.button_undo) { undo() }
            glassList?.takeIf { isGlass }?.let { list ->
                it.view.updateLayoutParams<ViewGroup.MarginLayoutParams> { setGlassBarMargins(this@MainActivity) }
                it.view.setGlassBackground(list, GlassLook(16.dpToPx(this).toFloat(), GlassLook.COLOURED_ALPHA),
                    getColorCompat(R.color.snackbarGlass))
            }
            it.setActionTextColor(Colors.readableOnDark(colors.theme().theme))
            it.show()
        }

    override fun onCreateOptionsMenu(menu: Menu?) =
        menu?.let {
            menuInflater.inflate(R.menu.main, it)
            super.onCreateOptionsMenu(it)
        } ?: false

    override fun onOptionsItemSelected(item: MenuItem) =
        optionsItemIntent.onNext(item.itemId).let { true }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        if (searchExpanded && lastState?.page is Listing && ev?.action == MotionEvent.ACTION_DOWN) {
            val toolbarBounds = Rect()
            binding.toolbar.getGlobalVisibleRect(toolbarBounds)
            if (!toolbarBounds.contains(ev.rawX.toInt(), ev.rawY.toInt())) {
                clearSearch()
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun unlockHidden() = hiddenUnlock.ask()

    /** The hidden conversations are a page here, which gives way to the inbox */
    override fun onHiddenClosed() = Unit

    override fun drawerToggled(opened: Boolean) {
        if (opened) {
            dismissKeyboard()
            if (searchExpanded) {
                searchExpanded = false
                binding.toolbarSearch.text = null
                updateSearchVisibility()
            }
            if (!binding.drawer.inbox.isInTouchMode)
                binding.drawer.inbox.requestFocus()
        }
    }

    companion object {
        /** The side gutter the search results' blocks sit in */
        private const val LIST_GUTTER_DP = 12
    }

    override fun onSaveInstanceState(outState: Bundle) {
        conversationsAdapter.saveSelection(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        conversationsAdapter.restoreSelection(savedInstanceState)
    }

}
