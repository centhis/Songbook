package ru.centhis.songbook.drive

import android.content.Intent
import android.os.Parcel
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import ru.centhis.songbook.R
import ru.centhis.songbook.activities.SyncViewModel

class DriveAuthorizationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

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
