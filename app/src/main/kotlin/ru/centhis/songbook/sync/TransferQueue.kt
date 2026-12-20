// Songbook (C) 2022-2026 Sergey Papulov. GPL-3.0-only with additional permission in GOOGLE-PLAY-SERVICES-EXCEPTION.txt.

package ru.centhis.songbook.sync

import java.io.Closeable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.Future

// Only blocking I/O runs in parallel. Apply every successful result on the library
// writer, including transfers that finish after a peer fails or the user leaves.
internal class TransferQueue(private val progress: (SyncProgress) -> Unit) : Closeable {
    private val workers = Executors.newFixedThreadPool(LIMIT)
    private val results = ExecutorCompletionService<() -> Unit>(workers)
    private val pending = mutableMapOf<Future<() -> Unit>, SyncProgress>()
    private var lastCompleted = 0
    val size get() = pending.size

    fun <T> submit(status: SyncProgress, transfer: () -> T, commit: (T) -> Unit) {
        lastCompleted = status.completed
        progress(status)
        val future = results.submit {
            val result = transfer()
            val apply = { commit(result) }
            apply
        }
        pending[future] = status
        if (size == LIMIT) collect()
    }

    fun collectReady() {
        while (true) collect(results.poll() ?: return)
    }

    private fun collect(future: Future<() -> Unit> = results.take()) {
        val status = pending.remove(future)!!
        try {
            future.get().invoke()
        } catch (error: ExecutionException) {
            progress(status.copy(completed = lastCompleted))
            throw error.cause ?: error
        }
    }

    fun drain() {
        while (pending.isNotEmpty()) collect()
    }

    override fun close() {
        workers.shutdown()
        var failure: Throwable? = null
        while (pending.isNotEmpty()) {
            try {
                collect()
            } catch (error: Throwable) {
                if (failure == null) failure = error else failure.addSuppressed(error)
            }
        }
        failure?.let { throw it }
    }

    private companion object {
        const val LIMIT = 3
    }
}
