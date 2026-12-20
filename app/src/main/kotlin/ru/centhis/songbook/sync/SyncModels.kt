// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.sync

internal data class Conflict(val path: String, val localModified: Long?, val remoteModified: Long?)

internal enum class Choice { LOCAL, REMOTE, SKIP }

internal data class SyncReport(
    val uploaded: Int,
    val downloaded: Int,
    val deleted: Int,
    val skipped: Int,
    val blocked: List<String> = emptyList(),
)

internal enum class SyncStage { PREPARING, LOCAL_LIST, CLOUD_LIST, CHECK, UPLOAD, DOWNLOAD, DELETE, SAVING }

internal data class SyncProgress(
    val stage: SyncStage = SyncStage.PREPARING,
    val completed: Int = 0,
    val total: Int = 0,
    val path: String? = null,
)
