// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.update

internal const val REPOSITORY = "https://github.com/centhis/Songbook"
internal data class Asset(val name: String, val size: Long, val digest: String)
internal data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)

private val number = Regex("""(0|[1-9][0-9]{0,8})""")
private val checksum = Regex("sha256:[0-9a-f]{64}")

private fun components(version: String): List<Int>? {
    val parts = version.split('.')
    if (parts.size != 3 || parts.any { !number.matches(it) }) return null
    return parts.map { it.toInt() }
}

internal fun findUpdate(current: String, tag: String, notes: String, assets: List<Asset>): Release? {
    val version = tag.removePrefix("v")
    val installed = components(current) ?: return null
    val published = components(version) ?: return null
    val index = installed.indices.firstOrNull { installed[it] != published[it] } ?: return null
    if (published[index] < installed[index]) return null

    val names = setOf("songbook-release.apk", "songbook.apk", "songbook-$version.apk")
    val apk = assets.singleOrNull { it.name.lowercase() in names } ?: return null
    if (apk.size !in 1..512L * 1024 * 1024 || !checksum.matches(apk.digest)) return null
    // Construct the URL from the trusted repository and validated path components.
    return Release(version, notes.trim(), "$REPOSITORY/releases/download/$tag/${apk.name}",
        apk.size, apk.digest.removePrefix("sha256:"))
}
