package com.topjohnwu.magisk.ui.checks

import android.os.Process
import android.os.SystemClock
import timber.log.Timber
import android.view.View
import android.view.ViewTreeObserver

// One pair per process. Record the UI draw, not the system splash or the network response.
object Startup {
    private var first = -1L
    private var queued = false
    private var complete = false

    fun watch(view: View) {
        if (first >= 0) return
        view.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                if (first >= 0) return
                first = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
                view.post {
                    if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnDrawListener(this)
                }
            }
        })
    }

    fun ready(view: View) {
        if (complete || queued) return
        queued = true
        view.post {
            queued = false
            if (view.isAttachedToWindow && first >= 0 && !complete) {
                complete = true
                val ready = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
                Timber.tag("UlStartup").i("first_ms=%d ready_ms=%d", first, ready)
            }
        }
    }
}
