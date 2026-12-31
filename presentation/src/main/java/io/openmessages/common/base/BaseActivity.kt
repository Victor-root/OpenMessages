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
package io.openmessages.common.base

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AbsListView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.doOnLayout
import androidx.core.view.iterator
import androidx.core.view.marginBottom
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView
import io.openmessages.BuildConfig
import io.openmessages.R
import io.openmessages.common.glass.GlassLook
import io.openmessages.common.glass.GlassScreen
import io.openmessages.common.glass.GlassSource
import io.openmessages.common.glass.glassLook
import io.openmessages.common.glass.isGlassPossible
import io.openmessages.common.glass.tintGlass
import io.openmessages.common.hidden.HiddenAccess
import io.openmessages.common.journal.tellsHiding
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.applyHeaderInset
import io.openmessages.common.util.extensions.applyInsetBottomMargin
import io.openmessages.common.util.extensions.applyInsetPadding
import io.openmessages.common.util.extensions.applyInsetTop
import io.openmessages.common.util.extensions.resolveThemeColor
import io.openmessages.common.widget.MenuCard
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.disposables.CompositeDisposable
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.subjects.BehaviorSubject
import io.reactivex.rxjava3.subjects.Subject
import javax.inject.Inject

abstract class BaseActivity : AppCompatActivity() {
    @Inject lateinit var prefs: Preferences
    @Inject lateinit var colors: Colors
    @Inject lateinit var hiddenAccess: HiddenAccess

    protected val menu: Subject<Menu> = BehaviorSubject.create()

    protected val toolbar: Toolbar? get() = findViewById(R.id.toolbar)
    protected val toolbarTitle: TextView? get() = findViewById(R.id.toolbarTitle)

    /**
     * Colour for everything drawn on the themed toolbar, kept in step with the status-bar icons.
     * Refreshed by [applyToolbarContentColor]; screens that tint a toolbar view outside the theme
     * subscription (a menu icon rebuilt at render time, a drawer arrow) read it from here instead of
     * hard-coding white.
     */
    protected var toolbarContentColor: Int = Color.WHITE
        private set

    /** Whether this screen participates in edge-to-edge. Floating/dialog windows opt out. */
    protected open val supportsEdgeToEdge: Boolean get() = true

    protected fun isEdgeToEdge(): Boolean = supportsEdgeToEdge && prefs.edgeToEdge.get()

    /** Whether this screen follows the glass effect. Floating windows, with nothing behind them, don't. */
    protected open val supportsGlass: Boolean get() = true

    /** Whether the header and the floating buttons of this screen are glass over its content */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    val isGlass: Boolean by lazy { isGlassPossible && supportsGlass && prefs.glassEffect.get() }

    /** The colour of a glass header, before it takes any of the theme's */
    protected open val glassTint: Int get() = resolveThemeColor(R.attr.cardColor)

    /** What wears the glass of the header */
    protected open val glassHeader: View? get() = toolbar

    /** How much of the theme colour a glass header takes, from 0 to 1 */
    protected val glassColorShare: Float get() = prefs.glassColor.get() / Preferences.GLASS_COLOR_MAX.toFloat()

    /** The whole screen, for what opens over it in a window of its own to be glass, where it is */
    var glassSource: GlassSource? = null
        private set

    /** This screen's glass header over its content, on the screens that don't lay their glass out themselves */
    private var glassScreen: GlassScreen? = null

    /** The colour of the header and the system bars where the theme is [themeColor], as glass shows it */
    protected fun barColorOf(themeColor: Int): Int =
        if (isGlass) glassLook(glassTintOf(themeColor), glassTintAlpha) else themeColor

    /** The colour of what is drawn on the header where the theme is [themeColor] */
    protected fun headerContentColorOf(themeColor: Int): Int {
        if (!isGlass) return colors.contentColorOnTheme(themeColor)
        // Over the bare screen, a block of a list, or a bubble in the theme colour
        val behind = listOf(resolveThemeColor(android.R.attr.windowBackground), glassTint, themeColor)
        return colors.mostLegibleOn(
            *behind.map { glassLook(glassTintOf(themeColor), glassTintAlpha, it) }.toIntArray())
    }

