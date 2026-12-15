package ru.centhis.songbook.data

internal data class ParsedSong(val text: String?, val chordsSrc: List<String> = emptyList())
