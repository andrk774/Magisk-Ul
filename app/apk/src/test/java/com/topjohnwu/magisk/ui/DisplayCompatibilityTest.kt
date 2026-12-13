package com.topjohnwu.magisk.ui

import android.app.Application
import android.os.Build
import androidx.room.Room
import com.topjohnwu.magisk.core.data.SuLogDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    application = Application::class,
    manifest = Config.NONE,
    sdk = [26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36],
)
class DisplayCompatibilityTest {
    @Test
    fun backupIsOptInAndKeepsOnlyTheCurrentDisplayOptions() {
        val context = RuntimeEnvironment.getApplication()
        val store = DisplayStore(context)
        val backup = context.getSharedPreferences("display_backup", 0)
        assertFalse(store.backupEnabled)
        assertTrue(store.prefs.edit().putString("unrelated", "local").commit())
        val first = DisplayOptions(black = true, textSize = 2)
        val last = first.copy(reducedMotion = true)
        store.apply(first)
        assertTrue(backup.all.isEmpty())
        store.setBackupEnabled(true)
        assertEquals(mapOf("current" to first.encode()), backup.all)
        store.apply(last)
        assertEquals(mapOf("current" to last.encode()), backup.all)
        assertEquals(first, DisplayStore(context).history.first())
        // Simulate first launch on a device that received the backup file only.
        assertTrue(store.prefs.edit().clear().commit())
        val restored = DisplayStore(context)
        assertEquals(last, restored.current)
        assertTrue(restored.history.isEmpty())
        restored.setBackupEnabled(false)
        assertTrue(backup.all.isEmpty())
        assertEquals(last, DisplayStore(context).current)
        assertFalse(DisplayStore(context).backupEnabled)
        println("API ${Build.VERSION.SDK_INT} backup OK")
    }

    @Test
    fun malformedPreferencesAndLocalChanges() {
        val context = RuntimeEnvironment.getApplication()
        val store = DisplayStore(context)
        val backup = context.getSharedPreferences("display_backup", 0)
        assertTrue(store.prefs.edit().putInt("current", 1).putBoolean("history", false).commit())
        assertTrue(backup.edit().putString("current", "incomplete").commit())
        assertFalse(store.backupEnabled)
        assertEquals(DisplayOptions(), store.current)
        assertTrue(store.history.isEmpty())
        store.apply(DisplayOptions(contrast = true))
        assertTrue(backup.edit().putString("current", DisplayOptions(black = true).encode()).commit())
        assertEquals(DisplayOptions(contrast = true), DisplayStore(context).current)
        repeat(9) { store.apply(DisplayOptions(textSize = it % 3)) }
        assertEquals(5, DisplayStore(context).history.size)
        println("API ${Build.VERSION.SDK_INT} malformed prefs OK")
    }

    @Test
    fun roomMigrationPreservesExistingRows() {
        val context = RuntimeEnvironment.getApplication()
        val name = "display-test.db"
        context.openOrCreateDatabase(name, 0, null).use { db ->
            db.execSQL(
                """CREATE TABLE logs (fromUid INTEGER NOT NULL, toUid INTEGER NOT NULL,
                   fromPid INTEGER NOT NULL, packageName TEXT NOT NULL, appName TEXT NOT NULL,
                   command TEXT NOT NULL, action INTEGER NOT NULL, time INTEGER NOT NULL,
                   id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)"""
            )
            db.execSQL("INSERT INTO logs VALUES (30, 31, 32, 'test.example', 'Fixture', 'sample', 1, 1234, 42)")
            db.version = 1
        }
        val room = Room.databaseBuilder(context, SuLogDatabase::class.java, name)
            .addMigrations(SuLogDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            val db = room.openHelper.readableDatabase
            assertEquals(2, db.version)
            db.query("SELECT id,packageName,time,target,context,gids FROM logs").use {
                assertTrue(it.moveToFirst())
                assertEquals(42, it.getInt(0))
                assertEquals("test.example", it.getString(1))
                assertEquals(1234L, it.getLong(2))
                assertEquals(-1, it.getInt(3))
                assertEquals("", it.getString(4))
                assertEquals("", it.getString(5))
                assertFalse(it.moveToNext())
            }
            db.query("PRAGMA integrity_check").use {
                assertTrue(it.moveToFirst())
                assertEquals("ok", it.getString(0))
            }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
        println("API ${Build.VERSION.SDK_INT} migration OK")
    }
}
