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
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import io.openmessages.R
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.resolveThemeAttribute
import io.openmessages.common.util.extensions.resolveThemeColor
import io.openmessages.common.util.extensions.withAlpha

/** The emojis a message can be reacted to with, side by side, [onPick] given the one tapped. */
class ReactionRow(context: Context, private val onPick: (String) -> Unit) : LinearLayout(context) {

    private val emojis = EMOJIS.map { emoji ->
        AppCompatTextView(context).apply {
            text = emoji
            gravity = Gravity.CENTER
            // The size of a button, whatever the size chosen for texts
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24f)
            setTextColor(context.resolveThemeColor(android.R.attr.textColorPrimary))
            includeFontPadding = false
            foreground = ContextCompat.getDrawable(context,
                context.resolveThemeAttribute(android.R.attr.selectableItemBackgroundBorderless))
            setOnClickListener { onPick(emoji) }
        }
    }

    init {
        val padding = PADDING_DP.dpToPx(context)
        setPadding(padding, padding, padding, padding)
        val size = EMOJI_DP.dpToPx(context)
        emojis.forEach { view -> addView(view, LayoutParams(0, size, 1f)) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = resolveSize((emojis.size * EMOJI_DP + 2 * PADDING_DP).dpToPx(context), widthMeasureSpec)
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
    }

    /** Shows [mine] as picked, on a disc of [color] */
    fun setPicked(mine: String?, color: Int) = emojis.forEach { view ->
        view.isSelected = view.text == mine
        view.background = ContextCompat.getDrawable(context, R.drawable.circle).takeIf { view.isSelected }
        view.backgroundTintList = ColorStateList.valueOf(color.withAlpha(SELECTED_ALPHA))
    }

    private companion object {
        val EMOJIS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏", "👎")
        const val EMOJI_DP = 44
        const val PADDING_DP = 4
        const val SELECTED_ALPHA = 0x40
    }

}
