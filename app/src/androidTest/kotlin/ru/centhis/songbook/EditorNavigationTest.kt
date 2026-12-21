// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Before
import org.junit.Test
import ru.centhis.songbook.activities.EditTextActivity
import ru.centhis.songbook.activities.MainActivity
import ru.centhis.songbook.activities.TextSongActivity
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.LibraryLocation
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.SongLibrary

class EditorNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val artist by lazy { SongLibrary.from(context).songs.resolve("EditorTest-${UUID.randomUUID()}") }
    private var foreground: ActivityScenario<MainActivity>? = null

    @Before fun requireTree() {
        assumeNotNull(LibraryLocation.selected(context))
        foreground = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun cleanup() {
        try {
            if (LibraryLocation.selected(context) != null && artist.isDirectory) artist.delete()
        } finally {
            foreground?.close()
        }
    }

    @Test fun backAndArrowOfferSameChoicesAndDiscardKeepsExistingText() {
        val directory = artist.resolve("song").apply { mkdirs() }
        directory.resolve("text.txt").writeText("Am\nСтрока\n")
        val item = Item("song", directory.path, "folder")
        val intent = Intent(context, TextSongActivity::class.java).putExtra("item", item)
        ActivityScenario.launch<TextSongActivity>(intent).use { reader ->
            val editor = openEditor(reader, R.id.action_add_ukulele_version)
            try {
                awaitReady(editor)
                assertFalse(directory.resolve("ukulele.txt").exists())
                instrumentation.runOnMainSync {
                    editor.findViewById<EditText>(R.id.songTextET).setText("Dm\nНовая строка\n")
                    editor.onBackPressedDispatcher.onBackPressed()
                }
                assertExitChoices()
                clickButton(R.string.cancel)
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    assertFalse(editor.isFinishing)
                    assertEquals("Dm\nНовая строка\n", editor.findViewById<EditText>(R.id.songTextET).text.toString())
                    assertTrue(editor.onOptionsItemSelected(menuItem(editor, android.R.id.home)))
                }
                assertExitChoices()
                clickButton(R.string.editor_discard)
                await("Editor did not finish") { onMain { editor.isFinishing } }
                assertFalse(directory.resolve("ukulele.txt").exists())
                assertEquals("Am\nСтрока\n", directory.resolve("text.txt").readText())
                await("Original song was not reopened") {
                    var visible = false
                    reader.onActivity {
                        val rows = it.findViewById<LinearLayout>(R.id.textSongLayout)
                        visible = (rows.getChildAt(1) as? TextView)?.text == "Строка"
                    }
                    visible
                }
            } finally {
                instrumentation.runOnMainSync { editor.finish() }
            }
        }
    }

    @Test fun backCanSaveNewUkuleleVersionAndCloseEditor() {
        val directory = artist.resolve("song").apply { mkdirs() }
        directory.resolve("text.txt").writeText("Am\nСтрока\n")
        val intent = Intent(context, TextSongActivity::class.java)
            .putExtra("item", Item("song", directory.path, "folder"))
            .putExtra(SettingsContract.SONG_VERSION, SettingsContract.SONG_VERSION_UKULELE)
        ActivityScenario.launch<TextSongActivity>(intent).use { reader ->
            val editor = openEditor(reader, R.id.action_add_ukulele_version)
            try {
                awaitReady(editor)
                instrumentation.runOnMainSync {
                    editor.findViewById<EditText>(R.id.songTextET).setText("Dm\nНовая строка\n")
                    editor.onBackPressedDispatcher.onBackPressed()
                }
                clickButton(R.string.editor_save)
                await("Editor did not finish") { onMain { editor.isFinishing } }
                assertEquals("Dm\nНовая строка\n", directory.resolve("ukulele.txt").readText())
                assertEquals("Am\nСтрока\n", directory.resolve("text.txt").readText())
                await("Reader did not reload the ukulele version") {
                    var visible = false
                    reader.onActivity {
                        val rows = it.findViewById<LinearLayout>(R.id.textSongLayout)
                        visible = (rows.getChildAt(1) as? TextView)?.text == "Новая строка"
                    }
                    visible
                }
            } finally {
                instrumentation.runOnMainSync { editor.finish() }
            }
        }
    }

    @Test fun recreationKeepsEditedTextAndConfirmationForExistingVersion() = checkRecreation(false)

    @Test fun recreationKeepsEditedTextAndConfirmationForNewUkuleleVersion() = checkRecreation(true)

    private fun checkRecreation(ukulele: Boolean) {
        val directory = artist.resolve("song-$ukulele").apply { mkdirs() }
        val guitar = directory.resolve("text.txt").apply { writeText("Am\nСтрока\n") }
        val target = if (ukulele) directory.resolve("ukulele.txt") else guitar
        val version = if (ukulele) SettingsContract.SONG_EDIT_VERSION_UKULELE else SettingsContract.SONG_EDIT_VERSION_GUITAR
        val intent = Intent(context, EditTextActivity::class.java)
            .putExtra("item", Item("song-$ukulele", directory.path, "folder"))
            .putExtra(SettingsContract.SONG_EDIT_VERSION, version)
            .putExtra(EditTextActivity.RETURN_TO_READER, true)
        ActivityScenario.launch<EditTextActivity>(intent).use { editor ->
            await("Editor did not load") {
                var ready = false
                editor.onActivity { ready = it.findViewById<EditText>(R.id.songTextET).isEnabled }
                ready
            }
            editor.onActivity {
                it.findViewById<EditText>(R.id.songTextET).setText("Dm\nСохранённая строка\n")
                it.onBackPressedDispatcher.onBackPressed()
            }
            assertExitChoices()
            editor.recreate()
            assertExitChoices()
            editor.onActivity {
                assertEquals("Dm\nСохранённая строка\n", it.findViewById<EditText>(R.id.songTextET).text.toString())
            }
            if (ukulele) assertFalse(target.exists()) else assertEquals("Am\nСтрока\n", target.readText())
            clickButton(R.string.editor_save)
            await("Text was not saved after recreation") {
                try {
                    target.exists() && target.readText() == "Dm\nСохранённая строка\n"
                } catch (_: IOException) {
                    false
                }
            }
            if (ukulele) assertEquals("Am\nСтрока\n", guitar.readText())
        }
    }

    private fun openEditor(reader: ActivityScenario<TextSongActivity>, menuId: Int): EditTextActivity {
        val monitor = instrumentation.addMonitor(EditTextActivity::class.java.name, null, false)
        try {
            reader.onActivity { assertTrue(it.onOptionsItemSelected(menuItem(it, menuId))) }
            return requireNotNull(instrumentation.waitForMonitorWithTimeout(monitor, 5_000)) as EditTextActivity
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun menuItem(activity: Activity, id: Int) = PopupMenu(activity, activity.window.decorView)
        .menu.add(0, id, 0, "")

    private fun awaitReady(editor: EditTextActivity) = await("Editor did not load") {
        onMain { editor.findViewById<EditText>(R.id.songTextET).isEnabled }
    }

    private fun onMain(condition: () -> Boolean): Boolean {
        var result = false
        instrumentation.runOnMainSync { result = condition() }
        return result
    }

    private fun assertExitChoices() {
        for (label in listOf(R.string.editor_save, R.string.editor_discard, R.string.cancel)) {
            await("Missing exit choice ${context.getString(label)}") { button(label) != null }
        }
    }

    private fun clickButton(label: Int) = await("Unable to click ${context.getString(label)}") {
        button(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun button(label: Int): AccessibilityNodeInfo? {
        val text = context.getString(label)
        return instrumentation.uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)
            ?.firstOrNull { it.isClickable && it.text?.toString().equals(text, ignoreCase = true) }
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        do {
            if (condition()) return
            SystemClock.sleep(32)
        } while (SystemClock.uptimeMillis() < deadline)
        fail(message)
    }
}
