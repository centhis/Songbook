package ru.centhis.songbook.reader

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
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
    private val recordings = activity.application as? ScrollRecordings
    private val indicator = binding.recordingIndicator
    private val scroll = binding.textScrollView
    private val layout = binding.textSongLayout
    private val panel = recordings?.panel(binding.diagnosticFooter)
    private var geometry: ScoreLayout? = null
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
        if (panel != null) indicator.visibility = View.INVISIBLE
        layout.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> geometry = null }
        button.setOnClickListener {
            if (session != null) stop() else requestStart()
        }
    }

    fun bind(lines: List<String>, rows: List<SongRow>) {
        words = songLyrics(lines)
        highlight.bind(rows, words)
        geometry = null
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
        val lyrics = words.map { it.text }
        setActive(true)
        val loading = message(R.string.smart_loading)
        session = activity.lifecycleScope.launch {
            try {
                val directory = SpeechModels.prepare(activity.applicationContext, language)
                val score = PerformanceScore(lyrics, LyricLanguage.valueOf(language.name))
                val tempo = LyricTempo(score, highlight.visibleWords().first.coerceIn(lyrics.indices))
                val motor = ScrollMotor()
                var current: PerformanceFrame? = null
                var markedAt: Long? = null
                val projection = launch {
                    while (isActive) {
                        val now = awaitFrame() / 1_000_000L
                        val frame = current ?: continue
                        val positions = geometry ?: highlight.geometry().also { geometry = it }
                        val step = motor.advance(now, frame, positions, score, scroll.scrollY, scroll.height)
                        if (step > 0) scroll.scrollBy(0, step)
                    }
                }
                try {
                    withContext(Dispatchers.IO) {
                        recordings?.openRecording(language.name).use { recording ->
                            SongRecognizer(activity.assets).listen(directory, tempo, onReady = {
                                loading.cancel()
                                if (recording != null) indicator.visibility = View.VISIBLE
                            }) { samples, result ->
                                val frame = result.frame
                                val metrics = withContext(Dispatchers.Main.immediate) {
                                    current = frame
                                    val match = frame.match
                                    if (match != null) {
                                        markedAt = frame.time
                                        highlight.show(words[match.index])
                                    } else if (markedAt?.let { frame.time - it > ScrollConfig.clearMs } == true) {
                                        highlight.clear()
                                        markedAt = null
                                    }
                                    panel?.update(result, motor.speed)
                                    if (recording != null) ScrollMetrics(frame, scroll.scrollY, scroll.height, motor.speed)
                                    else null
                                }
                                if (metrics != null) recording?.append(samples, metrics)
                            }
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
        indicator.visibility = if (panel != null) View.INVISIBLE else View.GONE
        panel?.clear()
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