    /** Whether the icons of a system bar showing [color] are dark, as the header beside it has its own */
    private fun needsDarkIcons(color: Int): Boolean =
        if (isGlass) colors.mostLegibleOn(color) != Color.WHITE else colors.useDarkSystemBarIcons(color)

    private fun glassTintOf(themeColor: Int): Int = ColorUtils.blendARGB(glassTint, themeColor, glassColorShare)

    /**
     * How much of its colour a glass header keeps: as much as a coloured button from halfway up, or
     * its title is lost over a bright bubble or picture scrolling by
     */
    private val glassTintAlpha: Float
        get() = (GlassLook.NEUTRAL_ALPHA + glassColorShare / 2).coerceAtMost(GlassLook.COLOURED_ALPHA)

    /** Whether the header is closer to the theme colour than to neutral, which would lose that colour on it */
    protected val isHeaderColored: Boolean get() = !isGlass || glassColorShare > 0.5f

    /** The theme colour the header and the system bars were last shown in */
    var shownThemeColor: Int = Color.TRANSPARENT
        private set

    /** Shows the header and the system bars in [themeColor], or in what glass takes of it */
    fun showThemeColor(themeColor: Int) {
        shownThemeColor = themeColor
        // Transparent bars behind content (edge-to-edge) or opaque themed bars, plus the
        // correct light/dark icon contrast for each
        applySystemBars(barColorOf(themeColor))
        // The toolbar is the theme colour, flat, as in AukDialer, unless it is glass
        if (isGlass) glassHeader?.tintGlass(glassTintOf(themeColor), glassTintAlpha)
        else toolbar?.background = ColorDrawable(themeColor)
    }

    /**
     * Whether, out of edge-to-edge too, the screen lays itself out behind the system bars and paints
     * their bands itself, see [paintOwnSystemBars]: so that something can slide in over them, like
     * the main screen's menu
     */
    protected open val drawsOwnSystemBars: Boolean get() = false

