// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.activities

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.IOException
import java.text.NumberFormat
import kotlinx.coroutines.launch
import ru.centhis.songbook.BuildConfig
import ru.centhis.songbook.R
import ru.centhis.songbook.data.SongLibrary
import ru.centhis.songbook.databinding.DialogAboutBinding

class AboutDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val binding = DialogAboutBinding.inflate(layoutInflater)
        binding.version.text = getString(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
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

    private companion object {
        const val REPOSITORY = "https://github.com/centhis/Songbook"
    }
}
