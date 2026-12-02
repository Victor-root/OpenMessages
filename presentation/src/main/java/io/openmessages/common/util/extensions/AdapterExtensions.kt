/*
 * Copyright (C) 2017 Moez Bhatti <moez.bhatti@gmail.com>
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
package io.openmessages.common.util.extensions

import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

fun RecyclerView.Adapter<*>.autoScrollToStart(recyclerView: RecyclerView) {
    registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
            val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return

            if (layoutManager.stackFromEnd) {
                if (positionStart > 0) {
                    notifyItemChanged(positionStart - 1)
                }

                // A list showing its end keeps showing it, whether what came lands last or ahead of
                // what stays last, such as a message arriving before those still scheduled. Not laid
                // out yet, it is opening, and opens at its end.
                val lastPosition = layoutManager.findLastVisibleItemPosition()
                if (lastPosition == RecyclerView.NO_POSITION || lastPosition == getItemCount() - itemCount - 1) {
                    recyclerView.scrollToPosition(getItemCount() - 1)
                }
            } else {
                // Only what lands at the top is brought into view: scrolling to anything else that
                // changed, such as a conversation sorted further down once unpinned or read, sent
                // the list straight to it
                val firstVisiblePosition = layoutManager.findFirstVisibleItemPosition()
                if (firstVisiblePosition == 0 && positionStart == 0) {
                    recyclerView.scrollToPosition(0)
                }
            }
        }

        // A list kept at its top stays there when its first conversation changes: one sorted up
        // to the top, by a new message or as unread with unread first, stays in view rather than
        // going above it, and one sorted down, read with unread first, is not followed down
        override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) {
            val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
            if (!layoutManager.stackFromEnd && (toPosition == 0 || fromPosition == 0) &&
                    layoutManager.findFirstVisibleItemPosition() == 0) {
                recyclerView.scrollToPosition(0)
            }
        }

        override fun onItemRangeChanged(positionStart: Int, itemCount: Int) {
            val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return

            if (!layoutManager.stackFromEnd) {
                onItemRangeInserted(positionStart, itemCount)
            }
        }
    })
}