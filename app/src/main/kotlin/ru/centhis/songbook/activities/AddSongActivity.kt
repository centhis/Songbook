// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.LibraryFile
import ru.centhis.songbook.data.SearchSongResult
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.databinding.ActivityAddSongBinding
import ru.centhis.songbook.parsing.AmDm
import ru.centhis.songbook.parsing.FiveLadPage
import ru.centhis.songbook.parsing.chordCacheFile
import ru.centhis.songbook.parsing.downloadChord
import ru.centhis.songbook.util.sendSongError

class AddSongActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAddSongBinding
    private lateinit var fiveLadPage: FiveLadPage
    private lateinit var result: SearchSongResult
    private var loadJob: Job? = null
    private var saveJob: Job? = null
    private var text: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLibrary()) return
        binding = ActivityAddSongBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        fiveLadPage = FiveLadPage(binding.addWv)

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
        val isFiveLad = "5lad.ru" in address
        loadJob = lifecycleScope.launch {
            val dialog = showLoadingDialog()
            val song = try {
                when {
                    "amdm.ru" in address -> AmDm.song(url)
                    isFiveLad -> fiveLadPage.song(url)
                    else -> return@launch
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "onError: ", error)
                if (isFiveLad) {
                    Toast.makeText(this@AddSongActivity, "Something wrong with html request", Toast.LENGTH_SHORT).show()
                }
                return@launch
            } finally {
                dialog.dismiss()
            }

            text = song.text
            binding.testFind.text = song.text
            if (song.chordsSrc.isNotEmpty()) try {
                showChordImages(song.chordsSrc)
            } catch (error: IOException) {
                Log.e(TAG, "Cannot read chord cache", error)
            }
        }
    }

    private suspend fun showChordImages(urls: List<String>) {
        val directory = SongLibrary.from(this@AddSongActivity).chords
        val (cached, missing) = withContext(Dispatchers.IO) {
            urls.mapNotNull { url ->
                try {
                    url to chordCacheFile(url, directory)
                } catch (error: IllegalArgumentException) {
                    Log.e(TAG, "Invalid chord image path", error)
                    null
                }
            }.partition { (_, file) -> file.exists() }
        }
        for ((_, file) in cached) showChordImage(decode(file))
        for ((url, _) in missing.distinctBy { (_, file) -> file }) {
            val file = try {
                downloadChord(url, directory)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e(TAG, "Couldn't download chord", error)
                continue
            }
            showChordImage(decode(file))
        }
    }

    private suspend fun decode(file: LibraryFile): Bitmap? =
        withContext(Dispatchers.IO) { file.inputStream().use { BitmapFactory.decodeStream(it) } }

    private fun showChordImage(bitmap: Bitmap?) {
        if (bitmap == null) return
        val imageView = ImageView(this)
        val size = (60 * resources.displayMetrics.density).roundToInt()
        binding.searchChordsLL.addView(imageView, LinearLayout.LayoutParams(size, size))
        imageView.setImageBitmap(bitmap)
        binding.chordsSV.isVisible = true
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
            if (::result.isInitialized && saveJob?.isActive != true) saveSong()
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun saveSong() {
        val selection = result
        val contents = text.toString()
        saveJob = lifecycleScope.launch {
            try {
                val directory = SongLibrary.from(this@AddSongActivity).importSong(
                    selection.artistName, selection.songName, contents
                )
                showSavedDialog(selection, directory)
            } catch (error: CancellationException) {
                throw error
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
        loadJob?.cancel()
        if (::fiveLadPage.isInitialized) fiveLadPage.close()
        super.onDestroy()
    }

    private companion object {
        val TAG: String = AddSongActivity::class.java.name
    }
}
