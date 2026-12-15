package ru.centhis.songbook.data

import java.io.Serializable

internal data class SearchSongResult(
    val artistName: String,
    val songName: String,
    val href: String,
) : Serializable {
    private companion object {
        private const val serialVersionUID = -1020689379788359240L
    }
}
