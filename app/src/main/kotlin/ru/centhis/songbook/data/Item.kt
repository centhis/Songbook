package ru.centhis.songbook.data

import java.io.Serializable

data class Item(
    val name: String,
    val source: String,
    val type: String,
    val isMp3: Boolean = false,
    val isGuitar: Boolean = false,
    val isUkulele: Boolean = false
) : Serializable {
    private companion object {
        const val serialVersionUID = 6117290688851141310L
    }
}
