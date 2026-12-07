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

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatSeekBar

/**
 * The seek bar of a sound, drawn as the expressive slider of Material 3: a thick rounded track
 * in two parts, played and still to play, with a gap around a thin vertical bar for its thumb and a
 * dot at the end of the track. The touch handling is the seek bar's own.
 */
class PlayerSeekBar @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = androidx.appcompat.R.attr.seekBarStyle
) : AppCompatSeekBar(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val trackHeight = 12 * density
    private val thumbWidth = 4 * density
    private val thumbHeight = 28 * density
    private val thumbGap = 4 * density
    private val innerRadius = 2 * density
    private val dotRadius = 2 * density

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    private var activeColor = 0xFFFFFFFF.toInt()
    private var inactiveColor = 0x55FFFFFF

    init {
        thumb = null
        splitTrack = false
    }

    /** The colour of the played part and the thumb; what is still to play is the same, faded */
    fun setColors(color: Int) {
        activeColor = color
        inactiveColor = (color and 0x00FFFFFF) or (0x55 shl 24)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val left = paddingLeft.toFloat()
        val right = (width - paddingRight).toFloat()
        val centerY = height / 2f
        val fraction = if (max > 0) progress.toFloat() / max else 0f
        val thumbX = left + (right - left) * fraction
        val half = trackHeight / 2f

        val playedEnd = thumbX - thumbWidth / 2 - thumbGap
        if (playedEnd > left) {
            paint.color = activeColor
            segment(canvas, left, playedEnd, centerY, half, outerLeft = half, outerRight = innerRadius)
        }

        val toPlayStart = thumbX + thumbWidth / 2 + thumbGap
        if (toPlayStart < right) {
            paint.color = inactiveColor
            segment(canvas, toPlayStart, right, centerY, half, outerLeft = innerRadius, outerRight = half)
            if (right - toPlayStart > trackHeight * 2) {
                paint.color = activeColor
                canvas.drawCircle(right - half, centerY, dotRadius, paint)
            }
        }

        paint.color = activeColor
        rect.set(thumbX - thumbWidth / 2, centerY - thumbHeight / 2, thumbX + thumbWidth / 2, centerY + thumbHeight / 2)
        canvas.drawRoundRect(rect, thumbWidth / 2, thumbWidth / 2, paint)
    }

    /** A piece of the track, rounded fully on its outer ends and slightly where it meets the thumb */
    private fun segment(
        canvas: Canvas, start: Float, end: Float, centerY: Float, half: Float, outerLeft: Float, outerRight: Float
    ) {
        rect.set(start, centerY - half, end, centerY + half)
        path.reset()
        path.addRoundRect(
            rect, floatArrayOf(outerLeft, outerLeft, outerRight, outerRight, outerRight, outerRight, outerLeft, outerLeft),
            Path.Direction.CW
        )
        canvas.drawPath(path, paint)
    }
}
