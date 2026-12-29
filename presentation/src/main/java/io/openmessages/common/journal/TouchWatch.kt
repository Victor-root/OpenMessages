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
package io.openmessages.common.journal

import android.app.Dialog
import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.inspector.WindowInspector
import android.widget.Checkable
import android.widget.EditText
import android.widget.TextView
import androidx.core.os.ConfigurationCompat
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.recyclerview.widget.RecyclerView
import io.openmessages.BuildConfig
import io.openmessages.R
import io.openmessages.common.journal.TouchWatch
import java.util.WeakHashMap
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Notes what is touched: every button of every screen, without any of them having to say so. A button
 * goes by its name in the code, and by the one of the app's own text on it. Any other text (a contact, a
 * number, a message, what was typed) is never noted.
 */
internal object TouchWatch {
    private const val WINDOW_BUILT_MS = 350L
    private const val LABELS_TOLD = 4

    private val main = Handler(Looper.getMainLooper())
    private val seen = WeakHashMap<View, Unit>()

    /** Watches [window], called [name] in the journal, and what comes over it */
    fun watch(window: Window, name: String) {
        val callback = window.callback?.takeUnless { it is WatchedWindow } ?: return
        readLabels(window.context)
        window.callback = WatchedWindow(callback, window, name)
    }

    fun watch(dialog: Dialog) {
        if (BuildConfig.DEBUG) dialog.window?.let { window -> watch(window, "dialog") }
    }

    /** Lets what the window receives through, noting what passes */
    private class WatchedWindow(
        private val original: Window.Callback,
        private val window: Window,
        private val name: String
    ) : Window.Callback by original {
        private var fromX = 0f
        private var fromY = 0f
        private var fromScreenX = 0f
        private var fromScreenY = 0f
        private var fingers = 0

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fromX = event.x
                    fromY = event.y
                    fromScreenX = event.rawX
                    fromScreenY = event.rawY
                    fingers = 1
                }

