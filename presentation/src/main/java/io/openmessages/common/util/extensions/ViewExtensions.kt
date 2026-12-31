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
package io.openmessages.common.util.extensions

import android.animation.LayoutTransition
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Rect
import android.os.Build
import android.view.GestureDetector
import android.view.GestureDetector.SimpleOnGestureListener
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import io.openmessages.R
import io.openmessages.common.base.ThemedActivity
import io.openmessages.common.util.Colors
import io.reactivex.rxjava3.core.Observable

var ViewGroup.animateLayoutChanges: Boolean
    get() = layoutTransition != null
    set(value) {
        layoutTransition = if (value) LayoutTransition() else null
    }

fun EditText.showKeyboard() {
    requestFocus()
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    imm.showSoftInput(this, 0)
}

fun EditText.hideKeyboard() {
    requestFocus()
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    imm.hideSoftInputFromWindow(windowToken, 0)
}

fun ImageView.setTint(color: Int?) {
    imageTintList =
        if (color == null) null
        else ColorStateList.valueOf(color)
}

fun TextView.setTint(color: Int?) {
    foregroundTintList =
        if (color == null) null
        else ColorStateList.valueOf(color)
}

fun ProgressBar.setTint(color: Int?) {
    indeterminateTintList =
        if (color == null) null
        else ColorStateList.valueOf(color)
    progressTintList =
        if (color == null) null
        else ColorStateList.valueOf(color)
}

fun View.setBackgroundTint(color: Int?) {

    // API 21 doesn't support this

    backgroundTintList =
        if (color == null) null
        else ColorStateList.valueOf(color)
}

fun View.setPadding(left: Int? = null, top: Int? = null, right: Int? = null, bottom: Int? = null) {
    // The sides left alone stay a start and an end: which is which may not be known yet
    if (left == null && right == null) setPaddingRelative(paddingStart, top ?: paddingTop, paddingEnd, bottom ?: paddingBottom)
    else setPadding(left ?: paddingLeft, top ?: paddingTop, right ?: paddingRight, bottom ?: paddingBottom)
}

/**
 * Adds window-inset padding on top of the view's *original* padding. The original padding is captured
 * once in a tag, so repeated inset passes (rotation, IME show/hide) never accumulate.
 */
fun View.applyInsetPadding(left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0) {
    // Kept as a start and an end, in the left and right of the rectangle
    val base = getTag(R.id.insetBasePadding) as? Rect
            ?: Rect(paddingStart, paddingTop, paddingEnd, paddingBottom).also { setTag(R.id.insetBasePadding, it) }
    val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
    setPaddingRelative(
        base.left + if (rtl) right else left, base.top + top, base.right + if (rtl) left else right, base.bottom + bottom)
}

/** Pads the view's sides by [side], as its original padding from then on: a later inset pass keeps it */
fun View.setSidePadding(side: Int) {
    (getTag(R.id.insetBasePadding) as? Rect)?.let { base -> base.left = side; base.right = side }
    setPadding(left = side, right = side)
}

/**
 * Extends a fixed-height bar (e.g. a Toolbar) upward behind the status bar: grows its height by [top]
 * and pads the top by [top], so its background fills the status-bar area while its content stays in
 * the original area. For non-fixed heights (wrap_content/match_parent) it only pads. Idempotent
 * across inset passes via captured base values.
 */
fun View.applyInsetTop(top: Int) {
    val basePad = getTag(R.id.insetBasePadding) as? Rect
            ?: Rect(paddingStart, paddingTop, paddingEnd, paddingBottom).also { setTag(R.id.insetBasePadding, it) }
    setPaddingRelative(basePad.left, basePad.top + top, basePad.right, basePad.bottom)
    val params = layoutParams ?: return
    if (params.height >= 0) {
        val baseHeight = getTag(R.id.insetBaseHeight) as? Int ?: params.height.also { setTag(R.id.insetBaseHeight, it) }
        params.height = baseHeight + top
        layoutParams = params
    }
}

/**
 * Leaves [inset] more at the top of a scrolling view for a header its content runs on behind, on top
 * of its own padding and of what [applyInsetPadding] adds.
 */
fun ViewGroup.applyHeaderInset(inset: Int) {
    val added = inset - (getTag(R.id.headerInset) as? Int ?: 0)
    if (added == 0) return
    setTag(R.id.headerInset, inset)
    (getTag(R.id.insetBasePadding) as? Rect)?.let { base -> base.top += added }
    // A list keeps its first row where it was as its padding changes, under the header that grew
    if (this is RecyclerView && isLaidOut && !canScrollVertically(-1)) doOnNextLayout { post { scrollBy(0, -added) } }
    clipToPadding = false
    setPadding(top = paddingTop + added)
}

