package ru.centhis.songbook.activities

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import android.view.MenuItem
import android.view.animation.AnimationUtils
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dropbox.core.DbxException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.data.LibraryLocation
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.databinding.ActivitySettingsBinding
import ru.centhis.songbook.dropbox.DbxUtil
import ru.centhis.songbook.dropbox.DropboxActivity
import ru.centhis.songbook.dropbox.DropboxClientFactory

internal fun AppCompatActivity.openFolderSettings() {
    if (isFinishing) return
    startActivity(Intent(this, SettingsActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    finish()
}

internal fun AppCompatActivity.requireLibrary(): Boolean {
    if (LibraryLocation.selected(this) == null) {
        openFolderSettings()
        return false
    }
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (!LibraryLocation.available(this@requireLibrary)) openFolderSettings()
        }
    }
    return true
}

class SettingsActivity : DropboxActivity() {
    private val folder by viewModels<FolderViewModel>()
    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(!isTaskRoot)
        prefs = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)

        binding.dbxButton.setOnClickListener {
            if (hasToken()) syncFiles()
            else startOAuth2Authentication(this, getString(R.string.APP_KEY), null)
        }
        bindTheme()
        bindSongFontSize()
        bindScrollCountdown()

        binding.defaultShowChordSwitch.isChecked = prefs.getBoolean(SettingsContract.SHOW_CHORDS, false)
        binding.defaultShowChordSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(SettingsContract.SHOW_CHORDS, isChecked).apply()
        }
        val tree = LibraryLocation.selected(this)
        binding.settingsPathTV.text = tree?.let(LibraryLocation::label) ?: getString(R.string.folder_not_selected)
        binding.dbxButton.isEnabled = false
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                binding.dbxButton.isEnabled = false
                val available = LibraryLocation.available(this@SettingsActivity)
                binding.dbxButton.isEnabled = available
                binding.folderHelp.isVisible = !available
                binding.folderPolicy.setText(when {
                    tree == null -> R.string.folder_first
                    available -> R.string.settings_folder_switch
                    else -> R.string.folder_retry
                })
            }
        }
        binding.chooseFolder.setOnClickListener { chooseFolder.launch(tree) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                folder.selection.collect { request ->
                    if (request != null) awaitFolder(request)
                }
            }
        }
    }

    private val chooseFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) folder.select(this, uri)
    }

    private suspend fun awaitFolder(request: kotlinx.coroutines.Deferred<Unit>) {
        val dialog = showLoadingDialog()
        try {
            request.await()
            folder.consumed()
            Toast.makeText(this@SettingsActivity, R.string.folder_ok, Toast.LENGTH_SHORT).show()
            startActivity(Intent(this@SettingsActivity, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            folder.consumed()
            Log.e("Library", "Cannot open folder", error)
            AlertDialog.Builder(this@SettingsActivity).setMessage(R.string.folder_failed)
                .setPositiveButton(android.R.string.ok, null).show()
        } finally {
            dialog.dismiss()
        }
    }

    private fun bindTheme() = with(binding.themePicker) {
        mode.check(when (AppCompatDelegate.getDefaultNightMode()) {
            AppCompatDelegate.MODE_NIGHT_NO -> R.id.lightTheme
            AppCompatDelegate.MODE_NIGHT_YES -> R.id.darkTheme
            else -> R.id.systemTheme
        })
        mode.setOnCheckedChangeListener { _, checked ->
            val selected = when (checked) {
                R.id.lightTheme -> AppCompatDelegate.MODE_NIGHT_NO
                R.id.darkTheme -> AppCompatDelegate.MODE_NIGHT_YES
                R.id.systemTheme -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                else -> return@setOnCheckedChangeListener
            }
            prefs.edit().putInt(SettingsContract.THEME_MODE, selected).apply()
            AppCompatDelegate.setDefaultNightMode(selected)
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
            binding.dbxButton.setText(R.string.settings_dropbox_sync)
            binding.dbxTextView.setText(R.string.loading)
            binding.dbxTextView.startAnimation(AnimationUtils.loadAnimation(this, R.anim.alpha))
        } else {
            binding.dbxButton.setText(R.string.settings_dropbox_login)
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
                if (!LibraryLocation.available(this@SettingsActivity)) {
                    binding.dbxButton.isEnabled = false
                    binding.folderPolicy.setText(R.string.folder_retry)
                    return@launch
                }
                DbxUtil.syncFiles(this@SettingsActivity, prefs).await()
            } catch (error: IOException) {
                Toast.makeText(this@SettingsActivity, R.string.folder_error, Toast.LENGTH_LONG).show()
            } finally {
                dialog.dismiss()
            }
        }
    }
}
