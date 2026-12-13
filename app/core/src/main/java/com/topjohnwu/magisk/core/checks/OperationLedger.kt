package com.topjohnwu.magisk.core.checks

import android.util.AtomicFile
import com.topjohnwu.magisk.core.AppContext
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow

enum class Checkpoint { START, INPUT, PREPARED, WRITTEN, UNKNOWN }
data class Pending(val step: Checkpoint, val time: Long)

// Only coarse progress survives. Neither the URI nor executable parameters are persisted.
class OperationLedger(private val path: File) {
    private val file = AtomicFile(path)
    private var active = false
    @Synchronized fun pending(): Pending? {
        if (active) return null
        return try {
            val record = file.openRead().bufferedReader().use { it.readLine() }.split(' ')
            Pending(Checkpoint.valueOf(record[0]), record[1].toLong())
        } catch (_: Exception) {
            if (path.exists() || File(path.path + ".bak").exists()) Pending(Checkpoint.UNKNOWN, 0) else null
        }
    }

    @Synchronized fun start(): Boolean {
        if (active || pending() != null) return false
        write(Checkpoint.START)
        active = true
        return true
    }

    @Synchronized fun advance(step: Checkpoint) {
        if (active) write(step)
    }

    private fun write(step: Checkpoint) {
        val out = file.startWrite()
        try {
            out.write((step.name + " " + System.currentTimeMillis()).toByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
    }

    @Synchronized fun finish(completed: Boolean, success: Boolean) {
        if (!active) return
        active = false
        if (completed && (success || pending()?.step !in setOf(Checkpoint.WRITTEN, Checkpoint.UNKNOWN))) {
            file.delete()
        }
    }

    @Synchronized fun acknowledge(snapshot: Pending): Boolean {
        if (active || pending() != snapshot) return false
        file.delete()
        return pending() == null
    }
}

object OperationState {
    val ledger by lazy { OperationLedger(File(AppContext.noBackupFilesDir, "ul-last-step")) }
    val interrupted = MutableStateFlow<Pending?>(null)
    val reminder = MutableStateFlow(0)
    fun remind() { reminder.value++ }
    val bootUnavailable = MutableStateFlow(false)
    fun refresh() { interrupted.value = ledger.pending() }
}
