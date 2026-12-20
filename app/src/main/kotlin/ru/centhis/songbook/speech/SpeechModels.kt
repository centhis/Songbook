// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.speech

import android.content.Context
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object SpeechModels {
    private val installLock = Mutex()

    suspend fun prepare(context: Context, language: SpeechLanguage): File = withContext(Dispatchers.IO) {
        installLock.withLock {
            val destination = language.directory(context)
            if (isCompleteSpeechModel(destination)) return@withLock destination
            val staging = File(SpeechLanguage.modelRoot(context), ".${language.modelName}.pending")
            if (staging.exists() && !staging.deleteRecursively()) throw IOException("Cannot clear staging directory")
            if (!staging.mkdirs()) throw IOException("Cannot create staging directory")
            try {
                val model = context.assets.open("speech-models/${language.modelName}.zip").use { archive ->
                    extractSpeechModel(archive, staging, language.modelName)
                }
                if (destination.exists() && !destination.deleteRecursively()) throw IOException("Cannot clear incomplete model")
                // Publish the complete model atomically on the same filesystem.
                Files.move(model.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
                destination
            } finally {
                staging.deleteRecursively()
            }
        }
    }
}

private fun isCompleteSpeechModel(root: File): Boolean =
    File(root, "am/final.mdl").isFile && File(root, "conf/model.conf").isFile

/** Extract only entries inside the expected model directory. */
internal fun extractSpeechModel(archive: InputStream, staging: File, modelName: String): File {
    val root = File(staging, modelName).canonicalFile
    val prefix = root.path + File.separator
    ZipInputStream(archive.buffered()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val target = File(staging, entry.name).canonicalFile
            if (!entry.name.startsWith("$modelName/") || (target != root && !target.path.startsWith(prefix))) {
                throw IOException("Invalid model archive entry")
            }
            if (entry.isDirectory) {
                if (!target.isDirectory && !target.mkdirs()) throw IOException("Cannot create model directory")
            } else {
                val parent = target.parentFile ?: throw IOException("Missing model directory")
                if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create model directory")
                if (!target.createNewFile()) throw IOException("Duplicate model file")
                target.outputStream().buffered().use { zip.copyTo(it) }
            }
            zip.closeEntry()
        }
    }
    if (!isCompleteSpeechModel(root)) throw IOException("Incomplete model archive")
    return root
}
