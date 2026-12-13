package com.topjohnwu.magisk.core.checks

import java.io.Closeable
import java.io.IOException

// Keep the primary error and still attempt every cleanup, in order.
fun closeResources(primary: Throwable?, vararg resources: Closeable): Throwable? {
    var failure = primary
    for (resource in resources) {
        try {
            resource.close()
        } catch (e: Exception) {
            if (failure == null) failure = e else if (failure !== e) failure.addSuppressed(e)
        }
    }
    return failure
}

class Registration(private val release: () -> Unit) : Closeable {
    private var open = true
    @Synchronized override fun close() {
        if (!open) return
        open = false
        release()
    }
}
