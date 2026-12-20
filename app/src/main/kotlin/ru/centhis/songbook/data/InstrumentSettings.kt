// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.data

import android.content.SharedPreferences
import androidx.core.content.edit
import ru.centhis.songbook.util.Instrument

internal var SharedPreferences.defaultInstrument: Instrument
    get() = instrumentForVersion(getString(SettingsContract.DEFAULT_INSTRUMENT, null)) ?: Instrument.GUITAR
    set(value) {
        edit { putString(SettingsContract.DEFAULT_INSTRUMENT, value.version) }
    }

internal val Instrument.version: String
    get() = when (this) {
        Instrument.GUITAR -> SettingsContract.SONG_VERSION_GUITAR
        Instrument.UKULELE -> SettingsContract.SONG_VERSION_UKULELE
    }

internal fun instrumentForVersion(version: String?): Instrument? =
    Instrument.entries.firstOrNull { it.version == version }

// A shared text is playable on either instrument. Only the file falls back.
internal fun Instrument.textFile(files: Set<String>): String? = when {
    this == Instrument.UKULELE && SettingsContract.UKULELE_TEXT_FILE in files -> SettingsContract.UKULELE_TEXT_FILE
    SettingsContract.GUITAR_TEXT_FILE in files -> SettingsContract.GUITAR_TEXT_FILE
    SettingsContract.UKULELE_TEXT_FILE in files -> SettingsContract.UKULELE_TEXT_FILE
    else -> null
}
