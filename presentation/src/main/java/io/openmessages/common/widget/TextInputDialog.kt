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
package io.openmessages.common.widget

import android.app.Activity
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.EditText
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import io.openmessages.common.journal.TouchWatch
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.hideKeyboard
import io.openmessages.common.util.extensions.keepAboveKeyboard
import io.openmessages.common.util.extensions.outlinedFieldBackground
import io.openmessages.common.util.extensions.styleDialogActions
import io.openmessages.databinding.TextInputDialogBinding

class TextInputDialog(
    context: Activity,
    private val colors: Colors,
    private val themeColor: Int,
    title: String,
    /** Whether a bin offers to clear the text, for a setting that can be left empty */
    clearable: Boolean = true,
    listener: (String) -> Unit
) : AlertDialog(context) {

    private val layout = TextInputDialogBinding.inflate(LayoutInflater.from(context))

    init {
        layout.title.text = title

        // Custom action row (see dialog_actions.xml) instead of the stock AlertDialog buttons,
        // which stack into an ugly column when the localized labels are too wide to fit in a row.
        setView(layout.root)
        TouchWatch.watch(this)
        layout.actions.save.setOnClickListener {
            listener(layout.field.text.toString())
            dismiss()
        }
        layout.actions.delete.isVisible = clearable
        layout.actions.delete.setOnClickListener {
            listener("")
            dismiss()
        }
        layout.actions.cancel.setOnClickListener { dismiss() }
    }

    override fun onStart() {
        super.onStart()
        layout.field.background = context.outlinedFieldBackground(colors.readableOnBackground(context, themeColor))
        colors.styleDialogActions(context, themeColor, layout.actions)

        // Opened to type in, so with the keyboard up and the cursor after what is already there
        layout.field.requestFocus()
        layout.field.setSelection(layout.field.length())
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        keepAboveKeyboard()
    }

    override fun dismiss() {
        // Over another dialog, the keyboard would stay up with nothing left to type in
        layout.field.hideKeyboard()
        super.dismiss()
    }

    /** The field typed in, for what watches it as it changes */
    val field: EditText get() = layout.field

    /** Takes text of [inputType], such as a number, with [hint] shown while the field is empty */
    fun setInput(inputType: Int, @StringRes hint: Int): TextInputDialog {
        layout.field.inputType = inputType
        layout.field.setHint(hint)
        return this
    }

    /** Names the action that saves what was typed, for a dialog that does more than save it */
    fun setSaveLabel(@StringRes label: Int): TextInputDialog {
        layout.actions.save.setText(label)
        return this
    }

    fun setText(text: String): TextInputDialog {
        layout.field.setText(text)
        return this
    }

}
