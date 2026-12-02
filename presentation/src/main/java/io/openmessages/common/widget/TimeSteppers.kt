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
import android.text.format.DateFormat
import androidx.core.view.isVisible
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.util.extensions.withAlpha
import io.openmessages.databinding.ScheduleTimeStepperBinding
import io.openmessages.databinding.TimeSteppersBinding
import java.util.Calendar
import java.util.Locale

/**
 * The hours and minutes of [layout], stepped with its arrows, in the 24 or 12 hour form the phone
 * uses, AM or PM toggled beside them in the latter. [onChanged] is told each step.
 */
class TimeSteppers(private val layout: TimeSteppersBinding, private val onChanged: () -> Unit) {

    private val context: Context = layout.root.context
    private val is24Hour = DateFormat.is24HourFormat(context)

    var hour = 0
        private set
    var minute = 0
        private set

    init {
        bindStepper(layout.hour) { steps -> hour = Math.floorMod(hour + steps, 24) }
        bindStepper(layout.minute) { steps -> minute = Math.floorMod(minute + steps * MINUTE_STEP, 60) }
        layout.amPm.setOnClickListener { hour = (hour + 12) % 24; changed() }
    }

    /** Shows [hour]:[minute] */
    fun set(hour: Int, minute: Int) {
        this.hour = hour
        this.minute = minute
        update()
    }

    /** The arrows readable on the dialog, the boxes a pale shade of [accent] */
    fun style(colors: Colors, accent: Int) {
        val readable = colors.readableOnBackground(context, accent)
        val boxes = accent.withAlpha(BOX_ALPHA)
        listOf(layout.hour, layout.minute).forEach { stepper ->
            stepper.up.setTint(readable)
            stepper.down.setTint(readable)
            stepper.value.setBackgroundTint(boxes)
        }
        layout.amPm.setBackgroundTint(boxes)
        layout.amPm.setTextColor(readable)
    }

    private fun bindStepper(stepper: ScheduleTimeStepperBinding, step: (Int) -> Unit) {
        stepper.up.setOnClickListener { step(1); changed() }
        stepper.down.setOnClickListener { step(-1); changed() }
    }

    private fun changed() {
        update()
        onChanged()
    }

    private fun update() {
        val shownHour = if (is24Hour) hour else (hour + 11) % 12 + 1
        layout.hour.value.text = String.format(Locale.getDefault(), if (is24Hour) "%02d" else "%d", shownHour)
        layout.minute.value.text = String.format(Locale.getDefault(), "%02d", minute)
        layout.amPm.isVisible = !is24Hour
        layout.amPm.text = DateFormat.format("a", Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        })
    }

    companion object {
        const val MINUTE_STEP = 5
        private const val BOX_ALPHA = 0x24
    }

}
