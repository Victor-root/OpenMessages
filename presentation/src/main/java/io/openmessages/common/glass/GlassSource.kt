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
import android.graphics.Canvas
import android.graphics.RenderNode
import android.os.Build
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import io.openmessages.common.util.extensions.resolveThemeColor

/**
 * What glass is seen through to: holds [content], and records it as it draws it for every
 * [GlassDrawable] over it to draw again, blurred and bent. Nothing glass over this source may be
 * inside it, it would draw itself without end.
 */
@SuppressLint("ViewConstructor")
@RequiresApi(Build.VERSION_CODES.S)
class GlassSource(content: View) : FrameLayout(content.context) {

    val recording = RenderNode("GlassSource")

    /** What the content lies on, for the glass to draw behind it: here it is already there */
    val backgroundColor = context.resolveThemeColor(android.R.attr.windowBackground)
    private val watchers = mutableSetOf<GlassDrawable>()

    /**
     * Keeps the content as the picture it comes to rather than drawing all of it anew with every
     * frame, for as long as glass moves over it while it stands still
     */
    var isStill = false
        set(value) {
            if (field == value) return
            field = value
            recording.setUseCompositingLayer(value, null)
            invalidate()
        }

    init {
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun addWatcher(glass: GlassDrawable) {
        watchers += glass
    }

    fun removeWatcher(glass: GlassDrawable) {
        watchers -= glass
    }

    override fun dispatchDraw(canvas: Canvas) {
        // A bitmap has no use for a recording, which only the graphics card can draw
        if (!canvas.isHardwareAccelerated) {
            super.dispatchDraw(canvas)
            return
        }
        recording.setPosition(0, 0, width, height)
        val recorder = recording.beginRecording()
        super.dispatchDraw(recorder)
        recording.endRecording()
        canvas.drawRenderNode(recording)
    }

    /** The views inside redraw and move without this one being drawn again: the glass has to be told */
    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        watchers.forEach(GlassDrawable::redraw)
    }

}
