// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.update

import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class CheckStatus { IDLE, CHECKING, COMPLETE, UNREACHABLE, FAILED }

internal data class UpdateCheck(val status: CheckStatus, val release: Release? = null)

internal class UpdateChecker {
    private val current = MutableStateFlow(UpdateCheck(CheckStatus.IDLE))
    val state = current.asStateFlow()

    // Startup and manual checks share one request. A failed retry must not remove a known update.
    fun check(fetch: () -> Release?) {
        val previous = current.value
        if (previous.status == CheckStatus.CHECKING ||
            !current.compareAndSet(previous, previous.copy(status = CheckStatus.CHECKING))) return
        current.value = try {
            UpdateCheck(CheckStatus.COMPLETE, fetch())
        } catch (cancelled: CancellationException) {
            current.value = previous
            throw cancelled
        } catch (error: Exception) {
            val status = when (error) {
                is UnknownHostException, is SocketException, is SocketTimeoutException -> CheckStatus.UNREACHABLE
                else -> CheckStatus.FAILED
            }
            previous.copy(status = status)
        }
    }
}
