// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.data.Item
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.data.SongPreferences
import ru.centhis.songbook.databinding.ActivitySettingsSongBinding

class SettingsSongActivity : AppCompatActivity() {
    private lateinit var item: Item
    private lateinit var songPreferences: SongPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!requireLibrary()) return
        val binding = ActivitySettingsSongBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val selected = IntentCompat.getSerializableExtra(intent, "item", Item::class.java)
        if (selected == null) {
            finish()
            return
        }
        item = selected
        title = "${item.name} - ${getString(R.string.settings)}"
        lifecycleScope.launch {
            songPreferences = SongPreferences.load(SongLibrary.from(this@SettingsSongActivity).file(item))
            bindSettings(binding)
        }
    }

    private fun bindSettings(binding: ActivitySettingsSongBinding) {
        val preferences = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)

        val fontSize = songPreferences.getInt(SettingsContract.FS_SONG, 0).takeUnless { it == 0 }
            ?: preferences.getInt(SettingsContract.FS_SONG, 0)
        bindNumber(
            binding.fsSongTV, binding.fsSongDownBtn, binding.fsSongUpBtn, SettingsContract.FS_SONG,
            fontSize, SettingsContract.FS_SONG_MIN, SettingsContract.FS_SONG_MAX,
        ) { if (it > 9) it.toString() else "0$it" }
        bindNumber(
            binding.scrollSongTV, binding.scrollSongDownBtn, binding.scrollSongUpBtn,
            SettingsContract.SCROLL_SONG, songPreferences.getInt(SettingsContract.SCROLL_SONG, 0),
            SettingsContract.SCROLL_SONG_MIN, SettingsContract.SCROLL_SONG_MAX,
        )
        val countdown = songPreferences.getInt(SettingsContract.SCROLL_COUNTDOWN, 0).takeUnless { it == 0 }
            ?: preferences.getInt(SettingsContract.SCROLL_COUNTDOWN, SettingsContract.DEFAULT_SCROLL_COUNTDOWN)
        bindNumber(
            binding.scrollCountDownTV, binding.scrollCountDownDownBtn, binding.scrollCountDownUpBtn,
            SettingsContract.SCROLL_COUNTDOWN, countdown,
            SettingsContract.SCROLL_COUNTDOWN_MIN, SettingsContract.SCROLL_COUNTDOWN_MAX,
        )
        bindNumber(
            binding.toneTV, binding.toneDownBtn, binding.toneUpBtn,
            SettingsContract.TRANSPOND_SONG, songPreferences.getInt(SettingsContract.TRANSPOND_SONG, 0),
            SettingsContract.TRANSPOND_MIN, SettingsContract.TRANSPOND_MAX,
        )
        binding.showChordSwitch.isChecked = preferences.getBoolean(SettingsContract.SHOW_CHORDS, false)
        binding.showChordSwitch.setOnCheckedChangeListener { _, checked ->
            preferences.edit().putBoolean(SettingsContract.SHOW_CHORDS, checked).apply()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        startActivity(Intent(this, TextSongActivity::class.java).putExtra("item", this.item))
        return true
    }

    private fun bindNumber(
        label: TextView,
        down: ImageButton,
        up: ImageButton,
        key: String,
        initialValue: Int,
        minimum: Int,
        maximum: Int,
        format: (Int) -> String = Int::toString,
    ) {
        var value = initialValue
        label.text = format(value)

        fun update(next: Int) {
            value = next
            label.text = format(value)
            songPreferences.putInt(key, value)
        }

        down.setOnClickListener { update((value - 1).coerceAtLeast(minimum)) }
        up.setOnClickListener { update((value + 1).coerceAtMost(maximum)) }
    }
}
