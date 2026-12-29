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
package io.openmessages.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import io.openmessages.manager.WidgetManager
import io.openmessages.receiver.NightModeReceiver
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NightModeManager @Inject constructor(
    private val context: Context,
    private val prefs: Preferences,
    private val widgetManager: WidgetManager
) {

    /** Applies the chosen theme, and in automatic mode the one of this time of day */
    fun updateCurrentTheme() {
        val automatic = prefs.nightMode.get() == Preferences.NIGHT_MODE_AUTO
        if (automatic) {
            // If the last nightStart was more recent than the last nightEnd, then it's night time
            prefs.night.set(getPreviousInstanceOfTime(prefs.nightStart.get()) > getPreviousInstanceOfTime(prefs.nightEnd.get()))
        }

        AppCompatDelegate.setDefaultNightMode(when (prefs.nightMode.get()) {
            Preferences.NIGHT_MODE_SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            Preferences.NIGHT_MODE_ON -> AppCompatDelegate.MODE_NIGHT_YES
            Preferences.NIGHT_MODE_AUTO -> if (prefs.night.get()) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
            else -> AppCompatDelegate.MODE_NIGHT_NO
        })
        note { "theme applied: night mode ${prefs.nightMode.get()}, night=${isNight()}" }
        widgetManager.updateTheme()

        scheduleNextSwitch(automatic)
    }

    /** Whether what the app draws outside of its own screens is dark */
    fun isNight(): Boolean = when (prefs.nightMode.get()) {
        Preferences.NIGHT_MODE_SYSTEM ->
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        Preferences.NIGHT_MODE_ON -> true
        Preferences.NIGHT_MODE_AUTO -> prefs.night.get()
        else -> false
    }

    fun updateNightMode(mode: Int) {
        prefs.nightMode.set(mode)
        if (mode != Preferences.NIGHT_MODE_AUTO) prefs.night.set(mode == Preferences.NIGHT_MODE_ON)
        updateCurrentTheme()
    }

    fun updateBlack(black: Boolean) {
        prefs.black.set(black)
        widgetManager.updateTheme()
    }

    fun setNightStart(hour: Int, minute: Int) {
        prefs.nightStart.set("$hour:$minute")
        updateCurrentTheme()
    }

    fun setNightEnd(hour: Int, minute: Int) {
        prefs.nightEnd.set("$hour:$minute")
        updateCurrentTheme()
    }

    /**
     * Has the theme applied again when the night next starts or ends. A single alarm at a time, set
     * again by each start of the app: a repeating one is lost when the phone restarts, and may come
     * up to a day late.
     */
    private fun scheduleNextSwitch(automatic: Boolean) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, NightModeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)

        if (!automatic) {
            alarmManager.cancel(intent)
            return
        }

        val next = listOf(prefs.nightStart.get(), prefs.nightEnd.get()).minOf { time ->
            getPreviousInstanceOfTime(time).apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
        }
        note { "next day or night switch in ${(next - System.currentTimeMillis()) / 60000} min" }
        alarmManager.setWindow(AlarmManager.RTC, next, TimeUnit.MINUTES.toMillis(10), intent)
    }

    private fun createCalendar(time: String): Calendar {
        val calendar = parseTime(time)

        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, calendar.get(Calendar.HOUR_OF_DAY))
            set(Calendar.MINUTE, calendar.get(Calendar.MINUTE))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    /**
     * Parses the hour and minute out of the [time], which should be formatted h:mm
     */
    fun parseTime(time: String): Calendar {
        return tryOrNull {
            SimpleDateFormat("H:mm", Locale.US).parse(time)
                ?.let { parsedTime -> Calendar.getInstance().apply { this.time = parsedTime } }
        } ?: tryOrNull {
            // Parse the legacy timestamp format (<=3.1.3)
            SimpleDateFormat("h:mm a", Locale.US).parse(time)
                ?.let { parsedTime -> Calendar.getInstance().apply { this.time = parsedTime } }
        } ?: run {
            note { "a night time setting can't be read, 18 h used" }
            Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 18) }
        }
    }

    /**
     * Returns a Calendar set to the most recent occurrence of this time
     */
    private fun getPreviousInstanceOfTime(time: String): Calendar {
        val currentTime = System.currentTimeMillis()
        val calendar = createCalendar(time)

        while (calendar.timeInMillis > currentTime) {
            calendar.add(Calendar.DAY_OF_YEAR, -1)
        }

        return calendar
    }

}