// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

internal data class ParsedSong(val text: String?, val chordsSrc: List<String> = emptyList())
