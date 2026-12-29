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

import android.view.View
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.recyclerview.widget.RecyclerView

/**
 * Slides a glass header off the top of the screen with the list scrolling behind it, by as much as
 * the list itself moved, and back down as it scrolls back. Left halfway, it settles where it is nearest.
 */
class GlassHeaderSlide(private val header: View) : RecyclerView.OnScrollListener() {

    /** Whether the header stays in view however the list scrolls */
    var pinned = false
        set(value) {
            field = value
            if (value) show()
        }

    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
        // A list laid out anew may no longer have anything to scroll the header back with
        if (dy == 0 && !recyclerView.canScrollVertically(-1)) show()
        if (dy == 0 || pinned) return
        header.animate().cancel()
        header.translationY = (header.translationY - dy).coerceIn(-header.height.toFloat(), 0f)
    }

    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
        if (newState != RecyclerView.SCROLL_STATE_IDLE || pinned) return
        // The room left for the header at the top of the list would show as a gap without it
        val nearTop = recyclerView.computeVerticalScrollOffset() < header.height
        if (nearTop || header.translationY > -header.height / 2f) show() else slideTo(-header.height.toFloat())
    }

    fun show() = slideTo(0f)

    private fun slideTo(y: Float) {
        header.animate().cancel()
        if (header.translationY == y) return
        header.animate().translationY(y).setDuration(SETTLE_MILLIS).setInterpolator(FastOutSlowInInterpolator()).start()
    }

    private companion object {
        const val SETTLE_MILLIS = 200L
    }

}
