package ru.centhis.songbook.reader

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import java.io.File

internal class SongPlayback(context: Context, audio: File, private val onPlayingChanged: (Boolean) -> Unit) {
    private val player = if (audio.isFile) MediaPlayer.create(context, Uri.fromFile(audio)) else null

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
