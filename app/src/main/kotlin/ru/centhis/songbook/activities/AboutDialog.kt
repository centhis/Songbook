// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.IOException
import java.text.NumberFormat
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ru.centhis.songbook.BuildConfig
import ru.centhis.songbook.R
import ru.centhis.songbook.SongbookApplication
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.databinding.DialogAboutBinding
import ru.centhis.songbook.update.CheckStatus
import ru.centhis.songbook.update.DownloadState
import ru.centhis.songbook.update.REPOSITORY
import ru.centhis.songbook.update.Release
import ru.centhis.songbook.update.UpdateCheck
import ru.centhis.songbook.update.UpdateDownload
import ru.centhis.songbook.update.installIntent

class AboutDialog : DialogFragment() {
    private val download by lazy { ViewModelProvider(this)[UpdateDownload::class.java] }
    private val app get() = requireActivity().application as SongbookApplication
    private val update get() = app.updates.state
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (requireContext().packageManager.canRequestPackageInstalls()) {
            update.value.release?.let(download::start)
        } else {
            download.fail(R.string.update_permission)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val binding = DialogAboutBinding.inflate(layoutInflater)
        binding.version.text = getString(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        binding.bindUpdates()
        binding.close.setOnClickListener { dismiss() }
        binding.repository.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, REPOSITORY.toUri()))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, REPOSITORY, Toast.LENGTH_LONG).show()
            }
        }

        lifecycleScope.launch {
            try {
                val count = SongLibrary.from(context).songCount()
                binding.songCount.text = NumberFormat.getIntegerInstance().format(count)
            } catch (_: IOException) {
                binding.countLabel.setText(R.string.about_count_error)
                binding.songCount.isVisible = false
            }
        }
        return MaterialAlertDialogBuilder(context)
            .setBackground(AppCompatResources.getDrawable(context, R.drawable.sb_card))
            .setView(binding.root)
            .create()
    }

    private fun DialogAboutBinding.bindUpdates() {
        checkUpdates.isVisible = BuildConfig.BUILD_TYPE == "release"
        checkUpdates.setOnClickListener { app.refreshUpdates() }
        updateButton.setOnClickListener {
            val release = update.value.release ?: return@setOnClickListener
            if (BuildConfig.BUILD_TYPE != "release") return@setOnClickListener
            try {
                if (requireContext().packageManager.canRequestPackageInstalls()) {
                    download.start(release)
                } else {
                    permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        "package:${requireContext().packageName}".toUri()))
                }
            } catch (_: ActivityNotFoundException) {
                download.fail(R.string.update_permission)
            } catch (_: SecurityException) {
                download.fail(R.string.update_permission)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch { update.map { it.release }.distinctUntilChanged().collect { showRelease(it) } }
                launch { update.collect { showCheck(it) } }
                launch { download.state.collect { showDownload(it) } }
            }
        }
    }

    private fun DialogAboutBinding.showAvailability(status: CheckStatus, download: DownloadState) {
        val idle = status != CheckStatus.CHECKING && download !is DownloadState.Downloading
        checkUpdates.isEnabled = idle
        updateButton.isEnabled = idle
    }

    private fun DialogAboutBinding.showCheck(check: UpdateCheck) {
        showAvailability(check.status, download.state.value)
        val message = when (check.status) {
            CheckStatus.IDLE -> null
            CheckStatus.CHECKING -> R.string.update_checking
            CheckStatus.COMPLETE -> if (check.release == null) R.string.update_none else null
            CheckStatus.UNREACHABLE -> R.string.update_offline
            CheckStatus.FAILED -> R.string.update_check_failed
        }
        checkResult.isVisible = message != null
        if (message != null) checkResult.setText(message)
    }

    private fun DialogAboutBinding.showRelease(release: Release?) {
        updateCard.isVisible = release != null
        if (release == null) return
        updateTitle.text = getString(R.string.update_available, release.version)
        val notes = release.notes
        val excerpt = notes.take(240).lines().take(5).joinToString("\n")
        releaseNotes.isVisible = notes.isNotEmpty()
        expandNotes.isVisible = excerpt != notes
        releaseNotes.text = if (excerpt == notes) notes else excerpt.trimEnd() + "…"
        expandNotes.setOnClickListener {
            releaseNotes.text = notes
            expandNotes.isVisible = false
        }
    }

    private fun DialogAboutBinding.showDownload(state: DownloadState) {
        showAvailability(update.value.status, state)
        updateError.isVisible = state is DownloadState.Failed
        if (state is DownloadState.Failed) updateError.setText(state.message)
        updateButton.text = when {
            state !is DownloadState.Downloading -> getString(R.string.update_action)
            state.percent == 100 -> getString(R.string.update_verifying)
            else -> getString(R.string.update_progress, state.percent)
        }
        if (state is DownloadState.Ready && download.consume(state)) {
            try {
                startActivity(installIntent(requireContext(), state.file))
            } catch (_: ActivityNotFoundException) {
                download.fail(R.string.update_installer_error)
            } catch (_: SecurityException) {
                download.fail(R.string.update_permission)
            }
        }
    }
}
