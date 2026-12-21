// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.update

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class UpdateCheckerTest {
    private val updates = UpdateChecker()
    private val release = Release("1.5.2", "", "https://example.org/songbook-release.apk", 42, "ab".repeat(32))

    @Test fun manualCheckSharesTheInFlightStartupRequest() {
        updates.check {
            assertEquals(CheckStatus.CHECKING, updates.state.value.status)
            updates.check { throw AssertionError("Unexpected second request") }
            assertEquals(CheckStatus.CHECKING, updates.state.value.status)
            release
        }
        assertEquals(UpdateCheck(CheckStatus.COMPLETE, release), updates.state.value)
    }

    @Test fun offlineRetryKeepsTheBadgeUntilTheNextSuccessfulResponse() {
        updates.check { throw UnknownHostException() }
        assertEquals(UpdateCheck(CheckStatus.UNREACHABLE), updates.state.value)
        updates.check { release }
        updates.check { throw SocketTimeoutException() }
        assertEquals(UpdateCheck(CheckStatus.UNREACHABLE, release), updates.state.value)
        updates.check { null }
        assertEquals(UpdateCheck(CheckStatus.COMPLETE), updates.state.value)
    }

    @Test fun httpErrorsAndCancellationAreNotSuccessfulChecks() {
        updates.check { throw IOException("GitHub HTTP 403") }
        assertEquals(CheckStatus.FAILED, updates.state.value.status)
        assertThrows(CancellationException::class.java) {
            updates.check { throw CancellationException() }
        }
        assertEquals(CheckStatus.FAILED, updates.state.value.status)
        updates.check { release }
        assertEquals(release, updates.state.value.release)
    }
}
