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
package io.openmessages.feature.templates

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import com.jakewharton.rxbinding4.view.clicks
import dagger.android.AndroidInjection
import io.openmessages.R
import io.openmessages.common.Navigator
import io.openmessages.common.ViewModelFactory
import io.openmessages.common.base.ThemedActivity
import io.openmessages.common.glass.asGlassButton
import io.openmessages.common.glass.wrapInGlassSource
import io.openmessages.common.journal.TouchWatch
import io.openmessages.common.util.extensions.keepAboveKeyboard
import io.openmessages.common.util.extensions.outlinedFieldBackground
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.common.util.extensions.setTint
import io.openmessages.common.util.extensions.styleDialogActions
import io.openmessages.databinding.TemplateEditorDialogBinding
import io.openmessages.feature.contacts.ContactsActivity
import io.openmessages.databinding.TemplatesActivityBinding
import io.openmessages.util.note
import io.reactivex.rxjava3.subjects.PublishSubject
import io.reactivex.rxjava3.subjects.Subject
import javax.inject.Inject

class TemplatesActivity : ThemedActivity(), TemplatesView {

    @Inject lateinit var templatesAdapter: TemplatesAdapter
    @Inject lateinit var viewModelFactory: ViewModelFactory
    @Inject lateinit var navigator: Navigator

    private lateinit var binding: TemplatesActivityBinding

    /** The colour of the conversation the templates are picked for, or the app's */
    private var accent = 0

    /** Body of the template awaiting a recipient, held between the picker launch and its result. */
    private var pendingTemplateBody: String? = null

    /** What the editor holds while it is open, to open it again as it was after a rotation */
    private var editorContent: (() -> Bundle)? = null

    private val recipientPicker = registerForActivityResult(StartActivityForResult()) { result ->
        val body = pendingTemplateBody
        pendingTemplateBody = null
        // The picker always returns RESULT_OK; a cancel just carries an empty chip set, in which
        // case we stay on Templates. A real pick hands off to the composer with the recipient(s).
        val addresses = ContactsActivity.getChips(result.data).keys.toList()
        if (result.resultCode == Activity.RESULT_OK && addresses.isNotEmpty()) {
            note { "writing to ${addresses.size} recipients with the template" }
            navigator.showCompose(body = body, addresses = addresses)
        } else {
            note { "no recipient picked for the template, result ${result.resultCode}" }
        }
    }

    override val templateClicksIntent by lazy { templatesAdapter.clicks }
    override val templateLongClicksIntent by lazy { templatesAdapter.longClicks }
    override val addTemplateIntent by lazy { binding.add.clicks() }
    override val saveTemplateIntent: Subject<Triple<Long?, String, String>> = PublishSubject.create()
    override val deleteTemplateIntent: Subject<Long> = PublishSubject.create()
    override val backPressedIntent: Subject<Unit> = PublishSubject.create()

    private val viewModel by lazy {
        ViewModelProvider(this, viewModelFactory)[TemplatesViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AndroidInjection.inject(this)
        super.onCreate(savedInstanceState)
        binding = TemplatesActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setTitle(R.string.templates_title)
        showBackButton(true)
        // Picked from a conversation, they are shown in its colour, as the rest of its screens
        intent.extras?.getLong("threadId")?.takeIf { it != 0L }?.let(threadId::onNext)
        viewModel.bindView(this)
        onBackPressedDispatcher.addCallback(this) { backPressedIntent.onNext(Unit) }

        templatesAdapter.emptyView = binding.empty
        binding.templates.adapter = templatesAdapter

        if (isGlass) binding.add.asGlassButton(binding.list.wrapInGlassSource(), 16)
        theme
            .autoDispose(scope())
            .subscribe { theme ->
                accent = theme.theme
                binding.add.setBackgroundTint(theme.theme)
                binding.add.setTint(theme.textPrimary)
            }

        pendingTemplateBody = savedInstanceState?.getString(KEY_PENDING_BODY)
        savedInstanceState?.getBundle(KEY_EDITOR)?.let { content ->
            openEditor(
                content.getLong(KEY_ID).takeIf { content.containsKey(KEY_ID) },
                content.getString(KEY_TITLE).orEmpty(),
                content.getString(EXTRA_BODY).orEmpty()
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_PENDING_BODY, pendingTemplateBody)
        outState.putBundle(KEY_EDITOR, editorContent?.invoke())
        super.onSaveInstanceState(outState)
    }

    override fun render(state: TemplatesState) {
        templatesAdapter.data = state.templates
    }

    override fun showEditor(template: Template?) =
        openEditor(template?.id, template?.title.orEmpty(), template?.body.orEmpty())

    /** Opens the editor on the template of that [id], or on a new one with null */
    private fun openEditor(id: Long?, title: String, body: String) {
        val editor = TemplateEditorDialogBinding.inflate(layoutInflater)
        editor.heading.setText(if (id == null) R.string.template_new else R.string.template_edit)
        editor.titleField.setText(title)
        editor.field.setText(body)
        editor.field.setSelection(editor.field.length())
        editor.actions.delete.isVisible = id != null

        val dialog = AlertDialog.Builder(this)
            .setView(editor.root)
            .create()
        TouchWatch.watch(dialog)

        listOf(editor.titleField, editor.field).forEach { field ->
            field.background = outlinedFieldBackground(colors.readableOnBackground(this, accent))
        }
        colors.styleDialogActions(this, accent, editor.actions)

        editor.actions.save.setOnClickListener {
            saveTemplateIntent.onNext(
                Triple(id, editor.titleField.text.toString(), editor.field.text.toString())
            )
            dialog.dismiss()
        }
        editor.actions.delete.setOnClickListener {
            id?.let(deleteTemplateIntent::onNext)
            dialog.dismiss()
        }
        editor.actions.cancel.setOnClickListener { dialog.dismiss() }

        // Opened to type the message in, so with the keyboard up
        editor.field.requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dialog.keepAboveKeyboard()
        dialog.setOnDismissListener { editorContent = null }
        dialog.show()

        editorContent = {
            Bundle().apply {
                id?.let { putLong(KEY_ID, it) }
                putString(KEY_TITLE, editor.titleField.text.toString())
                putString(EXTRA_BODY, editor.field.text.toString())
            }
        }
    }

    override fun finishActivity() {
        finish()
    }

    override fun returnTemplate(body: String) {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_BODY, body))
        finish()
    }

    override fun pickRecipientForTemplate(body: String) {
        pendingTemplateBody = body
        val intent = Intent(this, ContactsActivity::class.java)
            .putExtra(ContactsActivity.SHARING_KEY, false)
            .putExtra(ContactsActivity.CHIPS_KEY, hashMapOf<String, String?>())
            .putExtra(ContactsActivity.STANDALONE_KEY, true)
        recipientPicker.launch(intent)
    }

    companion object {
        /** When true, tapping a template returns it (via setResult) instead of opening the composer. */
        const val EXTRA_PICK = "pick"
        const val EXTRA_BODY = "body"

        private const val KEY_PENDING_BODY = "pendingBody"
        private const val KEY_EDITOR = "editor"
        private const val KEY_ID = "id"
        private const val KEY_TITLE = "title"
    }

}