    /**
     * Whether the window draws behind the system bars: by choice in edge-to-edge, and from Android
     * 15 on for every window that isn't floating, whatever the app asks for
     */
    private fun drawsBehindSystemBars(): Boolean = isEdgeToEdge() || drawsOwnSystemBars ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && !window.isFloating)

    /**
     * What shows behind the system bars from Android 15 on, where the system no longer paints them
     * and the app does: the veil behind the navigation bar in edge-to-edge, or the bar colour behind
     * both bars in the original look
     */
    private val systemBarsBackground = SystemBarsDrawable()

    /** The colour last given to [applySystemBars] */
    private var systemBarColor: Int = Color.TRANSPARENT

    /** What shows behind the status bar where that isn't [systemBarColor], see [setStatusBarBackdrop] */
    private var statusBarBackdrop: Int? = null

    /** What the navigation bar is painted where it isn't the usual, see [setNavigationBarBackdrop] */
    private var navigationBarBackdrop: Int? = null

    private val followed = CompositeDisposable()

    /** Whether this screen shows something of the hidden conversations: it then closes along with them */
    protected var showsHidden = false
        set(value) {
            if (field == value) return
            field = value
            protectContent()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isGlass) theme.applyStyle(R.style.ThemeOverlay_OpenMessages_Glass, true)
        if (isEdgeToEdge() || drawsOwnSystemBars) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
        }
        applySystemBars(barColorOf(prefs.theme().get()))
        onNewIntent(intent)
        // Followed while the screen lives, so the setting also covers the screen it is changed on
        followed += prefs.disableScreenshots.asObservable().subscribe { protectContent() }
        showsHidden = hiddenAccess.isOpen
        followed += hiddenAccess.closed.subscribe { if (showsHidden) onHiddenClosed() }
    }

    override fun onDestroy() {
        followed.dispose()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        hiddenAccess.onScreenResumed()
    }

    /** What every way to wait for another screen's answer comes down to */
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        if (requestCode >= 0) hiddenAccess.onAwaitingResult()
        super.startActivityForResult(intent, requestCode, options)
    }

    protected open fun onHiddenClosed() = finish()

    /**
     * Single source of truth for the system bars. [barColor] is drawn behind the status bar (the
     * toolbar / theme color). In edge-to-edge both bars are transparent, with icon brightness matched
     * to whatever shows through each; otherwise they are painted opaque with [barColor] (the app's
     * original look).
     */
    fun applySystemBars(barColor: Int) {
        systemBarColor = barColor
        // Building the window's decor reads the bar settings from the theme, over anything set on
        // the window before it, so it is built first: the first call comes before setContentView
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val edgeToEdge = isEdgeToEdge()
        // In edge-to-edge the nav icons sit over the window background; a light background wants dark
        // icons. Otherwise they sit over the bar colour, like the status icons.
        val lightNavIcons = needsDarkIcons(navigationBarBackdrop
                ?: if (edgeToEdge) resolveThemeColor(android.R.attr.windowBackground) else barColor)
        val navigationBandColor = navigationBarBackdrop ?: if (edgeToEdge) Color.TRANSPARENT else barColor
        // A screen that paints its own bars paints the bottom band, not one on the side
        val navigationBarColor = if (drawsOwnSystemBars) Color.TRANSPARENT else navigationBandColor

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            // Painted over the content: the nav bar always, the status bar only in the original
            // look, which in edge-to-edge shows the toolbar reaching up behind it.
            systemBarsBackground.topColor = barColor
            systemBarsBackground.bottomColor = navigationBarColor
            systemBarsBackground.sideNavigationColor = navigationBandColor
        } else {
            paintSystemBars(if (edgeToEdge || drawsOwnSystemBars) Color.TRANSPARENT else barColor, navigationBarColor)
        }
        if (drawsOwnSystemBars) paintOwnSystemBars(barColor)

        // We paint the nav veil ourselves, so disable the platform's automatic contrast scrim
        if (drawsBehindSystemBars() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        controller.isAppearanceLightNavigationBars = lightNavIcons
        applyStatusBarIcons()
    }

    /**
     * Tells the status bar what shows behind it, for its icons to stay legible: [color] where the
     * screen scrolls something else than the bar colour under it, null for the bar colour
     */
    protected fun setStatusBarBackdrop(color: Int?) {
        if (statusBarBackdrop == color) return
        statusBarBackdrop = color
        applyStatusBarIcons()
    }

    /**
     * Paints the navigation bar [color], for a sheet risen from the bottom of the screen to run on
     * into it rather than stop at a band of the toolbar's colour, or as the screen has it with null.
     * On a screen that draws its own bars, it only tells the bar's icons what shows behind them.
     */
    protected fun setNavigationBarBackdrop(color: Int?) {
        if (navigationBarBackdrop == color) return
        navigationBarBackdrop = color
        applySystemBars(systemBarColor)
    }

    /**
     * Where a screen that draws its own system bars paints their bands [color], the bar colour of
     * the original look; in edge-to-edge the screen itself runs on over those bands
     */
    protected open fun paintOwnSystemBars(color: Int) = Unit

    private fun applyStatusBarIcons() {
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars =
                needsDarkIcons(statusBarBackdrop ?: when {
                    // A glass header floats clear of the status bar, which shows the screen's background
                    isGlass && isEdgeToEdge() -> resolveThemeColor(android.R.attr.windowBackground)
                    else -> systemBarColor
                })
    }

    /**
     * Has the system paint the bars, which it only does before Android 15
     */
    @Suppress("DEPRECATION")
    private fun paintSystemBars(statusBarColor: Int, navigationBarColor: Int) {
        window.statusBarColor = statusBarColor
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.navigationBarColor = navigationBarColor
        }
        // The status bar rests over the themed toolbar, so it needs no scrim there (a screen that
        // scrolls content behind it, like the main list, fades in its own)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
        }
    }

    /**
     * Repaints the toolbar chrome for [themeColor], the same colour [showThemeColor] gets, so the
     * navigation icon, the overflow icon and the title always resolve light or dark exactly like the
     * status-bar icons immediately above them. Subclasses tinting their own toolbar views afterwards
     * read [toolbarContentColor].
     */
    protected fun applyToolbarContentColor(themeColor: Int) {
        toolbarContentColor = headerContentColorOf(themeColor)
        toolbar?.navigationIcon?.setTint(toolbarContentColor)
        toolbar?.overflowIcon = toolbar?.overflowIcon?.apply { setTint(toolbarContentColor) }
        toolbarTitle?.setTextColor(toolbarContentColor)
        // The subtitle ("3 of 9 results") is deliberately dimmer than the title, so it follows the
        // same colour at reduced alpha rather than the theme's tertiary text, which is picked for the
        // window background and not for the toolbar.
        findViewById<TextView>(R.id.toolbarSubtitle)
                ?.setTextColor(ColorUtils.setAlphaComponent(toolbarContentColor, if (isGlass) 0xE6 else 0xB3))
    }

    private fun installEdgeToEdgeInsets() {
        val content = findViewById<View>(android.R.id.content) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            content.foreground = systemBarsBackground
            // The content frame lays its foreground out by its gravity, and one without a height of
            // its own came out at -1 tall: the nav bar strip was drawn above the screen
            content.foregroundGravity = Gravity.FILL
            content.viewTreeObserver.addOnGlobalLayoutListener {
                // A glass header stands clear of the sides, with no colour to carry on to them
                systemBarsBackground.toolbarBottom = toolbar?.takeIf { !isGlass && it.isShown }
                    ?.let { bar -> bar.bottomIn(content) } ?: 0
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(content) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val sides = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            sideInsetLeft = sides.left
            sideInsetRight = sides.right
            navigationBarOnRight = bars.right > 0
            // A screen painting its own bars out of edge-to-edge paints the bands on the sides too
            if (!drawsOwnSystemBars || isEdgeToEdge()) {
                systemBarsBackground.setSides(sides.left, bars.left > 0, sides.right, bars.right > 0)
            }
            systemBarsBackground.topHeight = if (isEdgeToEdge() || drawsOwnSystemBars) 0 else bars.top
            systemBarsBackground.bottomHeight = bars.bottom
            // max(nav, ime) keeps bottom content above the keyboard once the window stops auto-resizing.
            onApplyEdgeToEdgeInsets(bars.top, maxOf(bars.bottom, ime.bottom))
            insets // returned unconsumed so DrawerLayout etc. still receive them
        }
        // Request insets once attached: during onCreate the window has none yet, so an early pass
        // would apply top=0 and leave the toolbar under the status bar if it didn't re-fire.
        if (content.isAttachedToWindow) {
            ViewCompat.requestApplyInsets(content)
        } else {
            content.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    ViewCompat.requestApplyInsets(v)
                }

                override fun onViewDetachedFromWindow(v: View) = Unit
            })
        }
    }

    /** Where this view ends, from the top of [ancestor] */
    private fun View.bottomIn(ancestor: View): Int {
        val position = IntArray(2).also(::getLocationInWindow)
        val origin = IntArray(2).also(ancestor::getLocationInWindow)
        return position[1] + height - origin[1]
    }

    /**
     * Whether, in edge-to-edge, the screen runs on behind the navigation bar, see
     * [extendBehindNavigationBar]. A screen whose bottom holds something to type into, like a
     * conversation, keeps clear of it instead.
     */
    protected open val extendsBehindNavigationBar: Boolean get() = true

    /** The height of the navigation bar, or of the keyboard when it is taller, from the last insets */
    private var bottomInset = 0

    /**
     * The room the system takes on either side, a navigation bar on the right of a phone held
     * sideways or a camera cut-out. The screen's content keeps clear of it.
     */
    protected var sideInsetLeft = 0
        private set
    protected var sideInsetRight = 0
        private set

    /** Whether the navigation bar stands on the right, a phone held sideways one way */
    protected var navigationBarOnRight = false
        private set

    /**
     * Applies the system-bar insets. In edge-to-edge the default pushes the toolbar's themed
     * background behind the status bar and runs the screen on behind the nav bar, or lifts all of it
     * above the nav bar / keyboard where it doesn't; screens laid out in their own way (e.g. the main
     * conversation list) override this. In the original look the content keeps clear of both bars,
     * which are painted.
     */
    protected open fun onApplyEdgeToEdgeInsets(top: Int, bottom: Int) {
        val content = findViewById<View>(android.R.id.content) ?: return
        when {
            !isEdgeToEdge() -> content.applyInsetPadding(sideInsetLeft, top, sideInsetRight, bottom)
            extendsBehindNavigationBar -> {
                content.applyInsetPadding(left = sideInsetLeft, right = sideInsetRight)
                extendBehindStatusBar(top)
                bottomInset = bottom
                extendBehindNavigationBar(content)
            }
            else -> {
                extendBehindStatusBar(top)
                content.applyInsetPadding(sideInsetLeft, bottom = bottom, right = sideInsetRight)
            }
        }
    }

    private fun extendBehindStatusBar(top: Int) {
        val glass = glassScreen
        if (glass != null) glass.setTopInset(top) else toolbar?.applyInsetTop(top)
    }

    /**
     * Leaves room at the top of what scrolls in [view] for the glass header it runs on behind, if
     * there is one. For views that come after the header, like a controller's.
     */
    fun extendBehindHeader(view: View) {
        glassScreen?.let { glass -> extendBehindHeader(view, glass.headerHeight) }
    }

    private fun extendBehindHeader(view: View, headerHeight: Int) {
        when {
            view is RecyclerView || view is ScrollView || view is NestedScrollView ->
                view.applyHeaderInset(headerHeight)
            // Only the first of a column is at the top
            view is LinearLayout && view.orientation == LinearLayout.VERTICAL ->
                view.children.firstOrNull()?.let { child -> extendBehindHeader(child, headerHeight) }
            view is ViewGroup -> view.children.forEach { child -> extendBehindHeader(child, headerHeight) }
        }
    }

    /** Told the room a glass header takes at the top of the screen, for what has to keep clear of it */
    protected open fun onHeaderHeight(height: Int) {
        findViewById<View>(android.R.id.content)?.let { content -> extendBehindHeader(content, height) }
    }

    /**
     * Lays this screen's [content] out for glass, giving the view to show in its place: its header
     * floats over it. The screens with a layout of their own do it their own way.
     */
    @RequiresApi(Build.VERSION_CODES.S)
    protected open fun layOutGlass(content: ViewGroup): View {
        val toolbar = content.findViewById<Toolbar>(R.id.toolbar) ?: return content
        return GlassScreen(content, toolbar, glassTint, ::onHeaderHeight).also { glassScreen = it }
    }

    /**
     * In edge-to-edge, lets what [view] holds at the bottom of the screen run on behind the
     * navigation bar and stay usable: a list scrolls behind it with room left past its last item, a
     * bar reaches down behind it with its content above, and a view on its own, like a button, is
     * lifted above it. For views that come after the insets, like a controller's.
     */
    fun extendBehindNavigationBar(view: View) {
        if (!isEdgeToEdge() || !extendsBehindNavigationBar) return
        val content = findViewById<View>(android.R.id.content) ?: return
        view.doOnLayout { extendBehindNavigationBar(it, content.height) }
    }

    private fun extendBehindNavigationBar(view: View, screenBottom: Int) {
        if (view.visibility == View.GONE) return
        val handled = view.getTag(R.id.navigationBarInset) != null
        val position = IntArray(2).also(view::getLocationInWindow)
        // A view kept off the bottom by its margin, like a floating button, sits at the bottom too
        if (!handled && position[1] + view.height + view.marginBottom < screenBottom) return

        when {
            view is RecyclerView || view is ScrollView || view is NestedScrollView || view is AbsListView -> {
                view.clipToPadding = false
                view.applyInsetPadding(bottom = bottomInset)
            }
            // A container filling the screen: what reaches the bottom is inside it
            view is ViewGroup && view.height >= screenBottom / 2 -> {
                view.children.forEach { child -> extendBehindNavigationBar(child, screenBottom) }
                return
            }
            view is ViewGroup -> view.applyInsetPadding(bottom = bottomInset)
            else -> view.applyInsetBottomMargin(bottomInset)
        }
        view.setTag(R.id.navigationBarInset, true)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun setContentView(layoutResID: Int) {
        super.setContentView(layoutResID)
        onContentSet()
    }

    override fun setContentView(view: View?) {
        super.setContentView(when {
            isGlass && view is ViewGroup -> GlassSource(layOutGlass(view)).also { glassSource = it }
            else -> view
        })
        glassScreen?.setTopInset(0)
        onContentSet()
    }

    private fun onContentSet() {
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(false)
        supportActionBar?.setHomeAsUpIndicator(R.drawable.ic_chevron_back_24dp)
        title = title // The title may have been set before layout inflation
        toolbar?.let { bar -> bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> openOverflowAsCard(bar) } }
        if (drawsBehindSystemBars()) installEdgeToEdgeInsets()
        // The bars were first painted before the screen had anything to paint their bands on
        if (drawsOwnSystemBars) paintOwnSystemBars(systemBarColor)
    }

    override fun setTitle(titleId: Int) {
        title = getString(titleId)
    }

    override fun setTitle(title: CharSequence?) {
        super.setTitle(title)
        toolbarTitle?.text = title
    }

    override fun onPrepareOptionsMenu(menu: Menu?): Boolean {
        if (BuildConfig.DEBUG) menu?.let(::noteMenuPicks)
        return super.onPrepareOptionsMenu(menu)
    }

    /** The icons of the menus' cards: the screen's colour, as it reads on them */
    protected var menuAccent = 0

    /** Has the ⋮ of [bar], which comes and goes with its entries, open the app's card rather than Android's menu */
    private fun openOverflowAsCard(bar: Toolbar) {
        val shown = bar.children.firstNotNullOfOrNull { it as? ActionMenuView } ?: return
        val more = shown.children
            .find { button -> (button.layoutParams as? ActionMenuView.LayoutParams)?.isOverflowButton == true } ?: return
        // A click taken here never gets to Android's own, nor does a drag from the button
        more.setOnTouchListener(null)
        more.setOnClickListener {
            val entries = bar.menu.iterator().asSequence()
                .filter { entry -> entry.isVisible && shown.findViewById<View>(entry.itemId) == null }
            MenuCard.of(this, entries, menuAccent) { entry -> bar.menu.performIdentifierAction(entry.itemId, 0) }
                .showFrom(more)
        }
    }

    /** Hiding is left out, it would tell which conversations are hidden */
    fun noteMenuPick(itemId: Int) {
        val name = if (itemId == Menu.NONE) null else resources.getResourceEntryName(itemId)
        if (name != null && !tellsHiding(name)) note { "menu entry $name picked" }
    }

    /** Has the entry picked in a toolbar menu noted, before the screen acts on it */
    private fun noteMenuPicks(menu: Menu) {
        menu.iterator().forEach { item ->
            item.setOnMenuItemClickListener { picked ->
                noteMenuPick(picked.itemId)
                false
            }
            item.subMenu?.let(::noteMenuPicks)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        val result = super.onCreateOptionsMenu(menu)
        if (menu != null) {
            this.menu.onNext(menu)
        }
        return result
    }

    protected open fun showBackButton(show: Boolean) {
        supportActionBar?.setDisplayHomeAsUpEnabled(show)
        tintNavigationIcon()
    }

    /** The toolbar's back chevron in the colour that reads on the toolbar */
    fun tintNavigationIcon() {
        toolbar?.navigationIcon?.setTint(toolbarContentColor)
    }

    /**
     * Keeps a screen of the hidden conversations out of the picture of the app in the recent ones,
     * along with screenshots before Android 13, and any screen out of both when the setting says so
     */
    private fun protectContent() {
        val recentsAlone = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (recentsAlone) setRecentsScreenshotEnabled(!showsHidden)
        val secure = prefs.disableScreenshots.get() || (showsHidden && !recentsAlone)
        window.setFlags(if (secure) WindowManager.LayoutParams.FLAG_SECURE else 0, WindowManager.LayoutParams.FLAG_SECURE)
    }

}

