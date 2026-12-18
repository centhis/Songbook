package ru.centhis.songbook.reader

import java.io.File

/** Replay microphone decisions with the same song geometry. Recognition results
 * are held fixed, so this measures motion and cannot predict new recognitions. */
fun main(args: Array<String>) {
    val source = File(args.single())
    require(source.isFile) { "Supply -Ptrace=/path/to/scroll.csv" }
    val tempo = LyricTempo()
    var scroll = 0.0
    var last = 0L
    var first = true
    var start = 0L
    var top: Int? = null
    var height = 0
    var spacing = 0.0
    var matches = 0
    var above = 0
    var lowest = Int.MAX_VALUE
    var actualY = 0
    var lowestRecorded = Int.MAX_VALUE
    var brakeMs = 0L
    source.useLines { lines ->
        for (line in lines.drop(1)) {
            val fields = line.split(',')
            val time = fields[1].toLong()
            actualY = fields[7].toInt()
            if (first) {
                scroll = actualY.toDouble()
                start = time
                last = time
                first = false
            }
            while (last < time) {
                val dt = minOf(16L, time - last)
                last += dt
                scroll += tempo.advance(last, spacing, height, top?.minus(scroll.toInt()))
                if (tempo.active(last) && tempo.braking) brakeMs += dt
            }
            height = fields[8].toInt()
            spacing = fields[9].toDouble()
            top = fields[6].toIntOrNull()?.plus(actualY)
            if (fields[2] == "CONFIRMED") tempo.voice(time)
            else if (fields[3].toBoolean()) tempo.possibleVoice(time)
            val word = fields[4].toIntOrNull() ?: continue
            val offset = fields[5].toIntOrNull() ?: continue
            val simulated = actualY + offset - scroll.toInt()
            tempo.matched(word, time, simulated)
            matches++
            val percent = (50 + 100.0 * simulated / height).toInt()
            val recorded = (50 + 100.0 * offset / height).toInt()
            lowestRecorded = minOf(lowestRecorded, recorded)
            println("t=${time-start}ms word=$word recorded=$recorded% replay=$percent%")
            if (simulated < -height / 2) above++
            lowest = minOf(lowest, percent)
        }
    }
    println("matches=$matches aboveScreen=$above minRecordedPercent=${lowestRecorded.takeIf { matches > 0 }} minCenterPercent=${lowest.takeIf { matches > 0 }} " +
        "brakingMs=$brakeMs recordedY=$actualY simulatedY=${scroll.toInt()}")
}
