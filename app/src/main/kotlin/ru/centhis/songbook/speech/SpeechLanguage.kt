// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.speech

import android.content.Context
import androidx.core.content.edit
import java.io.File
import ru.centhis.songbook.data.SettingsContract

enum class SpeechLanguage(
    val label: String,
    internal val modelName: String,
) {
    RU("Русский", "vosk-model-small-ru-0.22"),
    EN("Английский", "vosk-model-small-en-us-0.15"),
    FR("Французский", "vosk-model-small-fr-0.22");

    fun directory(context: Context): File = File(modelRoot(context), modelName)

    companion object {
        private const val LANGUAGE = "speechLanguage"

        private fun preferences(context: Context) =
            context.getSharedPreferences(SettingsContract.APP_NAME, Context.MODE_PRIVATE)

        fun selected(context: Context): SpeechLanguage? {
            val name = preferences(context).getString(LANGUAGE, null)
            return entries.firstOrNull { it.name == name }
        }

        fun select(context: Context, language: SpeechLanguage?) {
            preferences(context).edit { putString(LANGUAGE, language?.name) }
        }

        internal fun modelRoot(context: Context): File = File(context.noBackupFilesDir, "speech-models")
    }
}
