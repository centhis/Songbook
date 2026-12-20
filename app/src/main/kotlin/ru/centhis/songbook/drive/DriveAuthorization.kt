// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.drive

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.common.api.Status
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

internal object DriveAuthorization {
    private const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive"

    fun buildRequest(account: DriveAccount?): AuthorizationRequest {
        val builder = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_SCOPE)))
        if (account == null) builder.setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
        else builder.setAccount(Account(account.email, "com.google"))
        return builder.build()
    }

    suspend fun request(context: Context, account: DriveAccount?): AuthorizationResult = suspendCancellableCoroutine { continuation ->
        val request = buildRequest(account)
        Identity.getAuthorizationClient(context).authorize(request).addOnCompleteListener { task ->
            if (task.isSuccessful) {
                continuation.resume(task.result)
            } else {
                continuation.resumeWithException(task.exception ?: ApiException(Status.RESULT_CANCELED))
            }
        }
    }

    fun result(context: Context, accepted: Boolean, data: Intent?): AuthorizationResult? {
        // RESULT_CANCELED can carry a specific OAuth failure. Let Play Services decode it.
        if (data == null && !accepted) return null
        val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
        return result.takeIf { accepted }
    }

    fun token(result: AuthorizationResult): String? =
        result.accessToken?.takeIf { it.isNotBlank() && DRIVE_SCOPE in result.grantedScopes }
}
