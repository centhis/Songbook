// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.provider.DocumentsContract
import android.util.Log
import android.view.MenuItem
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.activities.SyncViewModel.DriveAction
import ru.centhis.songbook.activities.SyncViewModel.DropboxAccount
import ru.centhis.songbook.activities.SyncViewModel.Provider
import ru.centhis.songbook.activities.SyncViewModel.State
import ru.centhis.songbook.data.LibraryLocation
import ru.centhis.songbook.data.SettingsContract
import ru.centhis.songbook.data.defaultInstrument
import ru.centhis.songbook.databinding.ActivitySettingsBinding
import ru.centhis.songbook.drive.DriveAccount
import ru.centhis.songbook.dropbox.DropboxActivity
import ru.centhis.songbook.speech.SpeechLanguage
import ru.centhis.songbook.sync.Choice
import ru.centhis.songbook.sync.SyncProgress
import ru.centhis.songbook.sync.SyncStage
import ru.centhis.songbook.util.Instrument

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
    private val sync by viewModels<SyncViewModel>()
    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: SharedPreferences
    private var libraryAvailable = false
    private var currentConflict: SyncViewModel.FileConflict? = null
    private var conflictDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setSongbookContent(binding.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(!isTaskRoot)
        prefs = getSharedPreferences(SettingsContract.APP_NAME, MODE_PRIVATE)

        binding.dbxButton.setOnClickListener {
            if (!libraryAvailable || controlsBusy()) return@setOnClickListener
            if (hasToken()) {
                sync.startDropbox(this)
            } else {
                try {
                    startOAuth2Authentication(this, getString(R.string.APP_KEY), null)
                } catch (error: Exception) {
                    Log.w("CloudSync", "Dropbox login failed (${error.javaClass.simpleName})")
                    Toast.makeText(this, R.string.sync_dropbox_auth_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
        binding.driveButton.setOnClickListener {
            if (libraryAvailable && !controlsBusy()) sync.startDrive(this, DriveAction.SYNC)
        }
        binding.driveChooseAccount.setOnClickListener {
            if (!controlsBusy()) sync.startDrive(this, DriveAction.SELECT_ACCOUNT)
        }
        binding.dbxDisconnect.setOnClickListener {
            if (controlsBusy()) return@setOnClickListener
            forgetDropbox()
            sync.clearDropboxStatus()
            renderSync(sync.state.value)
        }
        bindTheme()
        bindSpeechSettings()
        bindDefaultInstrument()
        bindSongFontSize()
        bindScrollCountdown()

        binding.defaultShowChordSwitch.isChecked = prefs.getBoolean(SettingsContract.SHOW_CHORDS, true)
        binding.defaultShowChordSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(SettingsContract.SHOW_CHORDS, isChecked).apply()
        }
        val tree = LibraryLocation.selected(this)
        binding.chooseFolder.setText(if (tree == null) R.string.folder_action else R.string.folder_change)
        binding.settingsPathTV.text = tree?.let(LibraryLocation::label) ?: getString(R.string.folder_not_selected)
        renderSync(sync.state.value)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (hasToken()) sync.checkDropboxAccount()
                launch { sync.dropboxAccount.collect { renderSync(sync.state.value) } }
                libraryAvailable = false
                renderSync(sync.state.value)
                libraryAvailable = LibraryLocation.available(this@SettingsActivity)
                binding.folderHelp.isVisible = !libraryAvailable
                binding.folderPolicy.setText(when {
                    tree == null -> R.string.folder_first
                    libraryAvailable -> R.string.settings_folder_switch
                    else -> R.string.folder_retry
                })
                try {
                    sync.state.collect { state ->
                        renderSync(state)
                        if (state is State.DriveConsent) launchDriveConsent(state)
                        renderConflict(state as? State.Running)
                    }
                } finally {
                    renderConflict(null)
                }
            }
        }
        binding.chooseFolder.setOnClickListener {
            if (!controlsBusy()) {
                val initial = tree?.takeIf { libraryAvailable }?.let {
                    DocumentsContract.buildDocumentUriUsingTree(it, DocumentsContract.getTreeDocumentId(it))
                }
                chooseFolder.launch(initial)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                folder.selection.collect { request ->
                    if (request != null) awaitFolder(request)
                }
            }
        }
    }

    private val chooseFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && !controlsBusy()) {
            folder.select(this, uri)
            renderSync(sync.state.value)
        }
    }

    private val driveConsent = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val data = result.data
        if (data?.hasExtra(ActivityResultContracts.StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION) == true) {
            if (sync.state.value is State.AwaitingDriveConsent) {
                sync.driveAuthorizationFailed(IllegalStateException("Could not open Drive authorization"))
            }
        } else {
            sync.driveConsentResult(this, result.resultCode == RESULT_OK, data)
        }
    }

    private fun launchDriveConsent(consent: State.DriveConsent) {
        sync.launchDriveConsent(consent)
        try {
            driveConsent.launch(IntentSenderRequest.Builder(consent.intent).build())
        } catch (error: Exception) {
            sync.driveAuthorizationFailed(error)
        }
    }

    private fun controlsBusy(): Boolean = sync.state.value is State.Busy || folder.selection.value != null

    private fun renderSync(state: State) {
        val hasDropbox = hasToken()
        val account = sync.dropboxAccount.value
        val checking = account == DropboxAccount.Checking
        val busy = controlsBusy()
        binding.chooseFolder.isEnabled = !busy
        binding.dbxButton.isEnabled = libraryAvailable && !busy && !checking
        binding.driveButton.isEnabled = libraryAvailable && !busy
        val drive = DriveAccount.load(prefs)
        binding.driveAccount.isVisible = drive != null
        binding.driveAccount.text = drive?.let { getString(R.string.sync_account, it.email) }
        binding.driveChooseAccount.isEnabled = !busy
        binding.driveChooseAccount.setText(if (drive == null) R.string.drive_choose_account else R.string.drive_change_account)
        binding.dbxDisconnect.isEnabled = !busy && !checking
        binding.dbxDisconnect.isVisible = hasDropbox
        val dropboxAction = if (hasDropbox) R.string.sync_action else R.string.sync_dropbox_login
        binding.dbxButton.setText(dropboxAction)
        binding.dbxButton.contentDescription = if (dropboxAction == R.string.sync_action) {
            getString(R.string.sync_dropbox_action)
        } else {
            null
        }
        binding.dbxAccount.text = when (account) {
            DropboxAccount.Disconnected -> null
            DropboxAccount.Checking -> getString(R.string.sync_checking_account)
            DropboxAccount.Unavailable -> getString(R.string.sync_account_failed)
            is DropboxAccount.Connected -> getString(R.string.sync_account, account.email)
        }
        binding.dbxAccount.isVisible = hasDropbox && account != DropboxAccount.Disconnected

        val status = when (state) {
            State.Idle -> null
            State.AuthorizingDrive, is State.DriveConsent, is State.AwaitingDriveConsent ->
                Provider.DRIVE to getString(R.string.sync_authorizing)
            is State.Running -> state.provider to syncProgressText(state.progress)
            is State.Failed -> state.provider to listOfNotNull(
                state.progress?.let(::syncProgressText),
                getString(state.message),
            ).joinToString("\n")
            is State.Finished -> with(state.report) {
                val summary = getString(R.string.sync_report, uploaded, downloaded, deleted, skipped)
                val blockedFiles = blocked.takeIf { it.isNotEmpty() }?.let {
                    getString(R.string.sync_blocked_files, it.joinToString("\n"))
                }
                state.provider to listOfNotNull(summary, blockedFiles).joinToString("\n\n")
            }
        }
        binding.dbxStatus.text = status?.takeIf { it.first == Provider.DROPBOX }?.second
        binding.driveStatus.text = status?.takeIf { it.first == Provider.DRIVE }?.second
        binding.dbxStatus.isVisible = !binding.dbxStatus.text.isNullOrEmpty()
        binding.driveStatus.isVisible = !binding.driveStatus.text.isNullOrEmpty()

        val running = state as? State.Running
        renderSyncProgress(binding.dbxProgress, running?.takeIf { it.provider == Provider.DROPBOX }?.progress)
        renderSyncProgress(binding.driveProgress, running?.takeIf { it.provider == Provider.DRIVE }?.progress)
    }

    private fun syncProgressText(progress: SyncProgress): String {
        val stage = getString(when (progress.stage) {
            SyncStage.PREPARING -> R.string.sync_stage_preparing
            SyncStage.LOCAL_LIST -> R.string.sync_stage_local_list
            SyncStage.CLOUD_LIST -> R.string.sync_stage_cloud_list
            SyncStage.CHECK -> R.string.sync_stage_check
            SyncStage.UPLOAD -> R.string.sync_stage_upload
            SyncStage.DOWNLOAD -> R.string.sync_stage_download
            SyncStage.DELETE -> R.string.sync_stage_delete
            SyncStage.SAVING -> R.string.sync_stage_saving
        })
        val status = if (progress.total == 0) {
            getString(R.string.sync_progress_waiting, stage)
        } else {
            getString(R.string.sync_progress_count, stage, progress.completed, progress.total)
        }
        return listOfNotNull(status, progress.path).joinToString("\n")
    }

    private fun renderSyncProgress(indicator: LinearProgressIndicator, progress: SyncProgress?) {
        if (progress == null) {
            indicator.isVisible = false
            return
        }
        indicator.isIndeterminate = progress.total == 0
        if (!indicator.isIndeterminate) {
            indicator.max = progress.total
            indicator.setProgressCompat(progress.completed, false)
        }
        indicator.isVisible = true
    }

    private fun renderConflict(state: State.Running?) {
        val prompt = state?.prompt
        if (prompt === currentConflict) return
        conflictDialog?.dismiss()
        conflictDialog = null
        currentConflict = prompt
        if (state == null || prompt == null) return

        val conflict = prompt.conflict
        val provider = getString(state.provider.label)
        val details = getString(
            R.string.sync_conflict_details,
            conflict.path,
            versionLabel(conflict.localModified),
            provider,
            versionLabel(conflict.remoteModified),
        )
        val localAction = when {
            conflict.localModified == null -> getString(R.string.sync_delete_cloud)
            conflict.remoteModified == null -> getString(R.string.sync_restore_cloud)
            else -> getString(R.string.sync_keep_local)
        }
        val remoteAction = when {
            conflict.remoteModified == null -> getString(R.string.sync_delete_local)
            conflict.localModified == null -> getString(R.string.sync_restore_local)
            else -> getString(R.string.sync_keep_cloud)
        }
        val padding = (24 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, 0, padding, padding)
            addView(TextView(context).apply {
                text = details
                setTextAppearance(R.style.SettingsDetail)
                setPadding(0, padding / 2, 0, padding / 2)
            })
        }
        val local = localAction to Choice.LOCAL
        val remote = remoteAction to Choice.REMOTE
        val versions = if (conflict.localModified == null) listOf(remote, local) else listOf(local, remote)
        val options = versions + (getString(R.string.sync_skip) to Choice.SKIP)
        options.forEachIndexed { index, (label, choice) ->
            val button = if (index == 0) {
                MaterialButton(this).apply {
                    backgroundTintList = AppCompatResources.getColorStateList(context, R.color.settings_dropbox_background)
                    setTextColor(AppCompatResources.getColorStateList(context, R.color.settings_dropbox_text))
                }
            } else {
                MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
            }
            button.apply {
                text = label
                isAllCaps = false
                setOnClickListener {
                    conflictDialog?.dismiss()
                    prompt.choice.complete(choice)
                }
            }
            content.addView(button, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val scroll = ScrollView(this).apply { addView(content) }
        conflictDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.sync_conflict_title)
            .setView(scroll)
            .setOnCancelListener { prompt.choice.complete(Choice.SKIP) }
            .show()
    }

    private fun versionLabel(modified: Long?): String = when (modified) {
        null -> getString(R.string.sync_version_missing)
        0L -> getString(R.string.sync_version_unknown)
        else -> getString(
            R.string.sync_version_modified,
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(modified)),
        )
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
            renderSync(sync.state.value)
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

    private fun bindSpeechSettings() = with(binding.speechSettings) {
        val languages: List<SpeechLanguage?> = listOf(null) + SpeechLanguage.entries
        val labels = languages.map { it?.label ?: getString(R.string.speech_language_auto) }
        speechLanguage.text = labels[languages.indexOf(SpeechLanguage.selected(this@SettingsActivity))]
        speechLanguage.setOnClickListener {
            MaterialAlertDialogBuilder(this@SettingsActivity)
                .setTitle(R.string.speech_language_title)
                .setSingleChoiceItems(labels.toTypedArray(), languages.indexOf(SpeechLanguage.selected(this@SettingsActivity))) { dialog, index ->
                    SpeechLanguage.select(this@SettingsActivity, languages[index])
                    speechLanguage.text = labels[index]
                    dialog.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun bindDefaultInstrument() = with(binding.defaultInstrument) {
        check(if (prefs.defaultInstrument == Instrument.UKULELE) R.id.defaultUkulele else R.id.defaultGuitar)
        setOnCheckedChangeListener { _, checked ->
            prefs.defaultInstrument = when (checked) {
                R.id.defaultGuitar -> Instrument.GUITAR
                R.id.defaultUkulele -> Instrument.UKULELE
                else -> return@setOnCheckedChangeListener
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
}
