// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

/** All performance tuning, in audio milliseconds unless otherwise indicated. */
object ScrollConfig {
    const val sampleRate = 16_000
    const val blockMs = 100L
    const val analysisMs = 200L
    const val streams = 3
    const val staggerMs = 600L
    const val behind = 20
    const val ahead = 60
    const val shift = 20
    const val expand = 2
    const val lostMs = 10_000L
    const val maxPhrase = 6
    const val contractionPhrase = 3
    const val beam = 3
    const val nearWords = 3
    const val relocationRun = 3
    const val anchorRun = 2
    const val pathMemoryMs = 3500L

    const val jumpCost = 0.55
    const val predictionCost = 0.32
    const val maxPenaltyWords = 12
    const val exactReward = 4.0
    const val fuzzyReward = 1.5
    const val continuationReward = 2.0
    const val finalReward = 0.4
    const val agreementReward = 0.6
    const val minFuzzyLength = 5
    const val initialMsPerSyllable = 320.0
    const val minMsPerSyllable = 90.0
    const val maxMsPerSyllable = 1400.0
    const val minObservations = 2
    const val history = 12
    const val tempoSpanMs = 1400L
    const val minimumAnchorAgeMs = 700L
    const val fastestTempoRatio = 0.5
    const val micBufferBlocks = 10
    const val micPollMs = 20L
    const val startupBufferMs = 5000L
    const val firstPartialMs = 800L
    const val maxTempoStep = 0.10
    const val lookaheadRows = 4
    const val maxCorrection = 0.30
    const val edgeRows = 2
    const val edgeWords = 3
    const val edgeCorrection = 0.65
    const val edgeHoldMs = 4000L
    const val edgeSmoothingMs = 500.0
    const val smoothingMs = 1000.0
    const val maxFrameMs = 50L
    const val coastMs = 1000L
    const val pauseMs = 2000L
    const val clearMs = 2000L
    const val voiceThreshold = 0.55
    const val sustainThreshold = 0.425
    const val retryMaxInstrument = 0.20
    const val retryRms = 0.006
    const val consecutiveVoice = 2
    const val bassHz = 220
    const val fftSize = 1024
    const val fftOverlap = 4
    const val spectralRadius = 9
    const val spectralRate = 0.15
    const val attenuation = 0.8
    const val minGain = 0.06
    const val speedNumerator = 23
    const val speedDenominator = 20
}
