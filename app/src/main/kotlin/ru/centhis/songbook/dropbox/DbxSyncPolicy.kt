package ru.centhis.songbook.dropbox

import java.util.regex.Pattern

internal enum class Transfer { DOWNLOAD, UPLOAD }

internal fun chooseTransfer(
    localExists: Boolean,
    localSize: Long,
    localModified: Long,
    remoteSize: Long,
    remoteModified: Long,
): Transfer? = when {
    !localExists -> Transfer.DOWNLOAD
    localSize == remoteSize -> null
    localModified < remoteModified -> Transfer.DOWNLOAD
    localModified > remoteModified -> Transfer.UPLOAD
    else -> null
}

internal fun decodeDeletionQueue(queue: String): List<String> =
    if (queue.isEmpty()) emptyList() else Pattern.compile(";").split(queue).asList()
