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

import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import io.openmessages.common.base.BaseActivity
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.resolveThemeColor

/**
 * The background of a dialog or a menu as glass over the screen it opens on, named by the styles of
 * the glass theme overlay: it finds the screen by itself, from the window it is shown in.
 */
@Keep
@RequiresApi(Build.VERSION_CODES.S)
class GlassWindowDrawable : Drawable() {

    private var glass: GlassDrawable? = null

    override fun draw(canvas: Canvas) {
        val glass = glass ?: createGlass()?.also { glass = it } ?: return
        glass.bounds = bounds
        glass.draw(canvas)
    }

    private fun createGlass(): GlassDrawable? {
        // The view it is the background of, past the drawables it may be wrapped in
        val host = generateSequence(callback) { callback -> (callback as? Drawable)?.callback }
            .filterIsInstance<View>().firstOrNull() ?: return null
        // A window's own frame doesn't know the screen it belongs to, its content does
        val screen = sequenceOf(host, (host as? ViewGroup)?.getChildAt(0)).filterNotNull()
            .firstNotNullOfOrNull { view ->
                generateSequence(view.context) { context -> (context as? ContextWrapper)?.baseContext }
                    .filterIsInstance<BaseActivity>().firstOrNull()
            } ?: return null
        val source = screen.glassSource ?: return null
        return GlassDrawable(host, source, GlassLook.text(RADIUS_DP.dpToPx(screen).toFloat()),
            screen.resolveThemeColor(android.R.attr.windowBackground))
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val RADIUS_DP = 24
    }

}
