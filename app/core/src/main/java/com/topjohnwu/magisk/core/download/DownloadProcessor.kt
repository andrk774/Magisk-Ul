package com.topjohnwu.magisk.core.download

import android.net.Uri
import com.topjohnwu.magisk.core.checks.PackageReview
import com.topjohnwu.magisk.core.checks.ReviewFailure
import com.topjohnwu.magisk.core.checks.Verdict
import com.topjohnwu.magisk.core.checks.stageFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import com.topjohnwu.magisk.core.ktx.copyAll
import com.topjohnwu.magisk.core.ktx.copyAndClose
import com.topjohnwu.magisk.core.ktx.withInOut
import com.topjohnwu.magisk.core.ktx.writeTo
import com.topjohnwu.magisk.core.utils.MediaStoreUtils.outputStream
import com.topjohnwu.magisk.utils.APKInstall
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.InputStream
import java.io.OutputStream

class DownloadProcessor(notifier: DownloadNotifier) : DownloadNotifier by notifier {

    suspend fun handle(stream: InputStream, subject: Subject) {
        when (subject) {
            is Subject.App -> handleApp(stream, subject)
            is Subject.Module -> handleModule(stream, subject.file)
            else -> stream.copyAndClose(subject.file.outputStream())
        }
    }

    suspend fun handleApp(stream: InputStream, subject: Subject.App) {
        val job = currentCoroutineContext()
        stream.use { raw ->
            val file = File.createTempFile("ul-review-", ".apk", context.cacheDir)
            try {
                stageFile(raw, file, 512L * 1024 * 1024) { job.ensureActive() }
                val verdict = PackageReview.verify(context, file)
                if (verdict != Verdict.MATCH && verdict != Verdict.ROTATION) throw ReviewFailure(verdict)
                job.ensureActive()
                file.inputStream().copyAndClose(subject.file.outputStream())
                val session = APKInstall.startSession(context)
                file.inputStream().copyAndClose(session.openStream(context))
                subject.intent = session.waitIntent()
            } finally {
                file.delete()
            }
        }
    }

    suspend fun handleModule(src: InputStream, file: Uri) {
        val tmp = File.createTempFile("ul-module-", ".zip", context.cacheDir)
        try {
            // First download the entire zip into cache so we can process it
            val job = currentCoroutineContext()
            stageFile(src, tmp, com.topjohnwu.magisk.core.checks.ModuleReviewer.MAX_INPUT) { job.ensureActive() }

            val input = ZipFile.Builder().setFile(tmp).get()
            val output = ZipArchiveOutputStream(file.outputStream())
            withInOut(input, output) { zin, zout ->
                zout.putArchiveEntry(ZipArchiveEntry("META-INF/"))
                zout.closeArchiveEntry()
                zout.putArchiveEntry(ZipArchiveEntry("META-INF/com/"))
                zout.closeArchiveEntry()
                zout.putArchiveEntry(ZipArchiveEntry("META-INF/com/google/"))
                zout.closeArchiveEntry()
                zout.putArchiveEntry(ZipArchiveEntry("META-INF/com/google/android/"))
                zout.closeArchiveEntry()

                zout.putArchiveEntry(ZipArchiveEntry("META-INF/com/google/android/update-binary"))
                context.assets.open("module_installer.sh").use { it.copyAll(zout) }
                zout.closeArchiveEntry()

                zout.putArchiveEntry(ZipArchiveEntry("META-INF/com/google/android/updater-script"))
                zout.write("#MAGISK\n".toByteArray())
                zout.closeArchiveEntry()

                // Then simply copy all entries to output
                zin.copyRawEntries(zout) { entry -> !entry.name.startsWith("META-INF") }
            }
        } finally {
            tmp.delete()
        }
    }
}
