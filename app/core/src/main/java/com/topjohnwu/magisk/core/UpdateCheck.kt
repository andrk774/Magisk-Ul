package com.topjohnwu.magisk.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// JobService invokes start and stop on the main thread. Resume there before
// publishing a result so onStopJob cannot race a late notification.
internal class UpdateCheck(private val scope: CoroutineScope) {
    private var worker: Job? = null

    fun start(
        fetch: suspend () -> Int?,
        onVersion: (Int) -> Unit,
        onError: (Exception) -> Unit,
        onFinished: () -> Unit,
    ) {
        stop()
        worker = scope.launch {
            try {
                val version = fetch()
                ensureActive()
                if (version != null) onVersion(version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
            } finally {
                // A stopped job already belongs to the scheduler. Do not finish
                // it twice. A missing response still completes an active job.
                if (isActive) onFinished()
            }
        }
    }

    fun stop() {
        worker?.cancel()
        worker = null
    }
}
