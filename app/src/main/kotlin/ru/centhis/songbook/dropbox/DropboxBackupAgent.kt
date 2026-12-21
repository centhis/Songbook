// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.dropbox

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.ParcelFileDescriptor
import java.io.IOException

class DropboxBackupAgent : BackupAgent() {
    override fun onFullBackup(data: FullBackupDataOutput) {
        // Backup can run after an update even before the application has been launched.
        if (!DropboxCredentials(this).prepareForBackup()) throw IOException("Could not migrate Dropbox preferences")
        super.onFullBackup(data)
    }

    override fun onRestoreFinished() {
        // Do not migrate credentials from backups created by older versions.
        check(DropboxCredentials(this).removeLegacy()) { "Could not remove restored Dropbox preferences" }
        super.onRestoreFinished()
    }

    // The manifest selects full backup. There is no key-value backup data.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput, newState: ParcelFileDescriptor) = Unit

    override fun onRestore(data: BackupDataInput, appVersionCode: Int, newState: ParcelFileDescriptor) = Unit
}
