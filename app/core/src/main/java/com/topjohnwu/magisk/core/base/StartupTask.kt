package com.topjohnwu.magisk.core.base

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

// Keep one process-wide worker. Only lifecycle-bound callers wait for it.
internal class StartupTask(private val scope: CoroutineScope) {
    private var worker: Deferred<Unit>? = null

    @Synchronized
    fun start(work: suspend () -> Unit): Deferred<Unit> {
        worker?.let { if (!it.isCancelled) return it }
        return scope.async { work() }.also { worker = it }
    }
}