/**
 * A colour over the top [topHeight] and the bottom [bottomHeight] pixels of what it is drawn on
 */
private class SystemBarsDrawable : Drawable() {

    private val topPaint = Paint()
    private val bottomPaint = Paint()
    private val sidePaint = Paint()

    /** The status bar's band, the bar colour, which a sheet painting the bottom one leaves alone */
    var topColor: Int
        get() = topPaint.color
        set(value) {
            topPaint.color = value
            invalidateSelf()
        }

    var bottomColor: Int
        get() = bottomPaint.color
        set(value) {
            bottomPaint.color = value
            invalidateSelf()
        }

    var topHeight: Int = 0
        set(value) {
            field = value
            invalidateSelf()
        }

    var bottomHeight: Int = 0
        set(value) {
            field = value
            invalidateSelf()
        }

    /** The navigation bar's band when it stands on one side, a phone held sideways */
    var sideNavigationColor: Int
        get() = sidePaint.color
        set(value) {
            sidePaint.color = value
            invalidateSelf()
        }

    /** Where the toolbar ends, which the bands on either side carry on to the edge of the screen */
    var toolbarBottom: Int = 0
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }

    private var leftWidth = 0
    private var leftNavigation = false
    private var rightWidth = 0
    private var rightNavigation = false

    /**
     * The bands the system takes on either side, and whether each is the navigation bar rather
     * than a camera cut-out, which only shows the toolbar running on and the screen below it
     */
    fun setSides(leftWidth: Int, leftNavigation: Boolean, rightWidth: Int, rightNavigation: Boolean) {
        this.leftWidth = leftWidth
        this.leftNavigation = leftNavigation
        this.rightWidth = rightWidth
        this.rightNavigation = rightNavigation
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        canvas.drawRect(bounds.left.toFloat(), bounds.top.toFloat(),
                bounds.right.toFloat(), (bounds.top + topHeight).toFloat(), topPaint)
        canvas.drawRect(bounds.left.toFloat(), (bounds.bottom - bottomHeight).toFloat(),
                bounds.right.toFloat(), bounds.bottom.toFloat(), bottomPaint)
        drawSide(canvas, bounds.left, bounds.left + leftWidth, leftNavigation)
        drawSide(canvas, bounds.right - rightWidth, bounds.right, rightNavigation)
    }

    private fun drawSide(canvas: Canvas, left: Int, right: Int, navigation: Boolean) {
        if (right <= left) return
        val barBottom = bounds.top + maxOf(topHeight, toolbarBottom)
        canvas.drawRect(left.toFloat(), bounds.top.toFloat(), right.toFloat(), barBottom.toFloat(), topPaint)
        if (navigation) {
            canvas.drawRect(left.toFloat(), barBottom.toFloat(), right.toFloat(),
                    (bounds.bottom - bottomHeight).toFloat(), sidePaint)
        }
    }

    override fun setAlpha(alpha: Int) {
        topPaint.alpha = alpha
        bottomPaint.alpha = alpha
        sidePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        topPaint.colorFilter = colorFilter
        bottomPaint.colorFilter = colorFilter
        sidePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

}
