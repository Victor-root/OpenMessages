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

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.resolveThemeColor

/** Whether this phone can draw glass: blurring what a view lies on came with Android 12 */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
val isGlassPossible: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** How round the floating bars are, and how far they stay from the screen's sides and from each other */
const val GLASS_BAR_RADIUS_DP = 32
const val GLASS_BAR_SIDE_DP = 12
const val GLASS_BAR_GAP_DP = 8

/** How glass keeping [alpha] of its [tint] looks over [behind], the screen's bare background unless told */
fun Context.glassLook(tint: Int, alpha: Float, behind: Int = resolveThemeColor(android.R.attr.windowBackground)): Int =
    ColorUtils.compositeColors(ColorUtils.setAlphaComponent(tint, (alpha * 255).toInt()), behind)

/** Gives this view's glass another [tint], and [alpha] of it to keep */
fun View.tintGlass(tint: Int, alpha: Float) {
    if (isGlassPossible) (background as? GlassDrawable)?.setTint(tint, alpha)
}

/** Puts this view inside a [GlassSource] of its own, in the place it had, for glass to lie over it */
@RequiresApi(Build.VERSION_CODES.S)
fun View.wrapInGlassSource(): GlassSource {
    val parent = parent as ViewGroup
    val index = parent.indexOfChild(this)
    val params = layoutParams
    parent.removeViewAt(index)
    val source = GlassSource(this)
    source.id = View.generateViewId()
    parent.addView(source, index, params)
    // What was laid out against this view now goes by the source around it
    parent.children.forEach { sibling ->
        val constraints = sibling.layoutParams as? ConstraintLayout.LayoutParams ?: return@forEach
        if (constraints.topToTop == id) constraints.topToTop = source.id
        if (constraints.bottomToBottom == id) constraints.bottomToBottom = source.id
    }
    return source
}

/** Makes this view's background glass over [source], in the colour of its background tint or [tint] */
@RequiresApi(Build.VERSION_CODES.S)
fun View.setGlassBackground(source: GlassSource, look: GlassLook, tint: Int = Color.TRANSPARENT) {
    background = GlassDrawable(this, source, look, tint)
}

/** Makes this floating button glass over [source], [radiusDp] round, in the colour of its background tint */
@RequiresApi(Build.VERSION_CODES.S)
fun View.asGlassButton(source: GlassSource, radiusDp: Int) {
    val look = GlassLook(radius = radiusDp.dpToPx(context).toFloat(), tintAlpha = GlassLook.COLOURED_ALPHA)
    setGlassBackground(source, look)
    // Over the glass rather than around it: a ripple cuts what it holds, the shadow included, to a square
    val mask = GradientDrawable().apply { cornerRadius = look.radius; setColor(Color.WHITE) }
    foreground = RippleDrawable(ColorStateList.valueOf(BUTTON_RIPPLE), null, mask)
}

private const val BUTTON_RIPPLE = 0x40FFFFFF
