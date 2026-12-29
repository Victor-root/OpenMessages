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

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.text.SpannableStringBuilder
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.annotation.IdRes
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.text.italic
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import io.openmessages.R
import io.openmessages.common.util.Colors
import io.openmessages.common.util.DateFormatter
import io.openmessages.common.util.extensions.dpToPx
import io.openmessages.common.util.extensions.localiseSnippet
import io.openmessages.common.widget.initialsOf
import io.openmessages.injection.appComponent
import io.openmessages.model.Conversation
import io.openmessages.receiver.StartActivityFromWidgetReceiver
import io.openmessages.repository.ConversationRepository
import io.openmessages.util.DisplayNames
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.openmessages.util.tryOrNull
import javax.inject.Inject

class WidgetAdapter(intent: Intent) : RemoteViewsService.RemoteViewsFactory {

    companion object {
        private const val MAX_CONVERSATIONS_COUNT = 25
    }

    @Inject lateinit var context: Context
    @Inject lateinit var colors: Colors
    @Inject lateinit var displayNames: DisplayNames
    @Inject lateinit var conversationRepo: ConversationRepository
    @Inject lateinit var dateFormatter: DateFormatter
    @Inject lateinit var prefs: Preferences
    @Inject lateinit var widgetColors: WidgetColors

    private val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID)
    private val smallWidget = intent.getBooleanExtra("small_widget", false)
    private var conversations: List<Conversation> = listOf()
    private val appWidgetManager by lazy { AppWidgetManager.getInstance(context) }

    override fun onCreate() {
        appComponent.inject(this)
    }

    override fun onDataSetChanged() {
        conversations = conversationRepo.getConversationsSnapshot(prefs.unreadAtTop.get())
        note {
            "widget $appWidgetId rows loaded: ${conversations.size} conversations, " +
                    "${conversations.count { it.unread }} unread, at most $MAX_CONVERSATIONS_COUNT shown"
        }

        val remoteViews = RemoteViews(context.packageName, R.layout.widget)
        appWidgetManager.partiallyUpdateAppWidget(appWidgetId, remoteViews)
    }

    /**
     * Returns the number of rows to show. If there are more conversations than the max count,
     * we'll return the max count + 1, where the last row just shows "View more conversations"
     */
    override fun getCount(): Int {
        val count = conversations.size.coerceAtMost(MAX_CONVERSATIONS_COUNT)
        val shouldShowViewMore = count < conversations.size
        return count + if (shouldShowViewMore) 1 else 0
    }

    override fun getViewAt(position: Int): RemoteViews {
        return when {
            position >= MAX_CONVERSATIONS_COUNT -> getOverflowView()
            else -> getConversationView(position)
        }
    }

    private fun getConversationView(position: Int): RemoteViews {
        val conversation = conversations[position]

        val remoteViews = RemoteViews(context.packageName, R.layout.widget_list_item)

        // Avatar, as the app draws it: the first recipient's colour, initials or photo on a rounded tile
        val recipient = conversation.recipients.firstOrNull()
        val avatarTheme = colors.theme(recipient)
        remoteViews.setViewVisibility(R.id.avatar, if (smallWidget) View.GONE else View.VISIBLE)
        remoteViews.setInt(R.id.tile, "setColorFilter", avatarTheme.theme)
        remoteViews.setTextColor(R.id.initial, avatarTheme.textPrimary)
        remoteViews.setInt(R.id.icon, "setColorFilter", avatarTheme.textPrimary)

        val initials = initialsOf(recipient?.contact?.name)
        remoteViews.setTextViewText(R.id.initial, initials)
        remoteViews.setViewVisibility(R.id.icon, if (initials != null) View.GONE else View.VISIBLE)

        remoteViews.setImageViewBitmap(R.id.photo, null)
        recipient?.contact?.photoUri?.let { photoUri ->
            val futureGet = Glide.with(context)
                    .asBitmap()
                    .load(photoUri)
                    .transform(CenterCrop(), RoundedCorners(12.dpToPx(context)))
                    .submit(48.dpToPx(context), 48.dpToPx(context))
            tryOrNull(false) { remoteViews.setImageViewBitmap(R.id.photo, futureGet.get()) }
        }

        // Name
        widgetColors.setText(remoteViews, R.id.name, R.color.textPrimary, R.color.textPrimaryDark)
        remoteViews.setTextViewText(R.id.name, boldText(buildSpannedString {
            append(displayNames.of(conversation))
        }, conversation.unread))

        // Date
        val timestamp = conversation.date.takeIf { it > 0 }?.let(dateFormatter::getConversationTimestamp)
        setDetailColor(remoteViews, R.id.date, conversation.unread)
        remoteViews.setTextViewText(R.id.date, boldText(timestamp, conversation.unread))

        // Snippet
        val localSnippet = context.localiseSnippet(conversation)
        val snippet = when {
            conversation.draft.isNotEmpty() -> context.getString(
                R.string.main_sender_draft,
                conversation.draft
            )

            conversation.me -> context.getString(R.string.main_sender_you, localSnippet)
            else -> localSnippet
        }
        setDetailColor(remoteViews, R.id.snippet, conversation.unread)
        remoteViews.setTextViewText(R.id.snippet,
            italicText(boldText(snippet, conversation.unread), conversation.draft.isNotEmpty()))

        // set fill-in intent to be used for current item
        remoteViews.setOnClickFillInIntent(
            R.id.conversation,
            Intent()
                .putExtra("activityToStart", StartActivityFromWidgetReceiver.COMPOSE_ACTIVITY)
                .putExtra("threadId", conversation.id)
        )

        return remoteViews
    }

    private fun setDetailColor(remoteViews: RemoteViews, @IdRes viewId: Int, unread: Boolean) =
        if (unread) widgetColors.setText(remoteViews, viewId, R.color.textPrimary, R.color.textPrimaryDark)
        else widgetColors.setText(remoteViews, viewId, R.color.textTertiary, R.color.textTertiaryDark)

    private fun getOverflowView(): RemoteViews {
        val view = RemoteViews(context.packageName, R.layout.widget_loading)
        widgetColors.setText(view, R.id.loadingText, R.color.textSecondary, R.color.textSecondaryDark)
        view.setTextViewText(R.id.loadingText, context.getString(R.string.widget_more))
        view.setOnClickFillInIntent(
            R.id.loadingText,
            Intent()
                .putExtra("activityToStart", StartActivityFromWidgetReceiver.MAIN_ACTIVITY)
        )
        return view
    }

    private fun boldText(text: CharSequence?, shouldBold: Boolean): CharSequence? = when {
        shouldBold -> SpannableStringBuilder()
                .bold { append(text) }
        else -> text
    }

    private fun italicText(text: CharSequence?, shouldItalicise: Boolean): CharSequence? = when {
        shouldItalicise -> SpannableStringBuilder()
        .italic { append(text) }
        else -> text
    }

    override fun getLoadingView(): RemoteViews {
        val view = RemoteViews(context.packageName, R.layout.widget_loading)
        view.setTextViewText(R.id.loadingText, context.getText(R.string.widget_loading))
        return view
    }

    override fun getViewTypeCount(): Int {
        return 2
    }

    override fun getItemId(position: Int): Long {
        return position.toLong()
    }

    override fun hasStableIds(): Boolean {
        return false
    }

    override fun onDestroy() {
    }

}