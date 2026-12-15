package ru.centhis.songbook.activities

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.MenuItem
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.io.IOException
import java.util.regex.Pattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.Song
import ru.centhis.songbook.databinding.ActivityEditTextBinding

class EditTextActivity : AppCompatActivity() {
    private lateinit var binding: ActivityEditTextBinding
    private lateinit var item: Item
    private lateinit var songFile: File
    private var originalText: String? = null
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEditTextBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val selected = IntentCompat.getSerializableExtra(intent, "item", Item::class.java)
        if (selected == null) {
            finish()
            return
        }
        item = selected
        val ukulele = intent.getStringExtra(SettingsContract.SONG_EDIT_VERSION) ==
            SettingsContract.SONG_EDIT_VERSION_UKULELE
        title = getString(if (ukulele) R.string.ukulele else R.string.guitar)
        songFile = File(
            item.source,
            if (ukulele) SettingsContract.UKULELE_TEXT_FILE else SettingsContract.GUITAR_TEXT_FILE,
        )
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.songTextET.isEnabled = false
        lifecycleScope.launch {
            try {
                val (original, editable) = withContext(Dispatchers.IO) {
                    if (ukulele && !songFile.exists()) {
                        val guitarText = Song.read(File(item.source, SettingsContract.GUITAR_TEXT_FILE)).editorText()
                        if (songFile.createNewFile()) return@withContext "" to guitarText
                    }
                    val text = Song.read(songFile).editorText()
                    text to text
                }
                originalText = original
                binding.songTextET.setText(savedInstanceState?.getString(EDITED_TEXT) ?: editable)
                binding.songTextET.isEnabled = true
            } catch (error: IOException) {
                Log.e(TAG, "Can't read song text", error)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (originalText != null) outState.putString(EDITED_TEXT, binding.songTextET.text.toString())
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        if (saving) return true

        val edited = binding.songTextET.text.toString()
        if (originalText != null && edited != originalText) {
            AlertDialog.Builder(this)
                .setTitle(R.string.save_question)
                .setPositiveButton(R.string.yes) { _, _ -> save(edited) }
                .setNegativeButton(R.string.cancel) { _, _ -> openReader() }
                .show()
        } else {
            openReader()
        }
        return true
    }

    private fun save(edited: String) {
        saving = true
        binding.songTextET.isEnabled = false
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    Song.write(songFile, LINE_SEPARATOR.split(edited).toList(), cacheDir)
                }
                openReader()
            } catch (error: IOException) {
                Log.e(TAG, "Can't save song text", error)
            } finally {
                saving = false
                binding.songTextET.isEnabled = true
            }
        }
    }

    private fun openReader() {
        startActivity(Intent(this, TextSongActivity::class.java).putExtra("item", item))
    }

    private fun Song.editorText(): String = buildString {
        for (line in lines) appendLine(line)
    }

    private companion object {
        val TAG: String = EditTextActivity::class.java.simpleName
        val LINE_SEPARATOR: Pattern = Pattern.compile("\n")
        const val EDITED_TEXT = "editedText"
    }
}
