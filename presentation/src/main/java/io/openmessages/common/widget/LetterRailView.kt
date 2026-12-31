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

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.ColorUtils
import io.openmessages.common.util.extensions.resolveThemeColor

/**
 * The initials of a list down its side, as in Melyxar's music: bare letters, the one in view on a
 * pill of [accent]. A finger held on it reports the initial it is on, wherever it then goes.
 */
class LetterRailView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var letters: List<String> = emptyList()
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
            invalidate()
        }

    /** The initial of what is in view */
    var selected: String? = null
        set(value) {
            if (field == value) return
            left = field
            field = value
            change.start()
        }

    var accent: Int = Color.BLACK
        set(value) {
            field = value
            invalidate()
        }

    /** The colour of the selected initial, on [accent] */
    var onAccent: Int = Color.WHITE
        set(value) {
            field = value
            invalidate()
        }

    /** Told the place of the initial under the finger, and how far down this view the finger is */
    var onTouched: ((index: Int, y: Float) -> Unit)? = null

    /** Told once the finger has gone */
    var onReleased: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val pillWidth = 20 * density
    private val padding = 4 * density
    private val pillInset = 6 * density

    private val textColor = context.resolveThemeColor(android.R.attr.textColorSecondary)
    private val largestText = 12 * resources.displayMetrics.scaledDensity
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(AppCompatTextView(context).typeface, Typeface.BOLD)
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The initial the pill is leaving, and how much of the way it has gone to [selected] */
    private var left: String? = null
    private val change = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = CHANGE_MS
        addUpdateListener { invalidate() }
    }

    /** The height of an initial, an equal share of the room there is up to [MAX_CELL_DP] */
    private val cell: Float
        get() = if (letters.isEmpty()) 0f else minOf(MAX_CELL_DP * density, (height - 2 * padding) / letters.size)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = (pillWidth + 2 * pillInset).toInt()
        val height = (letters.size * MAX_CELL_DP * density + 2 * padding).toInt()
        setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolveSize(height, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val cell = cell
        val centreX = width / 2f
        val round = minOf(pillWidth, cell) / 2
        textPaint.textSize = minOf(largestText, cell * 0.6f)
        val baseline = -(textPaint.descent() + textPaint.ascent()) / 2
        letters.forEachIndexed { index, letter ->
            val top = padding + index * cell
            val share = when (letter) {
                selected -> change.animatedFraction
                left -> 1 - change.animatedFraction
                else -> 0f
            }
            if (share > 0) {
                pillPaint.color = accent
                pillPaint.alpha = (share * Color.alpha(accent)).toInt()
                canvas.drawRoundRect(centreX - pillWidth / 2, top, centreX + pillWidth / 2, top + cell, round, round, pillPaint)
            }
            textPaint.color = ColorUtils.blendARGB(textColor, onAccent, share)
            canvas.drawText(letter, centreX, top + cell / 2 + baseline, textPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (letters.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                onTouched?.invoke(((event.y - padding) / cell).toInt().coerceIn(0, letters.lastIndex), event.y)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onReleased?.invoke()
        }
        return true
    }

    private companion object {
        const val MAX_CELL_DP = 24
        const val CHANGE_MS = 120L
    }

}
