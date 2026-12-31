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
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.AnimationUtils
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.ColorUtils
import io.openmessages.R
import io.openmessages.common.util.extensions.resolveThemeColor
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * The drop that follows a finger along a [LetterRailView], as in Melyxar's music: it says which
 * initial the finger is on, large enough to be read past the thumb, and rolls from one to the next
 * like a counter. It points at the rail, on its end side.
 */
class LetterDropView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var letters: List<String> = emptyList()

    /** The colour it is tinted with, and casts */
    var accent: Int = Color.BLACK
        set(value) {
            field = value
            dropPaint.color = ColorUtils.blendARGB(context.resolveThemeColor(R.attr.cardColor), value, TINT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) outlineSpotShadowColor = value
            invalidate()
        }

    /** Whether a finger is on the rail */
    var isFollowing = false
        private set

    private val size = SIZE_DP * resources.displayMetrics.density
    private val drop = Path()
    private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = size * 0.6f
        color = context.resolveThemeColor(android.R.attr.textColorPrimary)
        typeface = Typeface.create(AppCompatTextView(context).typeface, Typeface.BOLD)
    }

    /** Fades out the initials rolling by above and below the one in the middle */
    private val fadePaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        shader = LinearGradient(
            0f, 0f, 0f, size, intArrayOf(Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT),
            floatArrayOf(0f, 0.24f, 0.76f, 1f), Shader.TileMode.CLAMP
        )
    }

    /** The place in [letters] shown, between two of them while it rolls */
    private var reel = 0f
    private var reelTarget = 0f
    private var topTarget = 0f

    private var lastStep = 0L
    private val step = Runnable(::moveOn)

    init {
        alpha = 0f
        scaleX = SMALL
        scaleY = SMALL
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) outline.setPath(drop)
                else @Suppress("DEPRECATION") outline.setConvexPath(drop)
            }
        }
    }

    /** The finger is on the initial at [index], [y] down the parent */
    fun follow(index: Int, y: Float) {
        reelTarget = index.toFloat()
        topTarget = y - size / 2
        if (!isFollowing) {
            isFollowing = true
            // It appears where the finger is, on its initial
            reel = reelTarget
            translationY = topTarget
        }
        start()
    }

    /** The finger has gone */
    fun release() {
        isFollowing = false
        start()
    }

    private fun start() {
        if (lastStep != 0L) return
        lastStep = AnimationUtils.currentAnimationTimeMillis()
        postOnAnimation(step)
    }

    /**
     * Brings it closer to where the finger has it, by as much as the time gone by since the last frame:
     * an animation started over at every movement never gets anywhere when frames are long
     */
    private fun moveOn() {
        val now = AnimationUtils.currentAnimationTimeMillis()
        val elapsed = (now - lastStep).toFloat()
        lastStep = now
        val still = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()

        fun closer(from: Float, to: Float, pace: Float, near: Float): Float {
            val next = from + (to - from) * (1 - exp(-elapsed / pace))
            return if (still || abs(to - next) < near) to else next
        }

        val shown = if (isFollowing) 1f else 0f
        alpha = closer(alpha, shown, SHOW_PACE, 0.01f)
        scaleX = SMALL + (1 - SMALL) * alpha
        scaleY = scaleX
        translationY = closer(translationY, topTarget, MOVE_PACE, 0.5f)
        reel = closer(reel, reelTarget, ROLL_PACE, 0.005f)
        invalidate()

        if (alpha == shown && translationY == topTarget && reel == reelTarget) lastStep = 0L else postOnAnimation(step)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(step)
        lastStep = 0L
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension((size / 2 * (1 + sqrt(2f))).toInt(), size.toInt())

    /** A square with three round corners and a point, turned to aim at the rail */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val point = size / 2 * (1 + sqrt(2f))
        drop.rewind()
        drop.arcTo(0f, 0f, size, size, 45f, 270f, true)
        drop.lineTo(point, size / 2)
        drop.close()
        if (layoutDirection == LAYOUT_DIRECTION_RTL) drop.transform(Matrix().apply { setScale(-1f, 1f, point / 2, 0f) })
        pivotX = middle
        invalidateOutline()
    }

    /** The middle of the round part, away from the point */
    private val middle get() = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - size / 2 else size / 2

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(drop, dropPaint)
        val left = middle - size / 2
        val layer = canvas.saveLayer(left, 0f, left + size, size, null)
        val baseline = size / 2 - (textPaint.descent() + textPaint.ascent()) / 2
        // The two initials the reel is between, all it can show at once
        for (place in reel.toInt()..reel.toInt() + 1) {
            val letter = letters.getOrNull(place) ?: continue
            canvas.drawText(letter, middle, baseline + (place - reel) * size, textPaint)
        }
        canvas.drawRect(left, 0f, left + size, size, fadePaint)
        canvas.restoreToCount(layer)
    }

    private companion object {
        const val SIZE_DP = 84
        const val TINT = 0.22f
        const val SMALL = 0.7f
        /** How long each takes to cover two thirds of the way left to it, in milliseconds */
        const val SHOW_PACE = 60f
        const val MOVE_PACE = 35f
        const val ROLL_PACE = 50f
    }

}