                MotionEvent.ACTION_POINTER_DOWN -> fingers = maxOf(fingers, event.pointerCount)
                MotionEvent.ACTION_CANCEL -> Journal.write("$name: touch taken over by the phone")
                // Told before the touch does anything, for the journal to read in order
                MotionEvent.ACTION_UP -> Journal.write("$name: ${gesture(event)}")
            }
            return original.dispatchTouchEvent(event)
        }

        private fun gesture(event: MotionEvent): String {
            // On the screen rather than in the window, which may follow the finger
            val x = event.rawX - fromScreenX
            val y = event.rawY - fromScreenY
            val held = event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
            val target = under(window.decorView, fromX.toInt(), fromY.toInt())
            return when {
                fingers > 1 -> "$fingers fingers on $target"
                maxOf(abs(x), abs(y)) > ViewConfiguration.get(window.context).scaledTouchSlop -> "swiped " + when {
                    abs(x) > abs(y) -> if (x > 0) "right" else "left"
                    else -> if (y > 0) "down" else "up"
                } + " from $target"
                held -> "held $target"
                else -> "tapped $target"
            }
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            // The buttons of the phone itself, never what is typed on a keyboard
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && event.isSystem && !event.isPrintingKey)
                Journal.write("$name: key ${KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")}")
            return original.dispatchKeyEvent(event)
        }

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            original.onWindowFocusChanged(hasFocus)
            Journal.write("$name: ${if (hasFocus) "in front" else "something came over it"}")
            if (!hasFocus) lookForWindows()
        }

        // Kotlin's delegation leaves out the methods an interface already gives a body to
        override fun onPointerCaptureChanged(hasCapture: Boolean) = original.onPointerCaptureChanged(hasCapture)

        override fun onProvideKeyboardShortcuts(data: List<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) =
            original.onProvideKeyboardShortcuts(data, menu, deviceId)
    }

    /** Tells of the dialogs and menus just opened, which are windows of their own, by the app's own texts in them */
    private fun lookForWindows() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        main.postDelayed({
            WindowInspector.getGlobalWindowViews().filter { root -> root !in seen }.forEach { root ->
                seen[root] = Unit
                val texts = (root as? ViewGroup)?.descendants.orEmpty()
                    .filter(View::isShown).mapNotNull(::labelOf).distinct().take(LABELS_TOLD).joinToString()
                Journal.write("window opened: ${texts.ifEmpty { "no text of the app's own" }}")
                root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(view: View) = Unit
                    override fun onViewDetachedFromWindow(view: View) = Journal.write("window closed")
                })
            }
        }, WINDOW_BUILT_MS)
    }

    private fun under(root: View, x: Int, y: Int): String = root.touchableAt(x, y)?.let(::nameOf) ?: "nothing"

    /** The innermost view that can be touched at that place of the window */
    private fun View.touchableAt(x: Int, y: Int): View? {
        if (visibility != View.VISIBLE) return null
        val at = IntArray(2).also(::getLocationInWindow)
        if (x !in at[0]..at[0] + width || y !in at[1]..at[1] + height) return null
        val inside = (this as? ViewGroup)?.children?.toList()?.asReversed()
            ?.firstNotNullOfOrNull { child -> child.touchableAt(x, y) }
        return inside ?: takeIf { isClickable || isLongClickable }
    }

    private fun nameOf(view: View): String {
        val name = idOf(view) ?: view.javaClass.simpleName
        if (tellsHiding(name)) return "something not told"
        if (view is EditText) return "the text field $name"
        val label = labelOf(view) ?: (view as? ViewGroup)?.descendants?.firstNotNullOfOrNull(::labelOf)
        val state = listOfNotNull(
            label?.let { "text $it" },
            ((view as? Checkable) ?: (view as? ViewGroup)?.descendants?.firstNotNullOfOrNull { it as? Checkable })
                ?.let { "was ${onOff(it.isChecked)}" },
            "selected".takeIf { view.isActivated || view.isSelected },
            "disabled".takeIf { !view.isEnabled },
            rowOf(view)
        )
        return if (state.isEmpty()) name else "$name (${state.joinToString()})"
    }

    private fun idOf(view: View): String? =
        if (view.id == View.NO_ID) null else runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()

    /** Where [view] stands in the list it is in: which row, never what it says */
    private fun rowOf(view: View): String? {
        var row = view
        while (true) {
            val parent = row.parent as? View ?: return null
            if (parent is RecyclerView) return "row ${parent.getChildAdapterPosition(row)} of ${idOf(parent)}"
            row = parent
        }
    }

    @Volatile private var labels: Map<String, String> = emptyMap()
    private var labelsLanguage = ""

    /** The name in the code of the app's own text on [view], if it is one */
    private fun labelOf(view: View): String? {
        // A message, a name or a title may be the very words of a button: "Yes", "This evening"
        if (view is EditText || view.id == R.id.toolbarTitle || rowOf(view) != null) return null
        return ((view as? TextView)?.let { labels[it.text.toString()] } ?: view.contentDescription?.let { labels[it.toString()] })
            ?.takeUnless(::tellsHiding)
    }

    /**
     * Reads every text of the app in [context]'s language, with its name in the code. Android numbers
     * them in a row; what the build left out makes holes in it.
     */
    private fun readLabels(context: Context) {
        val language = ConfigurationCompat.getLocales(context.resources.configuration).toLanguageTags()
        if (language == labelsLanguage) return
        labelsLanguage = language
        thread(name = "OpenMessagesLabels") {
            val read = HashMap<String, String>()
            var id = R.string.app_name and FIRST_OF_KIND
            var holes = 0
            while (holes < LARGEST_HOLE) {
                try {
                    val text = context.resources.getString(id)
                    val name = context.resources.getResourceEntryName(id)
                    // Two texts apart in one language may be the same in another: both are told
                    if (text.count(Char::isLetter) > 1 && '%' !in text) read.merge(text, name) { one, other -> "$one/$other" }
                    holes = 0
                } catch (_: Resources.NotFoundException) {
                    holes++
                }
                id++
            }
            labels = read
        }
    }

    private const val FIRST_OF_KIND = 0xFFFF0000.toInt()
    private const val LARGEST_HOLE = 500
}
