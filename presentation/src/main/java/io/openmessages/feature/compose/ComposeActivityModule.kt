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
package io.openmessages.feature.compose

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.ViewModel
import dagger.Module
import dagger.Provides
import dagger.multibindings.IntoMap
import io.openmessages.injection.ViewModelKey
import io.openmessages.model.Attachment
import javax.inject.Named

@Module
class ComposeActivityModule {
    private companion object {
        val MESSAGE_SCHEMES = setOf("sms", "smsto", "mms", "mmsto")
    }

    @Provides
    @Named("query")
    fun provideQuery(activity: ComposeActivity): String = activity.intent.extras?.getString("query") ?: ""

    @Provides
    @Named("threadId")
    fun provideThreadId(activity: ComposeActivity): Long {
        // A conversation picked from the share sheet is named by the id of its shortcut
        val shortcutId = activity.intent.getStringExtra(ShortcutManagerCompat.EXTRA_SHORTCUT_ID)
        return shortcutId?.toLongOrNull() ?: activity.intent.extras?.getLong("threadId") ?: 0L
    }

    @Provides
    @Named("addresses")
    fun provideAddresses(activity: ComposeActivity): List<String> =
        activity.messageUri
            ?.encodedSchemeSpecificPart
            ?.substringBefore('?')
            ?.let(Uri::decode)
            ?.removePrefix("//")
            ?.split(",", ";")
            ?.map(String::trim)
            ?.filter { it.isNotEmpty() }
            ?: listOf()

    @Provides
    @Named("text")
    fun provideSharedText(activity: ComposeActivity): String {
        val subject = activity.intent?.getStringExtra(Intent.EXTRA_SUBJECT)

        // Apps may give the same text several ways, of which only one is kept
        val text = sequenceOf(
            activity.intent?.getCharSequenceExtra(Intent.EXTRA_TEXT),
            activity.intent?.getCharSequenceExtra("sms_body"),
            activity.messageUri?.bodies
        ).firstOrNull { !it.isNullOrEmpty() }

        return listOf(subject, text).filterNot { it.isNullOrEmpty() }.joinToString("\n")
    }

    /** The link the screen was opened with, when it is one to write a message with */
    private val ComposeActivity.messageUri: Uri?
        get() = intent?.data?.takeIf { uri -> uri.scheme in MESSAGE_SCHEMES }

    /** The text of a link such as sms:12345678?body=hello%20there&body=goodbye */
    private val Uri.bodies: String?
        get() = encodedQuery
            // Taken apart before it is decoded: the text may itself hold what separates its parts
            ?.split("&")
            ?.filter { it.startsWith("body=") }
            ?.joinToString("\n") { Uri.decode(it.removePrefix("body=")) }

    @Provides
    @Named("attachments")
    fun provideSharedAttachments(activity: ComposeActivity): List<Attachment> {
        val uris = mutableListOf<Uri>()
        when (activity.intent.action) {
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(activity.intent, Intent.EXTRA_STREAM, Uri::class.java)?.run(uris::add)
            }
            // Other screens of the app, forwarding a message or a picture, hand over a list with no action
            else -> {
                IntentCompat.getParcelableArrayListExtra(activity.intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.run(uris::addAll)
            }
        }
        return uris.map { Attachment(activity, it) }
    }

    @Provides
    @Named("mode")
    fun provideSharedAction(activity: ComposeActivity): String =
        activity.intent.getStringExtra("mode") ?: ""

    @Provides
    @Named("subscriptionId")
    fun provideSubscriptionId(activity: ComposeActivity): Int =
        activity.intent.getIntExtra("subscriptionId", -1)

    @Provides
    @Named("sendAsGroup")
    fun provideSendAsGroup(activity: ComposeActivity): Boolean? =
        if (!activity.intent.hasExtra("sendAsGroup")) null
        else activity.intent.getBooleanExtra("sendAsGroup", false)

    @Provides
    @Named("scheduleDateTime")
    fun provideSharedScheduleDateTime(activity: ComposeActivity): Long =
        activity.intent.getLongExtra("scheduleDateTime", 0L)

    @Provides
    @IntoMap
    @ViewModelKey(ComposeViewModel::class)
    fun provideComposeViewModel(viewModel: ComposeViewModel): ViewModel = viewModel

}
