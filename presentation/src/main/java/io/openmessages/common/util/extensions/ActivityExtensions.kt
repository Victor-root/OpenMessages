/*
 * Copyright (C) 2019 Moez Bhatti <moez.bhatti@gmail.com>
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

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.os.Build
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.ActivityResultLauncher
import com.bluelinelabs.conductor.Router
import io.openmessages.R
import io.openmessages.util.noteFailure

fun Activity.dismissKeyboard() {
    window.currentFocus?.let { focus ->
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(focus.windowToken, 0)

        focus.clearFocus()
    }
}

/**
 * Hands the back gesture to the controllers of [router] first, and to the activity once they have
 * nothing left to go back from
 */
fun ComponentActivity.handleBackThrough(router: Router) {
    onBackPressedDispatcher.addCallback(this) {
        if (!router.handleBack()) {
            isEnabled = false
            onBackPressedDispatcher.onBackPressed()
            isEnabled = true
        }
    }
}

/**
 * Launches with [input], or says so where no app answers: a file picker is a system app like any
 * other, and some phones have it removed
 */
fun <I> ActivityResultLauncher<I>.launchOrTell(context: Context, input: I) {
    try {
        launch(input)
    } catch (e: ActivityNotFoundException) {
        noteFailure(e) { "opening the system file picker" }
        context.makeToast(R.string.no_app_found)
    }
}

/**
 * Closes the activity without its exit animation
 */
fun Activity.finishWithoutAnimation() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        finish()
    } else {
        finish()
        // The only way to skip it before Android 14
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
