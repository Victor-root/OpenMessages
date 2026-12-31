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
package io.openmessages.common.base

import android.os.Bundle
import android.view.View
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import io.openmessages.common.util.extensions.setVisible
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.schedulers.Schedulers
import io.reactivex.rxjava3.subjects.BehaviorSubject
import io.reactivex.rxjava3.subjects.Subject

/**
 * Base RecyclerView.Adapter that provides some convenience when creating a new Adapter, such as
 * data list handing and item animations
 */
abstract class BaseAdapter<T, VHT : RecyclerView.ViewHolder> : RecyclerView.Adapter<VHT>() {

    private var shown: List<T> = ArrayList()

    /** The list [submit] is preparing, if any */
    @Volatile private var submitted: List<T>? = null

    var data: List<T>
        get() = shown
        set(value) {
            submitted = null
            if (shown !== value) show(value, DiffUtil.calculateDiff(getDiffUtilCallback(shown, value)))
        }

    /**
     * Sets [data] once compared with the list shown, away from the main thread, which a long list
     * would hold up. Only the latest list given is ever shown, and [onShown] called after it.
     */
    fun submit(value: List<T>, onShown: () -> Unit) {
        if (value === (submitted ?: shown)) return
        submitted = value
        val callback = getDiffUtilCallback(shown, value)
        Schedulers.computation().scheduleDirect {
            if (submitted !== value) return@scheduleDirect
            val diff = DiffUtil.calculateDiff(callback)
            AndroidSchedulers.mainThread().scheduleDirect {
                if (submitted === value) {
                    submitted = null
                    show(value, diff)
                    onShown()
                }
            }
        }
    }

    private fun show(value: List<T>, diff: DiffUtil.DiffResult) {
        shown = value
        loaded = true
        dropSelectionGone()
        diff.dispatchUpdatesTo(this)
        onDatasetChanged(diff)

        emptyView?.setVisible(value.isEmpty())
    }

    /**
     * Whether a list has been handed to [data] yet. Until one has, the list is not known to be
     * empty, only not loaded, and the [emptyView] stays hidden.
     */
    private var loaded = false

    /**
     * This view can be set, and the adapter will automatically control the visibility of this view
     * based on the data
     */
    var emptyView: View? = null
        set(value) {
            field = value
            field?.setVisible(loaded && data.isEmpty())
        }

    /** Each value is a copy, as what is done with it may only run once the selection was cleared */
    val selectionChanges: Subject<List<Long>> = BehaviorSubject.create()

    private val selection = mutableListOf<Long>()

    /**
     * Toggles the selected state for a particular view
     *
     * If we are currently in selection mode (we have an active selection), then the state will
     * toggle. If we are not in selection mode, then we will only toggle if [force]
     */
    protected fun toggleSelection(id: Long, force: Boolean = true): Boolean {
        if (!force && selection.isEmpty()) return false

        when (selection.contains(id)) {
            true -> selection.remove(id)
            false -> selection.add(id)
        }

        selectionChanges.onNext(selection.toList())
        return true
    }

    protected val isSelecting get() = selection.isNotEmpty()

    protected fun isSelected(id: Long): Boolean {
        return selection.contains(id)
    }

    /** Unselects what left the list, such as a scheduled message once sent */
    private fun dropSelectionGone() {
        if (selection.isEmpty()) return
        val ids = (0 until itemCount).mapTo(HashSet(), ::getItemId)
        if (selection.retainAll(ids)) selectionChanges.onNext(selection.toList())
    }

    fun clearSelection() {
        selection.clear()
        selectionChanges.onNext(selection.toList())
        notifyDataSetChanged()
    }

    /** Keeps the selection in [outState], for [restoreSelection] once the screen is rebuilt */
    fun saveSelection(outState: Bundle) {
        outState.putLongArray(SELECTION_KEY, selection.toLongArray())
    }

    /**
     * Selects again what [saveSelection] kept, such as after the phone is turned. The screen asks
     * the new adapter what is selected, and a selection left only in its title would act on nothing.
     */
    fun restoreSelection(savedInstanceState: Bundle) {
        val ids = savedInstanceState.getLongArray(SELECTION_KEY)?.takeIf { it.isNotEmpty() } ?: return
        selection.clear()
        selection += ids.toList()
        selectionChanges.onNext(selection.toList())
        notifyDataSetChanged()
    }

    fun toggleSelectAll() {
        val needToSelectAll = (selection.size != itemCount)

        selection.clear()

        if (needToSelectAll) {
            for (position in 0 until itemCount)
                selection += getItemId(position)
        }

        // fire a single change event now
        selectionChanges.onNext(selection.toList())

        notifyDataSetChanged()
    }

    fun getItem(position: Int): T {
        return data[position]
    }

    /**
     * The item at [position], or null where the list holds none.
     *
     * For the positions a view reports about itself, which are not always positions the list has.
     * A view being taken out of the list reports no position at all, which reads as -1, and one
     * whose list has changed since it was last laid out reports where it used to be. Asking
     * [getItem] either of those is an error rather than an empty answer, and thrown from a touch
     * handler or a layout pass it takes the screen down with it.
     */
    fun getItemOrNull(position: Int): T? = data.getOrNull(position)

    override fun getItemCount(): Int {
        return data.size
    }

    /** Called once [data] has changed, [diff] being what changed in it */
    open fun onDatasetChanged(diff: DiffUtil.DiffResult) {}

    /**
     * Allows the adapter implementation to provide a custom DiffUtil.Callback
     * If not, then the abstract implementation will be used
     */
    private fun getDiffUtilCallback(oldData: List<T>, newData: List<T>): DiffUtil.Callback {
        return object : DiffUtil.Callback() {
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                    areItemsTheSame(oldData[oldItemPosition], newData[newItemPosition])

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                    areContentsTheSame(oldData[oldItemPosition], newData[newItemPosition])

            override fun getOldListSize() = oldData.size

            override fun getNewListSize() = newData.size
        }
    }

    protected open fun areItemsTheSame(old: T, new: T): Boolean {
        return old == new
    }

    protected open fun areContentsTheSame(old: T, new: T): Boolean {
        return old == new
    }

    private companion object {
        const val SELECTION_KEY = "adapter_selection"
    }

}
