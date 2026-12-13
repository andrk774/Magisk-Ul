package com.topjohnwu.magisk.core.base

import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicInteger

fun main() = runBlocking {
    val process = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    try {
        val task = StartupTask(process)
        val calls = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val jobs = List(200) {
            async(Dispatchers.Default) { task.start { calls.incrementAndGet(); gate.await() } }
        }.awaitAll()
        check(jobs.distinct().size == 1)
        val waiter = launch(start = CoroutineStart.UNDISPATCHED) { jobs.first().await() }
        waiter.cancelAndJoin()
        check(jobs.first().isActive)
        gate.complete(Unit)
        jobs.awaitAll()
        task.start { error("duplicate startup") }.await()
        check(calls.get() == 1)
        val retry = StartupTask(process)
        check(runCatching { retry.start { error("failure") }.await() }.exceptionOrNull() is IllegalStateException)
        retry.start { calls.incrementAndGet() }.await()
        check(calls.get() == 2)
        val timed = StartupTask(process)
        check(runCatching { timed.start { withTimeout(20) { awaitCancellation() } }.await() }
            .exceptionOrNull() is TimeoutCancellationException)
        timed.start {}.await()
        println("PASS 200 concurrent callers, cancellation of waiter, no duplicate, failure and timeout recovery")
    } finally {
        process.cancel()
    }
}
