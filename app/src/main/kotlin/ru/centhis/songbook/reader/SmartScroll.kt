package ru.centhis.songbook.reader

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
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
    @Volatile private var visible = IntRange.EMPTY
    @Volatile private var expectedWord: Double? = null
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
        highlight.bind(rows, words)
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
                visible = highlight.visibleWords()
                val tracker = withContext(Dispatchers.Default) { LyricsTracker(lyrics, visible.first, visible) }
                val pace = LyricTempo()
                expectedWord = null
                var markedAt = 0L
                val projection = launch {
                    var fraction = 0.0
                    while (isActive) {
                        awaitFrame()
                        visible = highlight.visibleWords()
                        val now = SystemClock.elapsedRealtime()
                        expectedWord = pace.expectedWord(now)
                        if (!pace.active(now)) {
                            if (markedAt != 0L && now - markedAt >= 1500) {
                                highlight.clear()
                                markedAt = 0L
                            }
                            continue
                        }
                        val spacing = layout.height.toDouble() / lyrics.size
                        fraction += pace.advance(now, spacing, scroll.height, highlight.markedRowTop)
                        val step = fraction.toInt()
                        if (step > 0) {
                            scroll.scrollBy(0, step)
                            fraction -= step
                        }
                    }
                }
                try {
                    withContext(Dispatchers.IO) {
                        recordings?.openRecording(language.name).use { recording ->
                            SongRecognizer(activity.assets).listen(
                                directory, tracker, { visible }, { expectedWord },
                                onReady = {
                                    loading.cancel()
                                    if (recording != null) indicator.visibility = View.VISIBLE
                                },
                                onSamples = recording?.let { output ->
                                    { samples, evidence, supported, match ->
                                        val metrics = withContext(Dispatchers.Main.immediate) {
                                            val now = SystemClock.elapsedRealtime()
                                            val position = match?.takeIf { it in visible }
                                            ScrollMetrics(
                                                now, evidence, supported, position, position?.let(highlight::offsetFromCenter),
                                                highlight.markedRowTop, scroll.scrollY, scroll.height, layout.height.toDouble() / lyrics.size,
                                                visible, expectedWord, pace.speed, pace.active(now), pace.braking,
                                            )
                                        }
                                        output.append(samples, metrics)
                                    }
                                },
                                onVoice = { confirmed ->
                                    val now = SystemClock.elapsedRealtime()
                                    if (confirmed) pace.voice(now) else pace.possibleVoice(now)
                                },
                            ) { index ->
                                val now = SystemClock.elapsedRealtime()
                                if (index in highlight.visibleWords()) {
                                    val offset = highlight.offsetFromCenter(index) ?: return@listen
                                    pace.matched(index, now, offset)
                                    markedAt = now
                                    highlight.show(words[index])
                                }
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
        indicator.visibility = View.GONE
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
