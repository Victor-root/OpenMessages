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
package io.openmessages.common.widget

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.content.res.ColorStateList
import android.os.SystemClock
import android.transition.TransitionValues
import android.transition.Visibility
import android.view.Gravity
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.PopupWindow
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.TextViewCompat
import io.openmessages.R
import io.openmessages.common.base.BaseActivity
import io.openmessages.common.glass.GlassLook
import io.openmessages.common.glass.setGlassBackground
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.getColorCompat
import io.openmessages.databinding.MenuCardBinding
import io.openmessages.databinding.MenuCardItemBinding

/**
 * The floating card of a menu, holding [content]: it grows out of what it opens from, goes back to it
 * once closed, and is glass on a glass screen
 */
class MenuCard(private val activity: BaseActivity, private val content: View) {

    /** Where the card can be, all of it, so that it can start from anywhere on the screen */
    private val frame: View = object : FrameLayout(activity) {
        // A second tap on what it opens from must not reach the entry that has come under the finger
        override fun dispatchTouchEvent(event: MotionEvent) =
            SystemClock.uptimeMillis() - shownAt < SETTLE_MS || super.dispatchTouchEvent(event)
    }.apply {
        addView(content)
        setOnClickListener { dismiss() }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val popup = PopupWindow(frame, 0, 0, true)
    private var shownAt = 0L

    init {
        content.elevation = 12.dpToPx(activity).toFloat()
        popup.animationStyle = 0
        popup.enterTransition = Growth()
        popup.exitTransition = Growth()
        activity.glassSource?.takeIf { activity.isGlass }?.let { screen ->
            content.setGlassBackground(screen, GlassLook.text(24.dpToPx(activity).toFloat()))
        }
    }

    /**
     * Opens the card over the top end corner of [anchor], moved up where it would otherwise not fit
     * on the screen, or [centered] between the header and the bottom of the screen, for something at
     * the start of a row. One too tall for that room covers as little of the header as it can.
     */
    fun showFrom(anchor: View, centered: Boolean = false) {
        val inset = INSET_DP.dpToPx(activity)
        val window = anchor.rootView
        val taken = ViewCompat.getRootWindowInsets(anchor)
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            ?: Insets.NONE
        popup.width = window.width - taken.left - taken.right
        popup.height = (window.height - taken.top - taken.bottom).coerceAtLeast(2 * inset)

        // Until it is shown the card has no direction to place its icons by, which would leave them
        // out of its width
        content.layoutDirection = anchor.layoutDirection
        content.measure(
            MeasureSpec.makeMeasureSpec(popup.width - 2 * inset, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(popup.height - 2 * inset, MeasureSpec.AT_MOST))
        val width = content.measuredWidth
        val height = content.measuredHeight

        val corner = IntArray(2).also(anchor::getLocationInWindow)
        val left = corner[0] - taken.left
        val top = corner[1] - taken.top
        val onLeft = centered == (anchor.layoutDirection == View.LAYOUT_DIRECTION_LTR)
        val x = if (onLeft) left + inset else left + anchor.width - inset - width
        content.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT).apply {
            // On a wide screen the middle would be too far from the picture
            val narrow = popup.width < WIDE_DP.dpToPx(activity)
            leftMargin = (if (centered && narrow) (popup.width - width) / 2 else x).coerceIn(inset, popup.width - inset - width)
            topMargin = (if (centered) ((headerBottom() - taken.top).coerceAtLeast(0) + popup.height - height) / 2 else top + inset)
                .coerceIn(inset, popup.height - inset - height)

            // The middle of a button or a picture, the corner of something larger
            val reach = minOf(anchor.width, anchor.height, ORIGIN_DP.dpToPx(activity)) / 2
            content.pivotX = ((if (onLeft) left + reach else left + anchor.width - reach) - leftMargin).toFloat()
            content.pivotY = (top + reach - topMargin).toFloat()
        }
        shownAt = SystemClock.uptimeMillis()
        popup.showAtLocation(anchor, Gravity.TOP or Gravity.LEFT, taken.left, taken.top)
    }

    /** Where the header ends in the window, which a scroll can have taken off the screen */
    private fun headerBottom(): Int {
        val header = activity.findViewById<View>(R.id.toolbar) ?: return 0
        return IntArray(2).also(header::getLocationInWindow)[1] + header.height
    }

    /** Grows the card out of its pivot, and back into it */
    private inner class Growth : Visibility() {
        override fun onAppear(root: ViewGroup, view: View, start: TransitionValues?, end: TransitionValues?): Animator =
            animate(SMALL, 1f, 0f, 1f, GROW_MS, DecelerateInterpolator(2f), fadeMs = GROW_MS / 2)

        override fun onDisappear(root: ViewGroup, view: View, start: TransitionValues?, end: TransitionValues?): Animator =
            animate(1f, SMALL, 1f, 0f, SHRINK_MS, AccelerateInterpolator(), fadeMs = SHRINK_MS)

        private fun animate(
            fromScale: Float, toScale: Float, fromAlpha: Float, toAlpha: Float,
            durationMs: Long, pace: TimeInterpolator, fadeMs: Long
        ) = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(content, View.SCALE_X, fromScale, toScale).setDuration(durationMs),
                ObjectAnimator.ofFloat(content, View.SCALE_Y, fromScale, toScale).setDuration(durationMs),
                ObjectAnimator.ofFloat(content, View.ALPHA, fromAlpha, toAlpha).setDuration(fadeMs)
            )
            interpolator = pace
        }
    }

    fun dismiss() = popup.dismiss()

    companion object {
        /** How far the card sits in from the corner of what it opens from, and from the edges */
        private const val INSET_DP = 8
        private const val ORIGIN_DP = 56
        private const val WIDE_DP = 600
        private const val SMALL = 0.15f
        private const val GROW_MS = 260L
        private const val SHRINK_MS = 170L
        private const val SETTLE_MS = 400L

        /** The card listing [entries] under [header], their icons in [accent], which gives [onPick] the one picked */
        fun of(
            activity: BaseActivity, entries: Sequence<MenuItem>, accent: Int, header: View? = null, onPick: (MenuItem) -> Unit
        ): MenuCard {
            val menu = MenuCardBinding.inflate(activity.layoutInflater)
            header?.let(menu.entries::addView)
            val card = MenuCard(activity, menu.root)
            entries.forEach { entry ->
                val row = MenuCardItemBinding.inflate(activity.layoutInflater, menu.entries, true).root
                val destructive = activity.getColorCompat(R.color.destructive).takeIf { entry.itemId == R.id.delete }
                destructive?.let(row::setTextColor)
                row.id = entry.itemId
                row.text = entry.title
                // A copy, as the entry's own icon is in the toolbar's colour
                val icon = entry.icon?.constantState?.newDrawable(activity.resources)
                row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
                TextViewCompat.setCompoundDrawableTintList(row, ColorStateList.valueOf(destructive ?: accent))
                row.setOnClickListener {
                    card.dismiss()
                    onPick(entry)
                }
            }
            return card
        }
    }

}
