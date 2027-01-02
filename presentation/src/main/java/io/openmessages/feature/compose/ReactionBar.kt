/*
 * Copyright (C) 2026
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
package io.openmessages.feature.compose

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import io.openmessages.R
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.resolveThemeColor
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject

/** The emojis a message held can be reacted to with, floating by its bubble. */
class ReactionBar @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    /** The emojis tapped, each with the message it is for */
    val picks: Subject<Pair<Long, String>> = PublishSubject.create()

    /** The message the emojis are offered for, if any */
    var message: ReactableMessage? = null
        private set

    val card = ReactionRow(context) { emoji -> message?.let { picks.onNext(it.id to emoji) } }.apply {
        background = ContextCompat.getDrawable(context, R.drawable.rounded_rectangle_24dp)
        backgroundTintList = ColorStateList.valueOf(context.resolveThemeColor(R.attr.cardColor))
        elevation = 6.dpToPx(context).toFloat()
        isClickable = true
        isVisible = false
    }

    init {
        val edge = EDGE_DP.dpToPx(context)
        addView(card, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { setMargins(edge, 0, edge, 0) })
    }

    /** Offers the emojis for [message], the one I reacted with on a disc of [color], or hides them for none */
    fun render(message: ReactableMessage?, color: Int) {
        this.message = message
        card.setPicked(message?.reaction, color)
        if (message == null) {
            card.isVisible = false
        } else if (card.isGone) {
            card.isVisible = true
            card.scaleX = SHOWN_FROM
            card.scaleY = SHOWN_FROM
            card.alpha = 0f
            card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(SHOW_MS)
        }
    }

    /** Waits out of sight while the bubble is off the screen */
    fun leave() {
        card.isInvisible = true
    }

    /**
     * Keeps the emojis over [body], what a message shows, or under it where it leaves no room for them
     * below [top], and always between [top] and [bottom]. They line up with it on the side of who wrote it.
     */
    fun placeBy(body: View, isMe: Boolean, top: Int, bottom: Int) {
        card.isVisible = true
        val from = IntArray(2).also(::getLocationInWindow)
        val at = IntArray(2).also(body::getLocationInWindow)
        val bubble = Rect(0, 0, body.width, body.height).apply { offset(at[0] - from[0], at[1] - from[1]) }
        val toRight = isMe == (layoutDirection == LAYOUT_DIRECTION_LTR)
        val gap = GAP_DP.dpToPx(context)
        val edge = EDGE_DP.dpToPx(context)
        val x = (if (toRight) bubble.right - card.width else bubble.left)
            .coerceIn(edge, (width - edge - card.width).coerceAtLeast(edge))
        val above = bubble.top - gap - card.height
        val lowest = (bottom - gap - card.height).coerceAtLeast(top + gap)
        val y = (if (above >= top + gap) above else bubble.bottom + gap).coerceIn(top + gap, lowest)
        card.pivotX = if (toRight) card.width.toFloat() else 0f
        card.pivotY = if (y == above) card.height.toFloat() else 0f
        card.x = x.toFloat()
        card.y = y.toFloat()
    }

    private companion object {
        /** How far the emojis stay from the bubble, and from the edges of the screen */
        const val GAP_DP = 6
        const val EDGE_DP = 8
        const val SHOWN_FROM = 0.8f
        const val SHOW_MS = 150L
    }

}
