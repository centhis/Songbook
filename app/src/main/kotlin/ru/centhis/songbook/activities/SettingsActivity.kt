package ru.centhis.songbook.activities

import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import android.view.MenuItem
import android.view.animation.AnimationUtils
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.dropbox.core.DbxException
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.databinding.ActivitySettingsBinding
import ru.centhis.songbook.dropbox.DbxUtil
import ru.centhis.songbook.dropbox.DropboxActivity
import ru.centhis.songbook.dropbox.DropboxClientFactory
import java.io.IOException

class SettingsActivity : DropboxActivity() {
    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        prefs = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)

        binding.dbxButton.setOnClickListener {
            when (binding.dbxButton.text) {
                getString(R.string.dbx_button_login) ->
                    startOAuth2Authentication(this, getString(R.string.APP_KEY), null)
                getString(R.string.dbx_button_sync) -> syncFiles()
            }
        }
        bindSongFontSize()
        bindScrollCountdown()

        binding.defaultShowChordSwitch.isChecked = prefs.getBoolean(SettingsContract.SHOW_CHORDS, false)
        binding.defaultShowChordSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(SettingsContract.SHOW_CHORDS, isChecked).apply()
        }
        binding.settingsPathTV.text = filesDir.toString()
        binding.settingsClearCacheBtn.setOnClickListener {
            lifecycleScope.launch {
                try {
                    SongLibrary(filesDir).clearCache()
                    Toast.makeText(this@SettingsActivity, "Cache cleared", Toast.LENGTH_LONG).show()
                } catch (error: IOException) {
                    Log.e(MainActivity::class.java.name, "clearCache: ", error)
                    Toast.makeText(this@SettingsActivity, "Something wrong", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun bindSongFontSize() {
        val fontSize = prefs.getInt(SettingsContract.FS_SONG, 0)
        if (fontSize == 0) {
            prefs.edit().putInt(SettingsContract.FS_SONG, binding.fsSongTV.text.toString().toInt()).apply()
        } else {
            binding.fsSongTV.text = formatSongFontSize(fontSize)
        }
        binding.fsSongUpBtn.setOnClickListener {
            val value = binding.fsSongTV.text.toString().toInt() + 1
            saveSongFontSize(value.coerceAtMost(SettingsContract.FS_SONG_MAX))
        }
        binding.fsSongDownBtn.setOnClickListener {
            val value = binding.fsSongTV.text.toString().toInt() - 1
            saveSongFontSize(value.coerceAtLeast(SettingsContract.FS_SONG_MIN))
        }
    }

    private fun saveSongFontSize(value: Int) {
        binding.fsSongTV.text = formatSongFontSize(value)
        prefs.edit().putInt(SettingsContract.FS_SONG, value).apply()
    }

    private fun formatSongFontSize(value: Int): String = if (value > 9) value.toString() else "0$value"

    private fun bindScrollCountdown() {
        var countdown = prefs.getInt(SettingsContract.SCROLL_COUNTDOWN, SettingsContract.DEFAULT_SCROLL_COUNTDOWN)
        binding.defaultScrollCountDownTV.text = countdown.toString()

        binding.defaultScrollCountDownDownBtn.setOnClickListener {
            countdown = (countdown - 1).coerceAtLeast(SettingsContract.SCROLL_COUNTDOWN_MIN)
            saveScrollCountdown(countdown)
        }
        binding.defaultScrollCountDownUpBtn.setOnClickListener {
            countdown = (countdown + 1).coerceAtMost(SettingsContract.SCROLL_COUNTDOWN_MAX)
            saveScrollCountdown(countdown)
        }
    }

    private fun saveScrollCountdown(value: Int) {
        binding.defaultScrollCountDownTV.text = value.toString()
        prefs.edit().putInt(SettingsContract.SCROLL_COUNTDOWN, value).apply()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != android.R.id.home) return super.onOptionsItemSelected(item)
        finish()
        return true
    }

    override fun onResume() {
        super.onResume()
        if (hasToken()) {
            binding.dbxButton.setText(R.string.dbx_button_sync)
            binding.dbxTextView.setText(R.string.loading)
            binding.dbxTextView.startAnimation(AnimationUtils.loadAnimation(this, R.anim.alpha))
        } else {
            binding.dbxButton.setText(R.string.dbx_button_login)
        }
    }

    override fun loadData() {
        val client = DropboxClientFactory.getClient()
        lifecycleScope.launch {
            try {
                val account = DbxUtil.getCurrentAccount(client)
                binding.dbxTextView.clearAnimation()
                binding.dbxTextView.text = account.name.displayName
            } catch (error: DbxException) {
                Log.e(javaClass.name, "Failed to get account details. ", error)
            }
        }
    }

    private fun syncFiles() {
        lifecycleScope.launch {
            val dialog = showLoadingDialog()
            try {
                DbxUtil.syncFiles(this@SettingsActivity, prefs).await()
            } finally {
                dialog.dismiss()
            }
        }
    }
}
