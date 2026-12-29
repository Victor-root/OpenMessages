/*
 * Copyright (C) 2026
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

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import io.openmessages.BuildConfig
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Everything the app logs and what the phone does around it, copied from the side menu to be sent:
 * enough to find the cause of a problem without asking again.
 *
 * Neither names, numbers, texts nor file names ever go in: the lines written by the code hold none.
 * What libraries log is cut down to its [plainWords], and should a line let something through all the
 * same, [masked] and [withoutPeople] take out addresses and the names the phone knows.
 *
 * Kept in files, as the phone may end the app at any time, and only in the debug and test builds.
 */
object Journal {
    private const val TAG = "OpenMessagesJournal"
    private const val FILE_BYTES = 200_000L

    // GitHub refuses a comment of more than 65,536 characters: some are left for what goes with it
    private const val COPIED_CHARS = 60_000

    private const val CRASH_FRAMES = 30
    private const val CRASH_WAIT_MS = 1000L

    private val writer: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { Thread(it, TAG).apply { priority = Thread.MIN_PRIORITY } }
    }

    // Only used on the writer's thread
    private val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
    private val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)
    private var lastDay = ""
    private var lastEvent = ""
    private var lastAt = 0L
    private var repeats = 0

    /** While the hidden conversations are open, nothing is told of what is done there but what fails */
    @Volatile var isHushed = false

    private lateinit var application: Application

    fun start(app: Application) {
        if (!BuildConfig.DEBUG) return
        application = app
        keepCrashes()
        Timber.plant(Tree)
        PhoneWatch.start(app)
    }

    /** What the app logs goes in the journal, named after the class it comes from */
    private object Tree : Timber.DebugTree() {
        private const val OWN = "io.openmessages."

        // They say the same lines at every message, thousands of them in a sync
        private val chatty = setOf("MmsConfig", "ShortcutManagerImpl", "EmojiReactionRepositoryImpl")

        /** The whole name of the class, for [log] to tell the app's own lines from those of its libraries */
        override fun createStackElementTag(element: StackTraceElement): String =
            element.className.substringBefore('$')

        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            val source = tag.orEmpty().substringAfterLast('.')
            if ((source in chatty || isHushed) && priority < Log.WARN) return
            val said = said(message, t).let { words -> if (tag.orEmpty().startsWith(OWN)) words else plainWords(words) }
            val failure = t?.let { "FAILED: ${describe(it)}" }
            val level = if (priority >= Log.WARN) "(!) " else ""
            put("$level$source: ${listOfNotNull(said.ifEmpty { null }, failure).joinToString(" ")}")
        }
    }

    /** What the phone does around the app, and what is touched */
    fun write(event: String) {
        if (!isHushed) put(event)
    }

    private fun put(event: String) {
        if (!BuildConfig.DEBUG) return
        val at = System.currentTimeMillis()
        val line = masked(event)
        writer.execute { append(at, line) }
    }

    /** The journal ready to paste, folded under one line on GitHub, without the names in [people]. Blocking. */
    fun forPaste(context: Context, people: List<String>): String {
        val title = "Open Messages ${BuildConfig.VERSION_NAME} journal, ${Build.MANUFACTURER} ${Build.MODEL}, " +
                "Android ${Build.VERSION.RELEASE}"
        val head = "<details>\n<summary>$title</summary>\n\n```text\n"
        val foot = "\n```\n\n</details>\n"
        val report = PhoneReport.build(context)
        val lines = writer.submit<String> {
            settleRepeats()
            listOf(olderFile(), file()).filter(File::exists).joinToString("") { it.readText() }.trim()
        }.get()
        val room = COPIED_CHARS - head.length - foot.length - report.length
        val kept = when {
            lines.length <= room -> lines
            else -> "(older lines left out)\n" + lines.takeLast(room).substringAfter('\n')
        }
        return head + withoutPeople("$report\n$kept", people).replace("```", "'''") + foot
    }

    private fun append(at: Long, event: String) {
        // The same thing over and over takes one line, which tells how often and until when
        if (event == lastEvent) {
            repeats++
            lastAt = at
            return
        }
        settleRepeats()
        val today = day.format(at)
        if (today != lastDay) {
            lastDay = today
            save("\n--- $today ---")
        }
        save("\n${time.format(at)} $event")
        lastEvent = event
    }

    private fun settleRepeats() {
        if (repeats > 0) save(" (${repeats + 1} times, last at ${time.format(lastAt)})")
        repeats = 0
        lastEvent = ""
    }

    private fun save(text: String) {
        try {
            val file = file()
            if (file.length() > FILE_BYTES) file.renameTo(olderFile())
            file.appendText(text)
        } catch (e: IOException) {
            Log.w(TAG, "not kept", e)
        }
    }

    private fun file() = File(application.noBackupFilesDir, "journal")

    private fun olderFile() = File(application.noBackupFilesDir, "journal.older")

    /** Has a crash end up in the journal before the app is gone */
    private fun keepCrashes() {
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            put("CRASH on the thread ${thread.name}: ${describe(error, CRASH_FRAMES)}")
            try {
                writer.submit {}.get(CRASH_WAIT_MS, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                Log.w(TAG, "crash not kept", e)
            } finally {
                system?.uncaughtException(thread, error)
            }
        }
    }
}
