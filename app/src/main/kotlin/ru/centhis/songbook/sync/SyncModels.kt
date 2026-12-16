package ru.centhis.songbook.sync

internal data class Conflict(val path: String, val localModified: Long?, val remoteModified: Long?)

internal enum class Choice { LOCAL, REMOTE, SKIP }

internal data class SyncReport(
    val uploaded: Int,
    val downloaded: Int,
    val deleted: Int,
    val skipped: Int,
)
