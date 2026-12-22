// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import kotlin.math.exp
import ru.centhis.songbook.reader.ScrollConfig as C

enum class Sound { SINGING, INSTRUMENT, NOISE }
data class Classification(val sound: Sound, val confidence: Double)
enum class Motion { WAITING, MOVING, SLOWING, PAUSED, RECOVERING }

data class PerformanceFrame(
    val time: Long,
    val voice: Classification,
    val state: Motion,
    val predicted: Double,
    val position: Int?,
    val match: LyricMatch?,
    val window: IntRange,
    val msPerSyllable: Double,
    val gain: Double,
)

/** Audio-thread state. Both live input and replay use the end sample of the
 * current block as their clock. Neither decoding time nor UI stalls enter it. */
class LyricTempo(val score: PerformanceScore, start: Int) {
    private val decoder = PerformancePosition(score)
    private val search = RecognitionWindow(score.words.lastIndex, start)
    val window get() = search.range
    private var voice = Classification(Sound.NOISE, 0.0)
    private var lastTime = 0L
    private var lastVoice: Long? = null
    private var activeMs = 0L
    private var lastMatchMs = 0L
    private var lastIndex: Int? = null
    private val anchors = ArrayDeque<Pair<Int, Long>>()
    private var measured = false
    private var tempo = C.initialMsPerSyllable
    private var cursor = score.starts[start].toDouble()
    private var confirmed = 0
    private var singing = false
    private val onset = arrayOfNulls<Hypothesis>(C.streams)
    private val receivedAt = LongArray(C.streams)
    private var previousGain = 0.0

    fun step(time: Long, classification: Classification?, observations: List<Hypothesis?>): PerformanceFrame {
        require(time >= lastTime)
        val dt = time - lastTime
        lastTime = time
        val wasSinging = singing
        if (classification != null) {
            voice = classification
            confirmed = if (voice.sound == Sound.SINGING) confirmed + 1 else 0
            singing = confirmed >= C.consecutiveVoice
            if (singing) lastVoice = time
        }
        val gap = lastVoice?.let { time - it } ?: C.pauseMs
        val gain = ((C.pauseMs - gap).toDouble() / (C.pauseMs - C.coastMs)).coerceIn(0.0, 1.0)
        if (gap >= C.pauseMs && previousGain > 0.0) {
            decoder.reset()
            anchors.clear()
        }
        // Coasting is visual only. A breath excluded from the measured tempo
        // must not also advance the estimate of how many syllables were sung.
        if (wasSinging && singing) {
            activeMs += dt
            cursor = minOf(score.starts.last().toDouble(), cursor + dt / tempo)
        }
        previousGain = gain
        val match = matchVoice(observations)
        if (match != null) {
            lastIndex = match.index
            if (match.confirmed || !search.recovering) lastMatchMs = activeMs
            if (match.confirmed) cursor = score.starts[match.index].toDouble()
            if (!measured || match.confirmed) measureTempo(match)
        }
        val predicted = score.position(cursor)
        search.update(predicted.toInt(), activeMs - lastMatchMs)
        val state = when {
            lastVoice == null -> Motion.WAITING
            gap >= C.pauseMs -> Motion.PAUSED
            gap >= C.coastMs -> Motion.SLOWING
            search.recovering -> Motion.RECOVERING
            !measured -> Motion.WAITING
            else -> Motion.MOVING
        }
        return PerformanceFrame(time, voice, state, predicted, lastIndex, match, window,
            if (measured) tempo else 0.0, gain)
    }

    private fun matchVoice(observations: List<Hypothesis?>): LyricMatch? {
        // An initial partial can precede the trailing acoustic window. Vosk
        // won't send it again until it changes. Never reuse instrumental input.
        val starting = lastVoice == null && voice.sound == Sound.NOISE
        if (confirmed == 0 && !starting) {
            onset.fill(null)
            return null
        }
        observations.forEachIndexed { channel, result ->
            if (result != null) {
                onset[channel] = result.takeUnless { starting && it.final }
                receivedAt[channel] = lastTime
            }
        }
        if (!singing) return null
        for (i in onset.indices) {
            if (lastTime - receivedAt[i] > C.firstPartialMs) onset[i] = null
        }
        val readings = onset.filterNotNull()
        onset.fill(null)
        return decoder.step(readings, window, score.position(cursor), activeMs, tempo)
    }

    private fun measureTempo(match: LyricMatch) {
        val point = score.starts[match.index]
        val previous = anchors.lastOrNull()
        if (previous != null && point <= previous.first) return
        anchors += point to activeMs
        if (anchors.size > C.history) anchors.removeFirst()
        if (anchors.size <= C.minObservations) return
        // Median slope across separated anchors resists bursts of partials.
        // activeMs contains only confirmed vocal time, even across short gaps.
        val slopes = mutableListOf<Double>()
        for (i in anchors.indices) {
            val (a, start) = anchors[i]
            for (j in i + 1 until anchors.size) {
                val (b, end) = anchors[j]
                if (end - start < C.tempoSpanMs) continue
                val sample = (end - start).toDouble() / (b - a)
                if (sample in C.minMsPerSyllable..C.maxMsPerSyllable) slopes += sample
            }
        }
        if (slopes.isEmpty()) return
        slopes.sort()
        val median = (slopes[(slopes.size - 1) / 2] + slopes[slopes.size / 2]) / 2
        tempo = if (!measured) median else median.coerceIn(tempo * (1 - C.maxTempoStep), tempo * (1 + C.maxTempoStep))
        measured = true
    }
}

/** UI-thread motor. Only positive distance is emitted, including after a manual scroll. */
class ScrollMotor {
    var speed = 0.0
        private set
    private val edges = EdgeTracker()
    private var cruise = 0.0
    private var previous: Long? = null
    private var fraction = 0.0

    fun advance(now: Long, frame: PerformanceFrame, layout: ScoreLayout, score: PerformanceScore,
                scroll: Int, height: Int): Int {
        val dt = (now - (previous ?: now)).coerceIn(0, C.maxFrameMs)
        previous = now
        val edge = edges.update(frame, layout, scroll, height)
        if (frame.gain <= 0 || frame.msPerSyllable == 0.0) {
            speed = 0.0
            cruise = 0.0
            return 0
        }
        if (frame.voice.sound == Sound.SINGING && frame.state != Motion.SLOWING) {
            val reference = if (edge != null) frame.position?.toDouble() ?: frame.predicted else frame.predicted
            val target = layout.target(score, reference, frame.msPerSyllable, scroll, height, edge?.factor)
            val smoothing = if (edge == null) C.smoothingMs else C.edgeSmoothingMs
            val step = maxOf(cruise, target) * dt / smoothing
            cruise += (target - cruise) * (1 - exp(-dt / smoothing))
            speed = minOf(cruise, speed + step)
        } else {
            speed = minOf(speed, cruise * frame.gain)
        }
        fraction += speed * dt / 1000.0
        val step = fraction.toInt()
        fraction -= step
        return step
    }
}
