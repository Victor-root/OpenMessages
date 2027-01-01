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

package io.openmessages.feature.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import dagger.android.AndroidInjection
import io.openmessages.R
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.listIntent
import io.openmessages.feature.compose.ComposeActivity
import io.openmessages.feature.main.MainActivity
import io.openmessages.manager.WidgetManager
import io.openmessages.receiver.StartActivityFromWidgetReceiver
import io.openmessages.util.Preferences
import javax.inject.Inject
import androidx.core.net.toUri
import io.openmessages.util.note

class WidgetProvider : AppWidgetProvider() {

    @Inject lateinit var colors: Colors
    @Inject lateinit var prefs: Preferences
    @Inject lateinit var widgetColors: WidgetColors

    override fun onReceive(context: Context, intent: Intent) {
        AndroidInjection.inject(this, context)

        when (intent.action) {
            "${context.packageName}.${WidgetManager.ACTION_NOTIFY_DATASET_CHANGED}" ->
                // Before Android 12 the frame is coloured by the app, which goes with the rows' colours
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) updateData(context)
                else AppWidgetManager.getInstance(context).let { manager -> onUpdate(context, manager, widgetIds(context, manager)) }
            else -> super.onReceive(context, intent)
        }
    }

    /**
     * Update all widgets in the list
     */
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        note { "widget update asked for ${appWidgetIds.size} widgets" }

        updateData(context)
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetId, isSmallWidget(appWidgetManager, appWidgetId))
        }
    }

    /**
     * Notify all the widgets that they should update their adapter data
     */
    // Android 15 favours handing the rows over in the update itself, but they all travel in one
    // binder transaction, and 25 rows with their contact photos are well past its 1 MB limit
    @Suppress("DEPRECATION")
    private fun updateData(context: Context) {
        val appWidgetManager = AppWidgetManager.getInstance(context)

        // We need to update all Mms appwidgets on the home screen.
        appWidgetManager.notifyAppWidgetViewDataChanged(widgetIds(context, appWidgetManager), R.id.conversations)
    }

    private fun widgetIds(context: Context, appWidgetManager: AppWidgetManager): IntArray =
        appWidgetManager.getAppWidgetIds(ComponentName(context, WidgetProvider::class.java))

    /**
     * Update widget when widget size changes
     */
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        updateWidget(context, appWidgetId, isSmallWidget(appWidgetManager, appWidgetId))
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
    }

    /**
     * Returns true when widget has less than 4 columns, else false
     */
    private fun isSmallWidget(appWidgetManager: AppWidgetManager, appWidgetId: Int): Boolean {
        val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
        val size = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)

        var n = 2
        while (70 * n - 30 < size) {
            ++n
        }

        val columns = n - 1

        return columns < 4
    }

    /**
     * Update the widget appWidgetId
     */
    private fun updateWidget(context: Context, appWidgetId: Int, smallWidget: Boolean) {
        note { "widget $appWidgetId redrawn, small=$smallWidget, black=${prefs.black.get()}" }
        val remoteViews = RemoteViews(context.packageName, R.layout.widget)

        val background = if (prefs.black.get()) R.color.black else R.color.backgroundDark
        widgetColors.setTint(remoteViews, R.id.background, R.color.white, background)
        widgetColors.setTint(remoteViews, R.id.toolbar, R.color.backgroundLight, background)
        widgetColors.setText(remoteViews, R.id.title, R.color.textPrimary, R.color.textPrimaryDark)

        // Set adapter for conversations
        val intent = Intent(context, WidgetService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                .putExtra("small_widget", smallWidget)
        intent.data = intent.toUri(Intent.URI_INTENT_SCHEME).toUri()
        // The rows come from WidgetService rather than the update itself, see updateData
        @Suppress("DEPRECATION")
        remoteViews.setRemoteAdapter(R.id.conversations, intent)

        // compose new message image color and on click intent
        remoteViews.setInt(R.id.compose, "setColorFilter", colors.theme().theme)
        remoteViews.setOnClickPendingIntent(
            R.id.compose,
            PendingIntent.getActivity(
                context,
                0,
                // A new message, rather than the screen as it was left
                Intent(context, ComposeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        // use a single pending intent for launching main activity because they
        // can sometimes be in short supply in the OS
        val mainActivityPendingIntent = PendingIntent.getActivity(
            context,
            99,
            // Back to the list already open, closing what is over it, rather than a second one
            context.listIntent(MainActivity::class.java.name)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // title click to load app main activity / conversation view
        remoteViews.setOnClickPendingIntent(R.id.title, mainActivityPendingIntent)

        // pending intent template to be used for all list items
        remoteViews.setPendingIntentTemplate(
            R.id.conversations,
            PendingIntent.getBroadcast(
                context,
                1,
                Intent(context, StartActivityFromWidgetReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
        )

        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, remoteViews)
    }

}
