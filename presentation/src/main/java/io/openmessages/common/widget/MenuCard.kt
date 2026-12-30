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

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.PopupWindow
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
 * The floating card of a menu, holding [content]: it grows out of the corner of what it opens from,
 * and is glass on a glass screen
 */
class MenuCard(private val activity: BaseActivity, private val content: View) {

    private val popup = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)

    init {
        popup.elevation = 12.dpToPx(activity).toFloat()
        popup.animationStyle = R.style.MenuCardAnimation
        activity.glassSource?.takeIf { activity.isGlass }?.let { screen ->
            content.setGlassBackground(screen, GlassLook.text(24.dpToPx(activity).toFloat()))
        }
    }

    /** Opens the card just inside the top corner of [anchor] */
    fun showFrom(anchor: View) {
        val inset = INSET_DP.dpToPx(activity)
        // Android only lines up the end of a card whose width it is given, and until it is shown the
        // card has no direction to place its icons by, which would leave them out of that width
        content.layoutDirection = anchor.layoutDirection
        val room = anchor.rootView.width - 2 * inset
        content.measure(MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
        popup.width = content.measuredWidth
        val inwards = if (anchor.layoutDirection == View.LAYOUT_DIRECTION_RTL) inset else -inset
        popup.showAsDropDown(anchor, inwards, -anchor.height + inset, Gravity.END)
    }

    fun dismiss() = popup.dismiss()

    companion object {
        /** How far the card sits in from the corner of what it opens from */
        private const val INSET_DP = 8

        /** The card listing [entries], their icons in [accent], which gives [onPick] the one picked */
        fun of(activity: BaseActivity, entries: Sequence<MenuItem>, accent: Int, onPick: (MenuItem) -> Unit): MenuCard {
            val menu = MenuCardBinding.inflate(activity.layoutInflater)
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