/** Adds [extra] to the view's *original* bottom margin (captured once) for window-inset handling. */
fun View.applyInsetBottomMargin(extra: Int) = applyInsetMargins(bottom = extra)

/** Adds each side to the view's *original* margins (captured once) for window-inset handling. */
fun View.applyInsetMargins(left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0) {
    val params = layoutParams as? ViewGroup.MarginLayoutParams ?: return
    val base = getTag(R.id.insetBaseMargin) as? Rect
            ?: Rect(params.leftMargin, params.topMargin, params.rightMargin, params.bottomMargin)
                .also { setTag(R.id.insetBaseMargin, it) }
    params.leftMargin = base.left + left
    params.topMargin = base.top + top
    params.rightMargin = base.right + right
    params.bottomMargin = base.bottom + bottom
    layoutParams = params
}

fun View.setVisible(visible: Boolean, invisible: Int = View.GONE) {
    visibility = if (visible) View.VISIBLE else invisible
}

/**
 * If a view captures clicks at all, then the parent won't ever receive touch events. This is a
 * problem when we're trying to capture link clicks, but tapping or long pressing other areas of
 * the view no longer work. Also problematic when we try to long press on an image in the message
 * view
 */

class CancelableSimpleOnGestureListener(view: View, parentView: View) : SimpleOnGestureListener() {
    private var lastUpEvent: MotionEvent? = null
    private val parent = parentView
    private val thisView = view
    private var textInitiallySelectable = false

    init {
        if (thisView is TextView)
            textInitiallySelectable = thisView.isTextSelectable
    }

    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
        if (lastUpEvent !== null) {
            parent.onTouchEvent(e)
            parent.onTouchEvent(lastUpEvent)
            lastUpEvent?.recycle()
            lastUpEvent = null
        }
        return true
    }

    override fun onSingleTapUp(e: MotionEvent): Boolean {
        lastUpEvent = MotionEvent.obtain(e)
        thisView.onTouchEvent(e)
        return true
    }

    override fun onDown(e: MotionEvent): Boolean {
        thisView.onTouchEvent(e)
        return true
    }

    override fun onLongPress(e: MotionEvent) {
        parent.onTouchEvent(e)
        // this is kinda odd but we have to 'bounce' the text selectable value so it doesn't
        // start selecting text on a long press, but will start selecting it on the next double-tap
        if (thisView is TextView) {
            thisView.setTextIsSelectable(false)
            thisView.setTextIsSelectable(textInitiallySelectable)
        }
    }
}

fun View.forwardTouches(parent: View): CancelableSimpleOnGestureListener {
    val gestureListener = CancelableSimpleOnGestureListener(this, parent)

    setOnTouchListener(object : OnTouchListener {
        val gestureDetector = GestureDetector(parent.context, gestureListener)

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            return gestureDetector.onTouchEvent(e)
        }
    })

    return gestureListener
}

fun ViewPager.addOnPageChangeListener(listener: (Int) -> Unit) {
    addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
        override fun onPageSelected(position: Int) {
            listener(position)
        }
    })
}

/**
 * Keeps up to a screenful of rows of each of the list's first [kinds] of rows for reuse, instead of
 * five: where one kind follows a run of the other, rows were built anew in the middle of a scroll
 */
fun RecyclerView.keepRowsForReuse(kinds: Int) =
    repeat(kinds) { kind -> recycledViewPool.setMaxRecycledViews(kind, 15) }

fun RecyclerView.scrapViews() {
    recycledViewPool.clear()
    adapter?.notifyDataSetChanged()
}

/**
 * The theme of the screen this view is on, following it as it changes: a conversation's colour on
 * that conversation's own screens, the app's everywhere else
 */
fun View.screenTheme(colors: Colors): Observable<Colors.Theme> =
    generateSequence(context) { context -> (context as? ContextWrapper)?.baseContext }
        .filterIsInstance<ThemedActivity>()
        .firstOrNull()
        ?.theme
        ?: colors.themeObservable()

/**
 * Gives [color] to the text cursor and to the drops that move it or hold the ends of a selection,
 * from Android 10. Every field shares these drawables until they are mutated.
 */
fun TextView.tintTextHandles(color: Int) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
    listOfNotNull(textCursorDrawable, textSelectHandle, textSelectHandleLeft, textSelectHandleRight)
        .forEach { drawable -> drawable.mutate().setTint(color) }
}
