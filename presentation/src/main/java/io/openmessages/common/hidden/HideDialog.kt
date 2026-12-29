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
package io.openmessages.common.hidden

import android.content.Context
import androidx.appcompat.app.AlertDialog
import io.openmessages.R

/** Explains what hiding a conversation does and how to find it again, then runs [hide] once agreed to */
fun hideDialog(context: Context, hide: () -> Unit): AlertDialog = AlertDialog.Builder(context)
    .setTitle(R.string.hidden_hide)
    .setMessage(listOfNotNull(
        context.getString(R.string.hidden_dialog_message),
        context.getString(R.string.hidden_dialog_access, context.getString(R.string.launcher_name)),
        if (context.hasScreenLock) null else context.getString(R.string.hidden_dialog_no_lock)
    ).joinToString("\n\n"))
    .setPositiveButton(R.string.hidden_hide) { _, _ -> hide() }
    .setNegativeButton(R.string.button_cancel, null)
    .create()
