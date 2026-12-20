// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.reader

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri

internal class SongPlayback(context: Context, audio: Uri?, private val onPlayingChanged: (Boolean) -> Unit) {
    private val player = audio?.let { MediaPlayer.create(context, it) }

    val isAvailable: Boolean get() = player != null
    val durationMillis: Int get() = player?.duration ?: 0

    init {
        player?.setOnCompletionListener { onPlayingChanged(false) }
    }

    fun toggle() {
        val mediaPlayer = player ?: return
        if (mediaPlayer.isPlaying) {
            pause()
        } else {
            mediaPlayer.seekTo(0)
            mediaPlayer.start()
            onPlayingChanged(true)
        }
    }

    fun pause() {
        if (player?.isPlaying == true) player.pause()
        onPlayingChanged(false)
    }

    fun release() {
        player?.release()
    }
}
