// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.drive

import android.content.Context
import android.content.Intent
import android.os.Parcel
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import ru.centhis.songbook.R
import ru.centhis.songbook.activities.SyncViewModel

class DriveAuthorizationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun savedAccountIsReusedWithoutForcingTheAccountPicker() {
        val name = "test-drive-account-${java.util.UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val picker = DriveAuthorization.buildRequest(DriveAccount.load(prefs))
            assertEquals(AuthorizationRequest.Prompt.SELECT_ACCOUNT, picker.prompt)
            assertNull(picker.account)
            DriveAccount("first", "first@example.com").save(prefs)
            val restored = requireNotNull(DriveAccount.load(prefs))
            assertEquals("first", restored.id)
            val silent = DriveAuthorization.buildRequest(restored)
            assertEquals("first@example.com", silent.account?.name)
            assertEquals("com.google", silent.account?.type)
            assertNotEquals(AuthorizationRequest.Prompt.SELECT_ACCOUNT, silent.prompt)
            assertEquals(picker.requestedScopes, silent.requestedScopes)
            DriveAccount("second", "second@example.com").save(prefs)
            assertEquals("second@example.com", DriveAccount.load(prefs)?.email)
            assertEquals(2, prefs.all.size)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test fun canceledActivityStillReturnsGoogleRegistrationError() {
        val status = Status(CommonStatusCodes.INTERNAL_ERROR, "Unknown error [status=UNREGISTERED_ON_API_CONSOLE].")
        val parcel = Parcel.obtain()
        val data = try {
            status.writeToParcel(parcel, 0)
            Intent().putExtra("status", parcel.marshall())
        } finally {
            parcel.recycle()
        }
        val error = assertThrows(ApiException::class.java) {
            DriveAuthorization.result(context, false, data)
        }
        assertEquals(R.string.sync_drive_unregistered, message(error))
    }

    @Test fun dismissingConsentDoesNotAuthorizeOrImplyRegistrationError() {
        assertNull(DriveAuthorization.result(context, false, null))
        assertEquals(R.string.sync_drive_incomplete, message(ApiException(Status.RESULT_CANCELED)))
        assertEquals(R.string.sync_drive_auth_failed, message(ApiException(Status.RESULT_INTERNAL_ERROR)))
        assertEquals(R.string.sync_network_error, message(ApiException(Status(CommonStatusCodes.NETWORK_ERROR))))
    }

    private fun message(error: ApiException): Int {
        val model = SyncViewModel()
        model.driveAuthorizationFailed(error)
        return (model.state.value as SyncViewModel.State.Failed).message
    }
}
