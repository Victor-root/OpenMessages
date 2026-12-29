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
package io.openmessages.common.util.extensions

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.CheckedTextView
import android.widget.CompoundButton
import androidx.annotation.ColorInt
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.CompoundButtonCompat
import androidx.core.widget.TextViewCompat
import io.openmessages.common.journal.TouchWatch
import io.openmessages.common.util.Colors
import io.openmessages.databinding.DialogActionsBinding
import io.reactivex.rxjava3.subjects.Subject

/**
 * Tints the dialog's buttons (positive/negative/neutral) with [color] so dialogs follow the user's
 * chosen theme color instead of the static brand accent, as it reads on the dialog. Works whether
 * called before or after the dialog is shown — the buttons only exist once shown, so we colour them
 * on show otherwise.
 */
fun AlertDialog.themeButtons(@ColorInt color: Int): AlertDialog {
    val readable = Colors.readableOnBackground(context, color)
    val apply = {
        getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(readable)
        getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(readable)
        getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(readable)
    }
    if (isShowing) apply() else setOnShowListener { apply() }
    TouchWatch.watch(this)
    return this
}

/**
 * Tints the check marks of a choice dialog's rows (the boxes of a multi-choice list, the radios of a
 * single-choice one) with [color]. They otherwise keep colorAccent, which is the static brand violet,
 * and clash with buttons already following the user's colour.
 *
 * Call this *after* show(): the list only exists then, and even then it is still empty — rows are
 * created during the first layout pass. Hence the layout listener rather than a single sweep: it fires
 * for every pass, and a ListView reuses the same row Views when it recycles, so rows tinted once stay
 * tinted while scrolling.
 */
fun AlertDialog.themeChoiceItems(@ColorInt color: Int): AlertDialog {
    val tint = ColorStateList.valueOf(Colors.readableOnBackground(context, color))
    val list = listView ?: return this

    list.viewTreeObserver.addOnGlobalLayoutListener {
        for (index in 0 until list.childCount) list.getChildAt(index).tintCheckMarks(tint)
    }
    for (index in 0 until list.childCount) list.getChildAt(index).tintCheckMarks(tint)
    return this
}

/**
 * Applies [tint] to whatever indicates "checked" in this row, whichever widget the platform picked.
 *
 * AppCompat's dialog rows draw the box as a *compound* drawable (android:drawableStart, which is why
 * it sits before the label) and leave checkMarkDrawable null, so tinting the check mark alone did
 * nothing. Both are covered here, plus the CompoundButton some layouts use instead.
 */
private fun View.tintCheckMarks(tint: ColorStateList) {
    when (this) {
        is CompoundButton -> CompoundButtonCompat.setButtonTintList(this, tint)

        is CheckedTextView -> {
            TextViewCompat.setCompoundDrawableTintList(this, tint)
            checkMarkTintList = tint
            invalidate()
        }

        is ViewGroup -> for (index in 0 until childCount) getChildAt(index).tintCheckMarks(tint)
    }
}

fun AlertDialog.Builder.setPositiveButton(@StringRes textId: Int, subject: Subject<Unit>): AlertDialog.Builder {
    return setPositiveButton(textId) { _, _ -> subject.onNext(Unit) }
}

fun AlertDialog.Builder.setNegativeButton(@StringRes textId: Int, subject: Subject<Unit>): AlertDialog.Builder {
    return setNegativeButton(textId) { _, _ -> subject.onNext(Unit) }
}

fun AlertDialog.Builder.setNeutralButton(@StringRes textId: Int, subject: Subject<Unit>): AlertDialog.Builder {
    return setNeutralButton(textId) { _, _ -> subject.onNext(Unit) }
}

fun AlertDialog.setShowing(show: Boolean) {
    if (isShowing && !show) {
        dismiss()
    } else if (!isShowing && show) {
        show()
    }
}

/** A Material 3 outlined field: a thin outline, thicker and in [accent] while it has the focus */
fun Context.outlinedFieldBackground(@ColorInt accent: Int): Drawable = StateListDrawable().apply {
    fun outline(width: Int, color: Int) = GradientDrawable().apply {
        cornerRadius = 12.dpToPx(this@outlinedFieldBackground).toFloat()
        setStroke(width.dpToPx(this@outlinedFieldBackground), color)
    }
    addState(intArrayOf(android.R.attr.state_focused), outline(2, accent))
    addState(intArrayOf(), outline(1, resolveThemeColor(android.R.attr.textColorTertiary)))
}

/**
 * Colours the actions of a dialog as Material 3 does: saving filled in [accent], cancelling and the
 * delete icon in the shade of [accent] that reads on the dialog
 */
fun Colors.styleDialogActions(themed: Context, @ColorInt accent: Int, actions: DialogActionsBinding) {
    actions.save.setBackgroundTint(accent)
    actions.save.setTextColor(contentColorOnTheme(accent))
    val onDialog = readableOnBackground(themed, accent)
    actions.cancel.setTextColor(onDialog)
    actions.delete.setTint(onDialog)
}

/**
 * Keeps the dialog above the keyboard, its actions in view while typing. The window is centred in
 * the room the keyboard leaves only when it is laid out again, which a keyboard rising after the
 * dialog opened no longer brings about since Android 15, so it is asked for each time the
 * keyboard comes or goes.
 */
fun Dialog.keepAboveKeyboard() {
    val window = window ?: return
    var keyboardShown = false
    ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { decor, insets ->
        val shown = insets.isVisible(WindowInsetsCompat.Type.ime())
        if (shown != keyboardShown) {
            keyboardShown = shown
            window.attributes = window.attributes
        }
        ViewCompat.onApplyWindowInsets(decor, insets)
    }
}
