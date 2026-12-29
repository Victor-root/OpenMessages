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
package io.openmessages.feature.settings.autodelete

import android.app.Activity
import android.view.LayoutInflater
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import io.openmessages.common.journal.TouchWatch
import io.openmessages.common.util.Colors
import io.openmessages.common.util.extensions.hideKeyboard
import io.openmessages.common.util.extensions.keepAboveKeyboard
import io.openmessages.common.util.extensions.outlinedFieldBackground
import io.openmessages.common.util.extensions.setBackgroundTint
import io.openmessages.databinding.SettingsAutoDeleteDialogBinding

class AutoDeleteDialog(
    context: Activity,
    private val colors: Colors,
    private val themeColor: Int,
    listener: (Int) -> Unit
) : AlertDialog(context) {

    private val layout = SettingsAutoDeleteDialogBinding.inflate(LayoutInflater.from(context))

    init {
        setView(layout.root)
        TouchWatch.watch(this)
        layout.never.setOnClickListener {
            listener(0)
            dismiss()
        }
        layout.cancel.setOnClickListener { dismiss() }
        layout.save.setOnClickListener {
            listener(layout.field.text.toString().toIntOrNull() ?: 0)
            dismiss()
        }
    }

    override fun onStart() {
        super.onStart()
        // As the app's other dialogs: saving filled in the theme colour, the rest in its shade that
        // reads on the dialog, and the keyboard up to type the number in
        val onDialog = colors.readableOnBackground(context, themeColor)
        layout.field.background = context.outlinedFieldBackground(onDialog)
        layout.never.setTextColor(onDialog)
        layout.cancel.setTextColor(onDialog)
        layout.save.setBackgroundTint(themeColor)
        layout.save.setTextColor(colors.contentColorOnTheme(themeColor))
        layout.field.requestFocus()
        layout.field.setSelection(layout.field.length())
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        keepAboveKeyboard()
    }

    override fun dismiss() {
        // It would otherwise stay up behind the confirmation that may follow
        layout.field.hideKeyboard()
        super.dismiss()
    }

    fun setExpiry(days: Int): AutoDeleteDialog {
        when (days) {
            0 -> layout.field.text = null
            else -> layout.field.setText(days.toString())
        }
        return this
    }

}
