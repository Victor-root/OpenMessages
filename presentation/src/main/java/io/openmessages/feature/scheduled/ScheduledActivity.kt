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
package io.openmessages.feature.scheduled

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import com.jakewharton.rxbinding4.view.clicks
import dagger.android.AndroidInjection
import io.openmessages.R
import io.openmessages.common.ViewModelFactory
import io.openmessages.common.base.ThemedActivity
import io.openmessages.common.glass.asGlassButton
import io.openmessages.common.glass.wrapInGlassSource
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.util.extensions.themeButtons
import io.openmessages.databinding.ScheduledActivityBinding
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import javax.inject.Inject


class ScheduledActivity : ThemedActivity(), ScheduledView {

    private lateinit var binding: ScheduledActivityBinding

    /** The colour of the conversation the page is for, or the app's */
    private var accent = 0

    @Inject lateinit var scheduledMessageAdapter: ScheduledMessageAdapter
    @Inject lateinit var viewModelFactory: ViewModelFactory

    override val composeIntent by lazy { binding.compose.clicks() }
    override val messagesSelectedIntent by lazy { scheduledMessageAdapter.selectionChanges }
    override val optionsItemIntent: Subject<Int> = PublishSubject.create()
    override val deleteScheduledMessages: Subject<List<Long>> = PublishSubject.create()
    override val sendScheduledMessages: Subject<List<Long>> = PublishSubject.create()
    override val editScheduledMessage: Subject<Long> = PublishSubject.create()
    override val backPressedIntent: Subject<Unit> = PublishSubject.create()

    private val viewModel by lazy {
        ViewModelProvider(this, viewModelFactory)[ScheduledViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidInjection.inject(this)
        super.onCreate(savedInstanceState)
        binding = ScheduledActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setTitle(R.string.scheduled_title)
        showBackButton(true)
        // Those of a conversation are shown in its colour, as the rest of its screens
        intent.extras?.getLong("conversationId")?.takeIf { it != 0L }?.let(threadId::onNext)
        viewModel.bindView(this)
        onBackPressedDispatcher.addCallback(this) { backPressedIntent.onNext(Unit) }

        scheduledMessageAdapter.emptyView = binding.empty
        binding.messages.adapter = scheduledMessageAdapter

        if (isGlass) binding.compose.asGlassButton(binding.list.wrapInGlassSource(), 16)
        theme
            .autoDispose(scope())
            .subscribe { theme ->
                accent = theme.theme
                scheduledMessageAdapter.accent = theme.theme
                binding.sampleMessage.setBackgroundTint(theme.theme)
                binding.sampleMessage.setTextColor(theme.textPrimary)
                binding.compose.setTint(theme.textPrimary)
                binding.compose.setBackgroundTint(theme.theme)
            }
    }

    override fun render(state: ScheduledState) {
        scheduledMessageAdapter.contacts = state.contacts
        state.scheduledMessages?.let { scheduledMessageAdapter.data = it }

        setTitle(when {
            (state.selectedMessages > 0) ->
                resources.getQuantityString(R.plurals.compose_title_selected, state.selectedMessages, state.selectedMessages)
            else -> getString(R.string.scheduled_title)
        })

        // show/hide menu items
        toolbar?.menu?.findItem(R.id.select_all)?.isVisible =
            ((scheduledMessageAdapter.itemCount > 1) && (state.selectedMessages != 0))
        toolbar?.menu?.findItem(R.id.delete)?.isVisible =
            ((scheduledMessageAdapter.itemCount != 0) && (state.selectedMessages != 0))
        toolbar?.menu?.findItem(R.id.copy)?.isVisible =
            ((scheduledMessageAdapter.itemCount != 0) && (state.selectedMessages != 0))
        toolbar?.menu?.findItem(R.id.send_now)?.isVisible =
            ((scheduledMessageAdapter.itemCount != 0) && (state.selectedMessages != 0))
        toolbar?.menu?.findItem(R.id.edit_message)?.isVisible =
            ((scheduledMessageAdapter.itemCount != 0) && (state.selectedMessages == 1))

        // show compose button
        binding.compose.isVisible = state.conversationId == null
    }

    override fun clearSelection() = scheduledMessageAdapter.clearSelection()

    override fun toggleSelectAll() = scheduledMessageAdapter.toggleSelectAll()

    override fun showDeleteDialog(messages: List<Long>) {
        val count = messages.size
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_delete_title)
            .setMessage(resources.getQuantityString(R.plurals.dialog_delete_chat, count, count))
            .setPositiveButton(R.string.button_delete) { _, _ -> deleteScheduledMessages.onNext(messages) }
            .setNegativeButton(R.string.button_cancel, null)
            .show()
            .themeButtons(accent)
    }

    override fun showSendNowDialog(messages: List<Long>) {
        val count = messages.size
        AlertDialog.Builder(this)
            .setTitle(R.string.main_menu_send_now)
            .setMessage(resources.getQuantityString(R.plurals.dialog_send_now, count, count))
            .setPositiveButton(R.string.main_menu_send_now) { _, _ -> sendScheduledMessages.onNext(messages) }
            .setNegativeButton(R.string.button_cancel, null)
            .show()
            .themeButtons(accent)
    }

    override fun showEditMessageDialog(message: Long) {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_edit_scheduled_message_title)
            .setMessage(R.string.dialog_edit_scheduled_message)
            .setPositiveButton(R.string.dialog_edit_scheduled_message_positive_button) { _, _ ->
                editScheduledMessage.onNext(message)
            }
            .setNegativeButton(R.string.button_cancel, null)
            .show()
            .themeButtons(accent)
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.scheduled_messages, menu)
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        optionsItemIntent.onNext(item.itemId)
        return true
    }

    override fun finishActivity() {
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        scheduledMessageAdapter.saveSelection(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        scheduledMessageAdapter.restoreSelection(savedInstanceState)
    }

}
