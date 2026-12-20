// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.util

/** Open strings in diagram order. The re-entrant G is higher than the ukulele's C. */
enum class Instrument(internal val tuning: List<Int>) {
    GUITAR(listOf(40, 45, 50, 55, 59, 64)),
    UKULELE(listOf(67, 60, 64, 69)),
}

data class Fingering(val frets: List<Int>) {
    val id = frets.joinToString(",")
    val firstFret = if (frets.max() <= 4) 1 else frets.filter { it > 0 }.min()
    private val stopped = frets.count { it > 0 }
    val barres = buildList<IntRange> {
        var needed = stopped
        for (start in frets.indices) {
            val fret = frets[start]
            if (fret <= 0 || any { start in it && frets[it.first] == fret }) continue
            var end = start
            for (i in start + 1..frets.lastIndex) {
                if (frets[i] < fret) break
                if (frets[i] == fret) end = i
            }
            // Neighbouring dots need not imply a barre (e.g. open Am).
            if (end > start && (needed > 4 || end - start >= 2)) {
                add(start..end)
                needed -= (start + 1..end).count { frets[it] == fret }
            }
        }
    }
    internal val fingers = stopped - barres.sumOf { range ->
        range.count { frets[it] == frets[range.first] } - 1
    }
}

object Fingerings {
    // Conventional first choices. The same pitch and reach checks apply to every candidate.
    private val guitar = mapOf(
        "C" to "x32010", "D" to "xx0232", "E" to "022100", "F" to "133211",
        "G" to "320003", "A" to "x02220", "B" to "x24442", "A#" to "x13331",
        "Am" to "x02210", "Em" to "022000", "Dm" to "xx0231", "Bm" to "x24432",
        "Cm" to "x35543", "Fm" to "133111", "Gm" to "355333", "F#m" to "244222",
        "D7" to "xx0212", "A7" to "x02020", "G7" to "320001", "E7" to "020100",
        "B7" to "x21202", "C7" to "x32310", "Am7" to "x02010",
    )
    private val ukulele = mapOf(
        "C" to "0003", "D" to "2220", "E" to "4442", "F" to "2010", "G" to "0232",
        "A" to "2100", "B" to "4322", "A#" to "3211", "Am" to "2000", "Dm" to "2210",
        "Em" to "0432", "Gm" to "0231", "Bm" to "4222", "Fm" to "1013", "Cm" to "0333",
        "G7" to "0212", "C7" to "0001", "A7" to "0100", "E7" to "1202",
    )

    fun forChord(chord: Chord, instrument: Instrument): List<Fingering> {
        val tuning = instrument.tuning
        val names = if (instrument == Instrument.GUITAR) guitar else ukulele
        val suffix = listOf("", "m", "7", "m7").find { ChordNotation.intervals[it] == chord.intervals }
        val preferred = suffix?.let { names[PitchSpelling.write(chord.root, false) + it] }
            ?.map { it.digitToIntOrNull() ?: -1 }
        val pitches = chord.intervals.map { (chord.root + it) % 12 }.toMutableSet()
        chord.bass?.let(pitches::add)
        val required = pitches.toMutableSet()
        // Omit the perfect fifth, then the ninth, only for extended chords too large for the instrument.
        for (interval in listOf(7, 2)) {
            val pitch = (chord.root + interval) % 12
            if (required.size > tuning.size && pitch != chord.bass && interval != chord.intervals.last()) {
                required.remove(pitch)
            }
        }
        val frets = IntArray(tuning.size)
        val candidates = mutableMapOf<Fingering, Int>()
        fun accept() {
            val notes = tuning.indices.filter { frets[it] >= 0 }.map { tuning[it] + frets[it] }
            if (notes.size < required.size || notes.size < 2) return
            val bass = notes.min() % 12
            if (chord.bass != null && bass != chord.bass) return
            if (!notes.map { it % 12 }.containsAll(required)) return
            val shape = Fingering(frets.toList())
            if (shape.fingers > 4) return
            val conventional = preferred == shape.frets
            val position = frets.filter { it > 0 }.minOrNull() ?: 1
            val distance = chord.position?.let { kotlin.math.abs(position - it) } ?: 0
            val stretch = (frets.max() - position).coerceAtLeast(0)
            candidates[shape] = distance * 1000 + (if (conventional) -100 else 0) +
                (if (bass != chord.root && instrument == Instrument.GUITAR) 24 else 0) +
                stretch * stretch * 2 + position * 3 + shape.fingers * 3 + shape.barres.size * 2 + (tuning.size - notes.size) * 6
        }

        // Enumerate a four-fret reach with no muted strings inside the sounding group.
        for (start in 1..12) {
            val choices = tuning.map { open ->
                (if (start == 1) 0..4 else start..start + 3).filter { (open + it) % 12 in pitches }
            }
            fun search(string: Int, sounding: Boolean) {
                if (string == tuning.size) {
                    if (start == 1 || start in frets) accept()
                    return
                }
                for (fret in choices[string]) {
                    frets[string] = fret
                    search(string + 1, true)
                }
                frets[string] = -1
                if (!sounding) search(string + 1, false)
                else {
                    frets.fill(-1, string)
                    if (start == 1 || start in frets) accept()
                }
            }
            search(0, false)
        }
        return candidates.keys.sortedBy { candidates.getValue(it) }
    }
}
