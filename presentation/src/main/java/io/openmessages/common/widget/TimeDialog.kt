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

import android.app.Activity
import android.view.LayoutInflater
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import io.openmessages.common.journal.TouchWatch
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.styleDialogActions
import io.openmessages.databinding.TimeDialogBinding

/** A time of day to pick, titled [title], starting on [hour]:[minute] and handed to [onPicked] */
class TimeDialog(
    context: Activity,
    private val colors: Colors,
    @StringRes title: Int,
    hour: Int,
    minute: Int,
    private val onPicked: (hour: Int, minute: Int) -> Unit
) : AlertDialog(context) {

    private val layout = TimeDialogBinding.inflate(LayoutInflater.from(context))
    private val steppers = TimeSteppers(layout.time) {}

    init {
        setView(layout.root)
        TouchWatch.watch(this)
        layout.title.setText(title)
        steppers.set(hour, minute)
        layout.actions.delete.isVisible = false
        layout.actions.cancel.setOnClickListener { dismiss() }
        layout.actions.save.setOnClickListener {
            onPicked(steppers.hour, steppers.minute)
            dismiss()
        }
    }

    override fun onStart() {
        super.onStart()
        val accent = colors.theme().theme
        steppers.style(colors, accent)
        colors.styleDialogActions(context, accent, layout.actions)
    }

}
