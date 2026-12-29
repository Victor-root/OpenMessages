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
package io.openmessages.common.glass

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.appcompat.widget.Toolbar
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import io.openmessages.R
import io.openmessages.common.util.extensions.applyInsetMargins
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.resolveThemeColor

/**
 * A screen laid out for glass: [toolbar], taken out of [content], floats over it as a glass bar, and
 * the content runs on behind it. [onHeaderHeight] is told the room to leave at the top of what
 * scrolls, whenever it changes.
 */
@SuppressLint("ViewConstructor")
@RequiresApi(Build.VERSION_CODES.S)
class GlassScreen(
    content: ViewGroup,
    private val toolbar: Toolbar,
    tint: Int,
    private val onHeaderHeight: (Int) -> Unit
) : FrameLayout(content.context) {

    private val scrim = StatusBarScrim(context)
    private var topInset = 0

    /** The room the header takes at the top of the screen, the gap under it included */
    var headerHeight = 0
        private set

    init {
        (toolbar.parent as ViewGroup).removeView(toolbar)
        // What hung from the toolbar starts at the top of the screen instead
        content.children.forEach { child ->
            val params = child.layoutParams as? ConstraintLayout.LayoutParams ?: return@forEach
            if (params.topToBottom == R.id.toolbar) {
                params.topToBottom = ConstraintLayout.LayoutParams.UNSET
                params.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            }
        }
        val source = GlassSource(content)
        addView(source, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, toolbar.layoutParams.height))
        toolbar.floatAsGlassBar(source, tint)
        toolbar.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) post(::updateHeaderHeight)
        }
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, 0, Gravity.TOP))
    }

    /** Lays the screen out behind a status bar [inset] tall, or under it with none */
    fun setTopInset(inset: Int) {
        topInset = inset
        toolbar.applyInsetMargins(top = inset)
        scrim.setBarHeight(inset)
        updateHeaderHeight()
    }

    private fun updateHeaderHeight() {
        // Known ahead of the first layout, for the content to be laid out in its place from the start
        val bar = if (toolbar.isLaidOut) toolbar.height else toolbar.minimumHeight
        val height = topInset + bar + 2 * GLASS_BAR_GAP_DP.dpToPx(context)
        if (height == headerHeight) return
        headerHeight = height
        onHeaderHeight(height)
    }

}

/** Turns a toolbar into a glass bar over [source], held off the sides of the screen as its blocks are */
@RequiresApi(Build.VERSION_CODES.S)
fun Toolbar.floatAsGlassBar(source: GlassSource, tint: Int) {
    updateLayoutParams<ViewGroup.MarginLayoutParams> { setGlassBarMargins(context) }
    // A touch on the bar itself is not one on the list under it
    isClickable = true
    setGlassBackground(source, GlassLook(GLASS_BAR_RADIUS_DP.dpToPx(context).toFloat()), tint)
}

fun ViewGroup.MarginLayoutParams.setGlassBarMargins(context: Context) {
    val side = GLASS_BAR_SIDE_DP.dpToPx(context)
    val gap = GLASS_BAR_GAP_DP.dpToPx(context)
    setMargins(side, gap, side, gap)
}

/** The screen's background fading out under the status bar, whose icons stay readable over what scrolls by */
class StatusBarScrim(context: Context) : View(context) {
    init {
        val color = context.resolveThemeColor(android.R.attr.windowBackground)
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(ColorUtils.setAlphaComponent(color, 0xE6), ColorUtils.setAlphaComponent(color, 0)))
        isVisible = false
    }

    /** As tall as the status bar the screen runs on behind, or not there with none */
    fun setBarHeight(barHeight: Int) {
        isVisible = barHeight > 0
        updateLayoutParams { height = barHeight }
    }
}
