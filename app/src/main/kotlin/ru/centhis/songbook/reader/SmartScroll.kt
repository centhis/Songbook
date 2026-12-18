package ru.centhis.songbook.reader

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import ru.centhis.songbook.R
import ru.centhis.songbook.databinding.ActivityTextSongBinding
import ru.centhis.songbook.speech.SongRecognizer
import ru.centhis.songbook.speech.SpeechLanguage
import ru.centhis.songbook.speech.SpeechModels

internal class SmartScroll(
    private val activity: AppCompatActivity,
    binding: ActivityTextSongBinding,
    private val timedScroll: SongAutoScroll,
) {
    private val button = binding.smartScrollBtn
    private val highlight = LyricHighlight(binding.textScrollView, binding.textSongLayout)
    private var words = emptyList<LyricWord>()
    private var session: Job? = null
    private var pending: SpeechLanguage? = null
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requested = pending
        pending = null
        if (!granted) message(R.string.smart_permission)
        else if (requested != null) start(requested)
    }

    init {
        button.setOnClickListener {
            if (session != null) stop() else requestStart()
        }
    }

    fun bind(lines: List<String>, rows: List<SongRow>) {
        words = songLyrics(lines)
        highlight.bind(rows)
        button.isEnabled = words.isNotEmpty()
    }

    private fun requestStart() {
        val language = SpeechLanguage.selected(activity)
            ?: when (detectLanguage(words.map { it.text })) {
                LyricLanguage.RU -> SpeechLanguage.RU
                LyricLanguage.EN -> SpeechLanguage.EN
                LyricLanguage.FR -> SpeechLanguage.FR
            }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            start(language)
        } else {
            pending = language
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun start(language: SpeechLanguage) {
        if (words.isEmpty() || session != null) return
        timedScroll.stop()
        val line = highlight.firstVisibleLine()
        val start = words.indexOfFirst { it.line >= line }.coerceAtLeast(0)
        val lyrics = words.map { it.text }
        setActive(true)
        val loading = message(R.string.smart_loading)
        session = activity.lifecycleScope.launch {
            try {
                val directory = SpeechModels.prepare(activity.applicationContext, language)
                val tracker = withContext(Dispatchers.Default) { LyricsTracker(lyrics, start) }
                val pace = LyricTempo(words)
                val projection = launch {
                    var previous: Double? = null
                    while (isActive) {
                        delay(40)
                        val estimate = pace.projected(SystemClock.elapsedRealtime())
                        if (estimate != null && estimate != previous) highlight.preview(words, estimate)
                        previous = estimate
                    }
                }
                try {
                    SongRecognizer().listen(directory, tracker, loading::cancel) { index ->
                        words.getOrNull(index)?.let { word ->
                            pace.matched(index, SystemClock.elapsedRealtime())
                            highlight.show(word)
                        }
                    }
                } finally {
                    projection.cancel()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed(error)
            } catch (error: LinkageError) {
                failed(error)
            } finally {
                loading.cancel()
                if (session === coroutineContext[Job]) stop()
            }
        }
    }

    private fun failed(error: Throwable) {
        Log.w("SmartScroll", "Speech recognition failed", error)
        message(R.string.smart_error)
    }

    fun stop() {
        session?.cancel()
        session = null
        highlight.clear()
        setActive(false)
    }

    private fun setActive(active: Boolean) = with(button) {
        isActivated = active
        contentDescription = activity.getString(if (active) R.string.smart_stop else R.string.smart_start)
        tooltipText = contentDescription
        setBackgroundResource(if (active) R.drawable.sb_button else R.drawable.sb_stepper)
        imageTintList = AppCompatResources.getColorStateList(
            context, if (active) R.color.reader_play_tint else R.color.reader_control_tint,
        )
    }

    private fun message(id: Int) = Toast.makeText(activity, id, Toast.LENGTH_SHORT).also { it.show() }
}
