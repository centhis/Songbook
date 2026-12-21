// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.SongEditDraft
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.SongTextChanged
import ru.centhis.songbook.databinding.ActivityEditTextBinding

class EditTextActivity : AppCompatActivity() {
    private lateinit var binding: ActivityEditTextBinding
    private lateinit var item: Item
    private lateinit var library: SongLibrary
    private var ukulele = false
    private var draft: SongEditDraft? = null
    private var saving = false
    private var exitDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLibrary()) return
        binding = ActivityEditTextBinding.inflate(layoutInflater)
        setSongbookContent(binding.root)

        val selected = IntentCompat.getSerializableExtra(intent, "item", Item::class.java)
        if (selected == null) {
            finish()
            return
        }
        item = selected
        ukulele = intent.getStringExtra(SettingsContract.SONG_EDIT_VERSION) ==
            SettingsContract.SONG_EDIT_VERSION_UKULELE
        title = getString(if (ukulele) R.string.ukulele else R.string.guitar)
        library = SongLibrary.from(this)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        onBackPressedDispatcher.addCallback(this) { requestExit() }
        binding.songTextET.isEnabled = false
        lifecycleScope.launch {
            try {
                val restored = savedInstanceState?.getString(EDITED_TEXT)
                val loaded = if (restored != null) {
                    val original = savedInstanceState.getString(ORIGINAL_TEXT)
                    SongEditDraft(original, original ?: restored)
                } else library.editDraft(item, ukulele)
                draft = loaded
                binding.songTextET.setText(restored ?: loaded.text)
                binding.songTextET.isEnabled = true
                if (savedInstanceState?.getBoolean(EXIT_DIALOG) == true) requestExit()
            } catch (error: IOException) {
                Log.e(TAG, "Can't read song text", error)
                Toast.makeText(this@EditTextActivity, R.string.folder_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        draft?.let {
            outState.putString(ORIGINAL_TEXT, it.original)
            outState.putString(EDITED_TEXT, binding.songTextET.text.toString())
            outState.putBoolean(EXIT_DIALOG, exitDialog?.isShowing == true)
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        requestExit()
        return true
    }

    private fun requestExit() {
        if (saving || exitDialog?.isShowing == true || isFinishing) return
        val edited = binding.songTextET.text.toString()
        val current = draft
        if (current?.hasChanges(edited) == true) {
            exitDialog = AlertDialog.Builder(this)
                .setTitle(R.string.editor_save_question)
                .setPositiveButton(R.string.editor_save) { _, _ -> save(current, edited) }
                .setNegativeButton(R.string.editor_discard) { _, _ -> openReader() }
                .setNeutralButton(R.string.cancel, null)
                .show()
        } else {
            openReader()
        }
    }

    private fun save(current: SongEditDraft, edited: String) {
        saving = true
        binding.songTextET.isEnabled = false
        lifecycleScope.launch {
            try {
                library.saveEdit(item, ukulele, current.original, edited)
                openReader()
            } catch (error: SongTextChanged) {
                Toast.makeText(this@EditTextActivity, R.string.editor_text_changed, Toast.LENGTH_LONG).show()
            } catch (error: IOException) {
                Log.e(TAG, "Cannot save song text", error)
                Toast.makeText(this@EditTextActivity, R.string.folder_error, Toast.LENGTH_LONG).show()
            } finally {
                saving = false
                binding.songTextET.isEnabled = true
            }
        }
    }

    private fun openReader() {
        if (!intent.getBooleanExtra(RETURN_TO_READER, false)) {
            val reader = Intent(this, TextSongActivity::class.java).putExtra("item", item)
            intent.getStringExtra(SettingsContract.SONG_VERSION)?.let {
                reader.putExtra(SettingsContract.SONG_VERSION, it)
            }
            reader.putExtra(LibrarySearchActivity.FROM_SEARCH, intent.getBooleanExtra(LibrarySearchActivity.FROM_SEARCH, false))
            startActivity(reader)
        }
        finish()
    }

    override fun onDestroy() {
        exitDialog?.dismiss()
        super.onDestroy()
    }

    companion object {
        internal const val RETURN_TO_READER = "returnToReader"
        private val TAG: String = EditTextActivity::class.java.simpleName
        private const val EDITED_TEXT = "editedText"
        private const val ORIGINAL_TEXT = "originalText"
        private const val EXIT_DIALOG = "exitDialog"
    }
}
