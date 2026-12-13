package com.topjohnwu.magisk.ui.checks

import android.app.Application
import com.topjohnwu.magisk.core.checks.*
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class CheckTest {
    @get:Rule val temp = TemporaryFolder()
    private val metadata = "id=example\nname=Sample\nauthor=Test\nversion=one\nversionCode=1\n"
    private fun zip(vararg items: Pair<String, String>): File {
        val file = temp.newFile()
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, content) in items) {
                val data = content.toByteArray()
                val entry = ZipEntry(name).apply {
                    method = ZipEntry.STORED
                    size = data.size.toLong()
                    crc = CRC32().apply { update(data) }.value
                }
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
        }
        return file
    }
    private fun problem(file: File, free: Long = Long.MAX_VALUE): ZipProblem {
        try { ModuleReviewer.review(file, free) } catch (e: ZipFailure) { return e.reason }
        error("Invalid input was accepted")
    }
    @Test fun readsMetadataOnly() {
        val file = zip("module.prop" to metadata, "extra.txt" to "sample")
        val result = ModuleReviewer.review(file, 1000)
        assertEquals("example", result.id)
        assertEquals("Test", result.author)
        assertEquals(1, result.versionCode)
        assertEquals(file.length(), result.bytes)
        assertEquals(metadata.length + 6L, result.expanded)
    }
    @Test fun missingOrAmbiguousDescription() {
        assertEquals(ZipProblem.MISSING, problem(zip("folder/module.prop" to metadata)))
        assertEquals(ZipProblem.AMBIGUOUS, problem(zip("module.prop" to metadata, "a/module.prop" to metadata)))
        assertEquals(ZipProblem.AMBIGUOUS, problem(zip("module.prop" to metadata + "id=second")))
        assertEquals(ZipProblem.INVALID, problem(zip("module.prop" to "id=bad id")))
    }
    @Test fun limitsAndStorageAreDistinct() {
        assertEquals(ZipProblem.SPACE, problem(zip("module.prop" to metadata), 1L))
        assertEquals(ZipProblem.LIMIT, problem(zip("module.prop" to "a".repeat(65537))))
    }
    @Test fun damagedContentFailsCrc() {
        val file = zip("module.prop" to metadata)
        val bytes = file.readBytes()
        bytes[30 + "module.prop".length + 3] = 'z'.code.toByte()
        file.writeBytes(bytes)
        assertEquals(ZipProblem.BROKEN, problem(file))
        file.writeBytes(bytes.copyOf(30))
        assertEquals(ZipProblem.BROKEN, problem(file))
    }
    @Test fun invalidVersionDoesNotDropAuthor() {
        val file = zip("module.prop" to "id=module\nversionCode=x\nauthor=Alice\n")
        val result = ModuleReviewer.review(file, 1024)
        assertNull(result.versionCode)
        assertEquals("Alice", result.author)
    }
    @Test fun signerSetsAndPackageMustMatch() {
        val a = setOf("a")
        val b = setOf("b")
        assertEquals(Verdict.MATCH, PackageReview.compare(a, a, true, 26))
        assertEquals(Verdict.FOREIGN_PACKAGE, PackageReview.compare(a, a, false, 35))
        assertEquals(Verdict.FOREIGN_SIGNER, PackageReview.compare(a, b, true, 36))
        assertEquals(Verdict.INVALID, PackageReview.compare(a, emptySet(), true, 28))
        assertEquals(Verdict.MATCH, PackageReview.compare(a + b, b + a, true, 33))
        assertEquals(Verdict.FOREIGN_SIGNER, PackageReview.compare(a + b, b, true, 33, a))
    }
    @Test fun rotationRequiresSupportedApiAndInstalledData() {
        val old = setOf("old")
        val new = setOf("new")
        assertEquals(Verdict.ROTATION, PackageReview.compare(old, new, true, 28, old))
        assertEquals(Verdict.FOREIGN_SIGNER, PackageReview.compare(old, new, true, 27, old))
        assertEquals(Verdict.FOREIGN_SIGNER, PackageReview.compare(old, new, true, 33, new))
    }
    @Test fun cleanupKeepsOriginalFailureAndRunsAllClosers() {
        val primary = IOException("primary")
        val a = IOException("a")
        val b = IOException("b")
        val result = closeResources(primary, Closeable { throw a }, Closeable { throw b })
        assertSame(primary, result)
        assertEquals(listOf(a,b), primary.suppressed.toList())
        assertSame(a, closeResources(null, Closeable { throw a }))
        assertNull(closeResources(null, Closeable {}))
    }
    @Test fun failingUnregisterCannotRunTwice() {
        var calls = 0
        val registration = Registration { calls++; throw IllegalArgumentException("close") }
        assertNotNull(closeResources(null, registration))
        assertNull(closeResources(null, registration))
        assertEquals(1, calls)
    }
    @Test fun stagingClosesInputOnFailure() {
        val target = temp.newFile()
        var closed = false
        val input = object : java.io.ByteArrayInputStream(ByteArray(32)) {
            override fun close() { closed = true }
        }
        try {
            stageFile(input, target, 4)
            fail("copy must stop at size limit")
        } catch (e: ReviewFailure) {
            assertEquals(Verdict.OVERSIZE, e.verdict)
        }
        assertTrue(closed)
        assertEquals(0L, target.length())
    }
    @Test fun paymentStates() {
        assertEquals(NfcState.ABSENT, nfcState(false, null))
        assertEquals(NfcState.OFF, nfcState(true, false))
        assertEquals(NfcState.ON, nfcState(true, true))
        assertEquals(NfcState.UNKNOWN, nfcState(true, null))
    }
    @Test fun slotReasons() {
        assertEquals(SlotStatus.EMULATOR, slotStatus(true, false, "", false))
        assertEquals(SlotStatus.SINGLE, slotStatus(false, false, "", false))
        assertEquals(SlotStatus.UNKNOWN, slotStatus(false, true, "", false))
        assertEquals(SlotStatus.UNKNOWN, slotStatus(false, false, "", false, reported = false))
        assertEquals(SlotStatus.NO_TOOL, slotStatus(false, true, "_a", true))
        assertEquals(SlotStatus.VALID, slotStatus(false, true, "_b", false))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [28])
class LedgerTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun recreationDoesNotReplayOrOverwrite() {
        val file = File(temp.root, "last")
        val old = OperationLedger(file)
        assertTrue(old.start())
        assertFalse(old.start())
        old.advance(Checkpoint.INPUT)
        val fresh = OperationLedger(file)
        val pending = checkNotNull(fresh.pending())
        assertEquals(Checkpoint.INPUT, pending.step)
        assertFalse(fresh.start())
        assertFalse(fresh.acknowledge(pending.copy(time = 1)))
        assertTrue(fresh.acknowledge(pending))
        assertTrue(fresh.start())
        fresh.finish(true, true)
        assertNull(OperationLedger(file).pending())
    }
    @Test fun partialWriteIsNotSuccess() {
        val ledger = OperationLedger(File(temp.root, "last"))
        assertTrue(ledger.start())
        ledger.advance(Checkpoint.WRITTEN)
        ledger.finish(true, false)
        assertEquals(Checkpoint.WRITTEN, ledger.pending()?.step)
        assertFalse(ledger.start())
    }
    @Test fun brokenRecordRequiresExplicitDecision() {
        val file = temp.newFile()
        file.writeText("?")
        val ledger = OperationLedger(file)
        assertEquals(Checkpoint.UNKNOWN, ledger.pending()?.step)
        assertFalse(ledger.start())
    }
}
