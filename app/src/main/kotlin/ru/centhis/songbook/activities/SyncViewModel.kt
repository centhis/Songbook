package ru.centhis.songbook.activities

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.centhis.songbook.R
import ru.centhis.songbook.data.LibraryLocation
import ru.centhis.songbook.drive.DriveAuthorization
import ru.centhis.songbook.drive.DriveStore
import ru.centhis.songbook.dropbox.DropboxClientFactory
import ru.centhis.songbook.dropbox.DropboxStore
import ru.centhis.songbook.sync.Choice
import ru.centhis.songbook.sync.CloudStore
import ru.centhis.songbook.sync.Conflict
import ru.centhis.songbook.sync.SyncReport
import ru.centhis.songbook.sync.SyncProgress
import ru.centhis.songbook.sync.syncLibrary

internal class SyncViewModel : ViewModel() {
    enum class Provider(@StringRes val label: Int) {
        DROPBOX(R.string.sync_dropbox),
        DRIVE(R.string.sync_drive),
    }

    sealed interface State {
        data object Idle : State
        sealed interface Busy : State
        data object IdentifyingDropbox : Busy
        data object AuthorizingDrive : Busy
        data class DriveConsent(val intent: PendingIntent) : Busy
        data object AwaitingDriveConsent : Busy
        data class Running(
            val provider: Provider,
            val progress: SyncProgress = SyncProgress(),
            val prompt: FileConflict? = null,
        ) : Busy
        data class Finished(val provider: Provider, val report: SyncReport) : State
        data class Failed(
            val provider: Provider,
            @StringRes val message: Int,
            val progress: SyncProgress? = null,
        ) : State
    }

    class FileConflict(val conflict: Conflict) {
        val choice = CompletableDeferred<Choice>()
    }

    private val operation = MutableStateFlow<State>(State.Idle)
    val state = operation.asStateFlow()
    private var dropboxStore: DropboxStore? = null
    var dropboxAccount: String? = null
        private set

    fun startDropbox(context: Context) {
        if (operation.value is State.Busy) return
        val confirmed = dropboxStore
        if (confirmed != null) {
            runSync(context.applicationContext, Provider.DROPBOX) { confirmed }
            return
        }
        operation.value = State.IdentifyingDropbox
        viewModelScope.launch {
            try {
                val (store, account) = withContext(Dispatchers.IO) {
                    val connected = DropboxStore(DropboxClientFactory.getClient())
                    connected to connected.accountLabel
                }
                dropboxStore = store
                dropboxAccount = account
                operation.value = State.Idle
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "Dropbox account lookup failed (${error.javaClass.simpleName})")
                operation.value = State.Failed(Provider.DROPBOX, R.string.sync_account_failed)
            }
        }
    }

    fun clearDropboxStatus() {
        dropboxStore = null
        dropboxAccount = null
        when (val current = operation.value) {
            is State.Finished -> if (current.provider == Provider.DROPBOX) operation.value = State.Idle
            is State.Failed -> if (current.provider == Provider.DROPBOX) operation.value = State.Idle
            else -> Unit
        }
    }

    fun startDrive(context: Context) {
        if (operation.value is State.Busy) return
        val app = context.applicationContext
        operation.value = State.AuthorizingDrive
        viewModelScope.launch {
            try {
                val result = DriveAuthorization.request(app)
                val consent = result.pendingIntent
                if (consent != null) {
                    operation.value = State.DriveConsent(consent)
                } else {
                    syncAuthorizedDrive(app, result)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                driveAuthorizationFailed(error)
            }
        }
    }

    fun launchDriveConsent(consent: State.DriveConsent) {
        if (operation.value == consent) operation.value = State.AwaitingDriveConsent
    }

    fun driveConsentResult(context: Context, accepted: Boolean, data: Intent?) {
        if (operation.value != State.AwaitingDriveConsent) return
        val app = context.applicationContext
        try {
            val authorization = DriveAuthorization.result(app, accepted, data)
            if (authorization == null) {
                operation.value = State.Failed(Provider.DRIVE, R.string.sync_drive_incomplete)
                return
            }
            syncAuthorizedDrive(app, authorization)
        } catch (error: Exception) {
            driveAuthorizationFailed(error)
        }
    }

    fun driveAuthorizationFailed(error: Exception) {
        val status = (error as? ApiException)?.status
        val message = when {
            status?.statusMessage?.contains("UNREGISTERED_ON_API_CONSOLE") == true ->
                R.string.sync_drive_unregistered
            status?.statusCode == CommonStatusCodes.DEVELOPER_ERROR -> R.string.sync_drive_configuration
            status?.statusCode == CommonStatusCodes.CANCELED -> R.string.sync_drive_incomplete
            status?.statusCode == CommonStatusCodes.NETWORK_ERROR -> R.string.sync_network_error
            else -> R.string.sync_drive_auth_failed
        }
        Log.w(TAG, "Drive authorization failed (${status?.statusCode ?: error.javaClass.simpleName})")
        operation.value = State.Failed(Provider.DRIVE, message)
    }

    private fun syncAuthorizedDrive(app: Context, result: AuthorizationResult) {
        val token = DriveAuthorization.token(result)
        if (token == null) {
            operation.value = State.Failed(Provider.DRIVE, R.string.sync_drive_permission)
            return
        }
        runSync(app, Provider.DRIVE) { DriveStore(token) }
    }

    private fun runSync(app: Context, provider: Provider, createStore: () -> CloudStore) {
        operation.value = State.Running(provider)
        viewModelScope.launch {
            try {
                if (!LibraryLocation.available(app)) {
                    operation.value = State.Failed(provider, R.string.folder_error)
                    return@launch
                }
                val report = syncLibrary(app, createStore, { progress ->
                    operation.value = State.Running(provider, progress)
                }) { conflict ->
                    withContext(Dispatchers.Main.immediate) {
                        val prompt = FileConflict(conflict)
                        val current = operation.value as State.Running
                        operation.value = current.copy(prompt = prompt)
                        prompt.choice.await().also { operation.value = current }
                    }
                }
                operation.value = State.Finished(provider, report)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val progress = (operation.value as? State.Running)?.progress
                // Log the source location without exposing credentials, paths or server responses.
                val source = error.stackTrace.firstOrNull { it.className.startsWith("ru.centhis.songbook.") }
                Log.w(TAG, "${provider.name} sync failed at ${progress?.stage} (${error.javaClass.simpleName}, $source)")
                val message = when (error) {
                    is java.net.SocketException, is java.net.SocketTimeoutException,
                    is java.net.UnknownHostException, is com.dropbox.core.NetworkIOException -> R.string.sync_network_error
                    else -> R.string.sync_failed
                }
                operation.value = State.Failed(provider, message, progress)
            }
        }
    }

    private companion object {
        const val TAG = "CloudSync"
    }
}
