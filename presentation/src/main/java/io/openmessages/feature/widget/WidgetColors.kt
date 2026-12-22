/*
 * Copyright (C) 2025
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
package io.openmessages.feature.widget

import android.content.Context
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.IdRes
import io.openmessages.common.util.extensions.getColorCompat
import io.openmessages.util.NightModeManager
import io.openmessages.util.Preferences
import javax.inject.Inject

/**
 * Colours the widgets for the light or the dark theme
 */
class WidgetColors @Inject constructor(
    private val context: Context,
    private val nightModeManager: NightModeManager,
    private val prefs: Preferences
) {

    fun setText(views: RemoteViews, @IdRes viewId: Int, @ColorRes light: Int, @ColorRes dark: Int) =
        set(views, viewId, "setTextColor", light, dark)

    fun setTint(views: RemoteViews, @IdRes viewId: Int, @ColorRes light: Int, @ColorRes dark: Int) =
        set(views, viewId, "setColorFilter", light, dark)

    private fun set(views: RemoteViews, viewId: Int, method: String, light: Int, dark: Int) {
        val lightColor = context.getColorCompat(light)
        val darkColor = context.getColorCompat(dark)

        // Following the phone's theme, the home screen picks the colour itself, the app running or not
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                prefs.nightMode.get() == Preferences.NIGHT_MODE_SYSTEM) {
            views.setColorInt(viewId, method, lightColor, darkColor)
        } else {
            views.setInt(viewId, method, if (nightModeManager.isNight()) darkColor else lightColor)
        }
    }

}
