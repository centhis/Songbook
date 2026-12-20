// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.LibraryFile
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.Song
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.SongPreferences
import ru.centhis.songbook.databinding.ActivityTextSongBinding
import ru.centhis.songbook.parsing.downloadChord
import ru.centhis.songbook.reader.SmartScroll
import ru.centhis.songbook.reader.SongAutoScroll
import ru.centhis.songbook.reader.SongPlayback
import ru.centhis.songbook.reader.renderSongText

class TextSongActivity : AppCompatActivity() {
    private lateinit var binding: ActivityTextSongBinding
    private lateinit var item: Item
    private lateinit var library: SongLibrary
    private lateinit var preferences: SharedPreferences
    private lateinit var songPreferences: SongPreferences
    private lateinit var playback: SongPlayback
    private lateinit var autoScroll: SongAutoScroll
    private lateinit var smartScroll: SmartScroll
    private var hasUkulele = false
    private var ukulele = false
    private var fontSize = SettingsContract.FS_SONG_MIN
    private var semitones = 0
    private var song: Song? = null
    private var songJob: Job? = null
    private var diagramsJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLibrary()) return
        binding = ActivityTextSongBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val selected = IntentCompat.getSerializableExtra(intent, "item", Item::class.java)
        if (selected == null) {
            finish()
            return
        }
        item = selected
        title = item.name
        ukulele = intent.getStringExtra(SettingsContract.SONG_VERSION) == SettingsContract.SONG_VERSION_UKULELE
        library = SongLibrary.from(this)
        preferences = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)

        setAudioEnabled(false)
        autoScroll = SongAutoScroll(binding.textScrollView, lifecycleScope)
        smartScroll = SmartScroll(this, binding, autoScroll)
        binding.playBtn.setOnClickListener { playback.toggle() }
        binding.scrollBtn.setOnClickListener {
            if (!::songPreferences.isInitialized) return@setOnClickListener
            smartScroll.stop()
            val speed = songPreferences.getInt(SettingsContract.SCROLL_SONG, 0)
            val countdown = songPreferences.getInt(SettingsContract.SCROLL_COUNTDOWN, 0).takeUnless { it == 0 }
                ?: preferences.getInt(SettingsContract.SCROLL_COUNTDOWN, SettingsContract.DEFAULT_SCROLL_COUNTDOWN)
            autoScroll.toggle(playback.durationMillis, speed, countdown)
        }
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.fsUpBtn.setOnClickListener { changeFontSize(1) }
        binding.fsDownBtn.setOnClickListener { changeFontSize(-1) }
        binding.increaseToneBtn.setOnClickListener { transpose(1) }
        binding.decreaseToneBtn.setOnClickListener { transpose(-1) }
    }

    override fun onStart() {
        super.onStart()
        if (!::item.isInitialized) return
        songJob = lifecycleScope.launch {
            val directory = library.file(item)
            songPreferences = SongPreferences.load(directory)
            fontSize = songPreferences.getInt(SettingsContract.FS_SONG, 0).takeUnless { it == 0 }
                ?: preferences.getInt(SettingsContract.FS_SONG, SettingsContract.FS_SONG_MIN)
            semitones = songPreferences.getInt(SettingsContract.TRANSPOND_SONG, 0)
            updateToneButtons()
            try {
                val files = withContext(Dispatchers.IO) { directory.children().associateBy { it.name } }
                hasUkulele = SettingsContract.UKULELE_TEXT_FILE in files
                invalidateOptionsMenu()
                setupPlayback(files["song.mp3"]?.uri)
                val filename = if (ukulele) SettingsContract.UKULELE_TEXT_FILE else SettingsContract.GUITAR_TEXT_FILE
                song = withContext(Dispatchers.IO) { files[filename]?.readSong() ?: throw IOException("Missing song") }
                renderText()
                renderDiagrams()
            } catch (error: IOException) {
                Log.e(TAG, "Cannot read song text", error)
                android.widget.Toast.makeText(this@TextSongActivity, R.string.folder_error, android.widget.Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onPause() {
        if (::smartScroll.isInitialized) smartScroll.stop()
        super.onPause()
    }

    override fun onStop() {
        songJob?.cancel()
        diagramsJob?.cancel()
        stopPlayback()
        super.onStop()
    }

    override fun onDestroy() {
        if (::playback.isInitialized) playback.release()
        super.onDestroy()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.songbook_song_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        if (!::item.isInitialized) return false
        val switchInstrument = menu.findItem(R.id.actionSwitchInstrument)
        switchInstrument.isVisible = hasUkulele
        menu.findItem(R.id.action_add_ukulele_version).setTitle(
            if (hasUkulele) R.string.edit_ukulele_version else R.string.add_ukulele_version,
        )
        switchInstrument.setTitle(if (ukulele) R.string.guitar else R.string.switch_ukulele)
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> leave(authorIntent())
            R.id.action_song_settings ->
                leave(Intent(this, SettingsSongActivity::class.java).putExtra("item", this.item))
            R.id.actionSwitchInstrument -> {
                val version = if (ukulele) SettingsContract.SONG_VERSION_GUITAR else SettingsContract.SONG_VERSION_UKULELE
                leave(Intent(this, TextSongActivity::class.java).putExtra("item", this.item)
                    .putExtra(SettingsContract.SONG_VERSION, version))
            }
            R.id.action_edit -> edit(SettingsContract.SONG_EDIT_VERSION_GUITAR)
            R.id.action_add_ukulele_version -> edit(SettingsContract.SONG_EDIT_VERSION_UKULELE)
            R.id.action_delete -> confirmDelete()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun setAudioEnabled(enabled: Boolean) {
        for (button in listOf(binding.playBtn, binding.scrollBtn)) {
            button.isEnabled = enabled
        }
    }

    private fun setupPlayback(audio: android.net.Uri?) {
        if (::playback.isInitialized) playback.release()
        playback = SongPlayback(this, audio) { playing ->
            with(binding.playBtn) {
                if (isActivated == playing) return@with
                isActivated = playing
                contentDescription = getString(if (playing) R.string.reader_stop else R.string.reader_play)
                tooltipText = contentDescription
                setImageResource(if (playing) R.drawable.ic_baseline_stop_24 else R.drawable.ic_baseline_play_arrow_24)
                scaleX = 0.94f
                scaleY = 0.94f
                animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
        }
        setAudioEnabled(playback.isAvailable)
    }

    private fun changeFontSize(change: Int) {
        if (!::songPreferences.isInitialized) return
        fontSize = if (change > 0) {
            (fontSize + change).coerceAtMost(SettingsContract.FS_SONG_MAX)
        } else {
            (fontSize + change).coerceAtLeast(SettingsContract.FS_SONG_MIN)
        }
        songPreferences.putInt(SettingsContract.FS_SONG, fontSize)
        renderText()
    }

    private fun transpose(change: Int) {
        if (!::songPreferences.isInitialized) return
        semitones = (semitones + change).coerceIn(SettingsContract.TRANSPOND_MIN, SettingsContract.TRANSPOND_MAX)
        songPreferences.putInt(SettingsContract.TRANSPOND_SONG, semitones)
        updateToneButtons()
        renderText()
        renderDiagrams()
    }

    private fun updateToneButtons() {
        binding.increaseToneBtn.isActivated = semitones > 0
        binding.decreaseToneBtn.isActivated = semitones < 0
        val shift = getString(R.string.reader_tone_shift, semitones)
        binding.increaseToneBtn.stateDescription = shift
        binding.decreaseToneBtn.stateDescription = shift
    }

    private fun renderText() {
        val currentSong = song ?: return
        binding.textSongLayout.renderSongText(currentSong.lines, fontSize, semitones) { rows ->
            smartScroll.bind(currentSong.lines, rows)
        }
    }

    private fun renderDiagrams() {
        diagramsJob?.cancel()
        binding.textChordsSV.visibility = android.view.View.GONE
        binding.textChordsLL.removeAllViews()
        if (!preferences.getBoolean(SettingsContract.SHOW_CHORDS, false)) return
        val chordNames = song?.chords(semitones) ?: return
        val directory = if (ukulele) library.ukuleleChords else library.chords
        val diagrams = chordNames.mapNotNull { chord ->
            if ('/' in chord || '\\' in chord) return@mapNotNull null
            val name = chord.replace('#', 'w')
            directory.resolve(if (ukulele) "$name.png" else "${name}_0.gif")
        }
        diagramsJob = lifecycleScope.launch {
            val (cached, missing) = try {
                withContext(Dispatchers.IO) { diagrams.partition { it.isFile } }
            } catch (error: IOException) {
                Log.e(TAG, "Cannot read chord cache", error)
                return@launch
            }
            for (file in cached) try {
                showDiagram(file)
            } catch (error: IOException) {
                Log.e(TAG, "Cannot read chord diagram", error)
            }
            if (ukulele) {
                for (file in missing) {
                    try {
                        showDiagram(downloadChord("https://ukula.ru/newchords/${file.name}", directory))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.e(TAG, "Can't load ukulele diagram", error)
                    }
                }
            }
        }
    }

    private suspend fun showDiagram(file: LibraryFile) {
        val bitmap = withContext(Dispatchers.IO) { file.inputStream().use { BitmapFactory.decodeStream(it) } } ?: return
        val size = resources.getDimensionPixelSize(R.dimen.reader_diagram_size)
        val inset = resources.getDimensionPixelSize(R.dimen.reader_diagram_inset)
        val chord = file.name.substringBeforeLast('.').removeSuffix("_0").replace('w', '#')
        val diagram = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply { setMargins(inset, 0, inset, 0) }
            setBackgroundResource(R.drawable.reader_diagram_background)
            setPadding(inset, inset, inset, inset)
            contentDescription = getString(R.string.reader_chord_diagram, chord)
            setImageBitmap(bitmap)
        }
        binding.textChordsLL.addView(diagram)
        binding.textChordsSV.visibility = android.view.View.VISIBLE
    }

    private fun edit(version: String) {
        leave(Intent(this, EditTextActivity::class.java).putExtra("item", item)
            .putExtra(SettingsContract.SONG_EDIT_VERSION, version))
    }

    private fun authorIntent(): Intent {
        val directory = library.file(item).parentFile
        val author = Item(
            name = preferences.getString(SettingsContract.CURRENT_AUTHOR, null) ?: directory?.name.orEmpty(),
            source = directory?.path.orEmpty(),
            type = "folder",
        )
        return Intent(this, ListSongActivity::class.java)
            .putExtra("item", author)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .apply {
                // A song imported through search may belong to a different artist.
                if (author.source == preferences.getString(SettingsContract.CURRENT_SOURCE, null)) {
                    addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            }
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.alert_dialog_delete_song_message_start) +
                item.name + getString(R.string.alert_dialog_delete_song_message_end))
            .setTitle(R.string.alert_dialog_delete_song_title)
            .setPositiveButton(R.string.yes) { _, _ ->
                lifecycleScope.launch {
                    try {
                        val authorRemoved = library.delete(item)
                        leave(if (authorRemoved) artistsIntent() else authorIntent())
                    } catch (error: IOException) {
                        Log.e(TAG, "Can't delete song", error)
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun leave(intent: Intent) {
        stopPlayback()
        startActivity(intent)
    }

    private fun stopPlayback() {
        if (::autoScroll.isInitialized) autoScroll.stop()
        if (::playback.isInitialized) playback.pause()
    }

    private companion object {
        val TAG: String = TextSongActivity::class.java.simpleName
    }
}
