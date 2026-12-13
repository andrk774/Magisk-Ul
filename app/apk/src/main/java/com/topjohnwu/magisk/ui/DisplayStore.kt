package com.topjohnwu.magisk.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.compose.runtime.compositionLocalOf

internal val LocalDisplayOptions = compositionLocalOf { DisplayOptions() }

internal class DisplayStore(context: Context) {
    val prefs = context.getSharedPreferences("display_options", Context.MODE_PRIVATE)
    // Only this separate file is eligible for Android backup. A valid snapshot
    // records the user's opt-in. Never copy the entire local preferences map.
    private val backup = context.getSharedPreferences("display_backup", Context.MODE_PRIVATE)
    private fun SharedPreferences.readDisplay() = DisplayOptions.decode((all["current"] as? String).orEmpty())

    val backupEnabled get() = backup.readDisplay() != null
    // A fresh install can receive just the snapshot before the first launch.
    val current get() = prefs.readDisplay() ?: backup.readDisplay() ?: DisplayOptions()
    val history get() = (prefs.all["history"] as? String).orEmpty()
        .lineSequence().mapNotNull { DisplayOptions.decode(it) }.take(5).toList()

    fun setBackupEnabled(enabled: Boolean) {
        val value = current
        // Keep restored settings locally even when the user immediately opts out.
        if (!enabled && prefs.readDisplay() == null) {
            prefs.edit { putString("current", value.encode()) }
        }
        updateBackup(if (enabled) value else null)
    }

    private fun updateBackup(value: DisplayOptions?) {
        backup.edit {
            clear()
            if (value != null) putString("current", value.encode())
        }
    }

    fun apply(next: DisplayOptions) {
        val old = current
        if (old == next) return
        val previous = (listOf(old) + history).take(5)
        prefs.edit {
            putString("current", next.encode())
            putString("history", previous.joinToString("\n") { it.encode() })
        }
        if (backupEnabled) updateBackup(next)
    }
}
