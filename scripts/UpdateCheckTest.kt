package com.topjohnwu.magisk.core

import kotlinx.coroutines.*

fun main() = runBlocking {
    var versions = mutableListOf<Int>()
    var done = 0
    var errors = 0
    val group = CoroutineScope(coroutineContext + SupervisorJob())
    val checkJob = UpdateCheck(group)
    fun start(fetch: suspend () -> Int?) {
        checkJob.start(
            fetch = fetch,
            onVersion = { if (it == -1) error("notification failed") else versions.add(it) },
            onError = { errors++ },
            onFinished = { done++ },
        )
    }

    start { 31100 }
    yield()
    check(versions == listOf(31100) && done == 1 && errors == 0)
    start { null }
    yield()
    check(done == 2 && versions.size == 1 && errors == 0)
    start { error("offline") }
    yield()
    start { -1 }
    yield()
    check(done == 4 && errors == 2 && versions.size == 1)
    println("PASS response, no response, failed fetch, notification failure")

    start { awaitCancellation() }
    yield()
    checkJob.stop()
    yield()
    check(done == 4 && errors == 2)

    val stale = CompletableDeferred<Int>()
    start { withContext(NonCancellable) { stale.await() } }
    yield()
    start { 31101 }
    stale.complete(12)
    repeat(5) { yield() }
    check(versions == listOf(31100, 31101) && done == 5)
    println("PASS stopped and replaced jobs do not publish stale results")

    repeat(5000) {
        start { null }
        yield()
    }
    check(done == 5005 && versions.size == 2 && errors == 2)
    start { awaitCancellation() }
    yield()
    group.cancel()
    yield()
    check(done == 5005 && versions.size == 2 && errors == 2)
    println("PASS 5000 missing responses, then service destruction")
}
