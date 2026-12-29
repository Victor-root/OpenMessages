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

import autodispose2.androidx.lifecycle.scope
import autodispose2.autoDispose
import io.openmessages.common.base.BaseViewModel
import io.openmessages.util.Preferences
import io.openmessages.util.note
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.kotlin.plusAssign
import io.reactivex.rxjava3.schedulers.Schedulers
import javax.inject.Inject
import javax.inject.Named

class TemplatesViewModel @Inject constructor(
    @Named("pick") private val pick: Boolean,
    private val prefs: Preferences
) : BaseViewModel<TemplatesView, TemplatesState>(TemplatesState()) {

    init {
        // Keep the list in sync with the persisted preference so add/edit/delete reflect immediately.
        disposables += prefs.templates.asObservable()
            .map(::parse)
            .subscribeOn(Schedulers.io())
            .observeOn(AndroidSchedulers.mainThread())
            .subscribe { templates ->
                note { "templates listed: ${templates.size}" }
                newState { copy(templates = templates) }
            }
    }

    override fun bindView(view: TemplatesView) {
        super.bindView(view)

        // Add a new template
        view.addTemplateIntent
            .autoDispose(view.scope())
            .subscribe { view.showEditor(null) }

        // Long-press to edit an existing template
        view.templateLongClicksIntent
            .autoDispose(view.scope())
            .subscribe { template -> view.showEditor(template) }

        // Tap to use a template. From the picker (compose's "+") return it to the conversation;
        // otherwise open the recipient picker, then the composer once a recipient is chosen.
        view.templateClicksIntent
            .autoDispose(view.scope())
            .subscribe { template ->
                note { "template chosen, for the open conversation=$pick" }
                if (pick) view.returnTemplate(template.body)
                else view.pickRecipientForTemplate(template.body)
            }

        // Save from the editor (new or edited)
        view.saveTemplateIntent
            .autoDispose(view.scope())
            .subscribe { (id, title, body) -> saveTemplate(id, title, body) }

        // Delete from the editor
        view.deleteTemplateIntent
            .autoDispose(view.scope())
            .subscribe { id -> deleteTemplate(id) }

        view.backPressedIntent
            .autoDispose(view.scope())
            .subscribe { view.finishActivity() }
    }

    private fun parse(json: String): List<Template> = Templates.parse(json)

    private fun persist(templates: List<Template>) = prefs.templates.set(Templates.serialize(templates))

    private fun saveTemplate(id: Long?, title: String, body: String) {
        val trimmedBody = body.trim()
        if (trimmedBody.isEmpty()) {
            note { "template not saved: its message is empty" }
            return
        }
        val trimmedTitle = title.trim()
        val current = parse(prefs.templates.get())
        val updated = when (id) {
            null -> current + Template(System.currentTimeMillis(), trimmedTitle, trimmedBody)
            else -> current.map {
                if (it.id == id) it.copy(title = trimmedTitle, body = trimmedBody) else it
            }
        }
        note { "template saved, new=${id == null}, now ${updated.size}" }
        persist(updated)
    }

    private fun deleteTemplate(id: Long) {
        note { "template deleted" }
        persist(parse(prefs.templates.get()).filterNot { it.id == id })
    }

}
