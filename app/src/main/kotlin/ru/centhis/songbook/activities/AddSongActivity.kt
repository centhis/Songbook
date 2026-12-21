// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.LibraryFile
import ru.centhis.songbook.data.SearchSongResult
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.Song
import ru.centhis.songbook.data.SongImportConflict
import ru.centhis.songbook.data.SongImportNameCollision
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.SongPreferences
import ru.centhis.songbook.data.defaultInstrument
import ru.centhis.songbook.databinding.ActivityAddSongBinding
import ru.centhis.songbook.parsing.AmDm
import ru.centhis.songbook.parsing.FiveLad
import ru.centhis.songbook.reader.renderSongText
import ru.centhis.songbook.reader.showChords
import ru.centhis.songbook.util.sendSongError

class AddSongActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAddSongBinding
    private lateinit var result: SearchSongResult
    private var loadJob: Job? = null
    private var saveJob: Job? = null
    private var replaceDialog: AlertDialog? = null
    private val fingerings = mutableMapOf<String, String>()
    private var text: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLibrary()) return
        binding = ActivityAddSongBinding.inflate(layoutInflater)
        setSongbookContent(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val selected = IntentCompat.getSerializableExtra(intent, "item", SearchSongResult::class.java)
        if (selected == null) {
            finish()
            return
        }
        result = selected
        title = result.songName
        loadSong()
    }

    private fun loadSong() {
        val url = result.href
        val address = url.lowercase(Locale.ROOT)
        val isFiveLad = url.startsWith(FiveLad.CATALOG)
        loadJob = lifecycleScope.launch {
            val dialog = showLoadingDialog()
            val song = try {
                when {
                    isFiveLad -> FiveLad.song(url)
                    "amdm.ru" in address -> AmDm.song(url)
                    else -> return@launch
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "onError: ", error)
                if (isFiveLad) {
                    Toast.makeText(this@AddSongActivity, R.string.five_lad_song_error, Toast.LENGTH_LONG).show()
                    finish()
                }
                return@launch
            } finally {
                dialog.dismiss()
            }

            text = song.text
            val preview = Song(song.text?.lines() ?: return@launch)
            binding.previewText.renderSongText(preview, 16, 0) {}
            val instrument = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE).defaultInstrument
            binding.chordsSV.showChords(preview, 0, instrument, fingerings::get) { key, value ->
                fingerings[key] = value
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.songbook_add_song_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            finish()
            true
        }
        R.id.add_song_AmDm -> {
            if (::result.isInitialized && saveJob?.isActive != true && replaceDialog?.isShowing != true) saveSong()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun saveSong(replaceContents: String? = null) {
        val selection = result
        val contents = text ?: return
        saveJob = lifecycleScope.launch {
            try {
                val directory = SongLibrary.from(this@AddSongActivity).importSong(
                    selection.artistName, selection.songName, contents, replaceContents
                )
                if (fingerings.isNotEmpty()) {
                    val prefs = SongPreferences.load(directory)
                    fingerings.forEach { (key, value) -> prefs.putString(key, value) }
                }
                showSavedDialog(selection, directory)
            } catch (error: CancellationException) {
                throw error
            } catch (conflict: SongImportConflict) {
                replaceDialog = AlertDialog.Builder(this@AddSongActivity)
                    .setTitle(R.string.import_replace_question)
                    .setMessage(R.string.import_replace_message)
                    .setPositiveButton(R.string.import_replace) { _, _ -> saveSong(conflict.existingText) }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            } catch (error: SongImportNameCollision) {
                Toast.makeText(this@AddSongActivity, R.string.import_name_collision, Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                Log.e(TAG, "saveSong: ", error)
                sendSongError(this@AddSongActivity, "saveSong: $error")
                Toast.makeText(this@AddSongActivity, R.string.song_saved_error, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showSavedDialog(selection: SearchSongResult, directory: LibraryFile) {
        AlertDialog.Builder(this)
            .setTitle(R.string.add_song_ad_title)
            .setMessage(R.string.add_song_ad_message)
            .setPositiveButton(R.string.add_song_ok_button) { _, _ ->
                val item = Item(selection.songName, directory.path, "text")
                getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)
                    .edit().putString(SettingsContract.CURRENT_AUTHOR, selection.artistName).apply()
                startActivity(Intent(this, TextSongActivity::class.java).putExtra("item", item))
            }
            .setNegativeButton(R.string.add_song_cancel_button) { _, _ -> finish() }
            .show()
    }

    override fun onDestroy() {
        replaceDialog?.dismiss()
        loadJob?.cancel()
        super.onDestroy()
    }

    private companion object {
        val TAG: String = AddSongActivity::class.java.name
    }
}
