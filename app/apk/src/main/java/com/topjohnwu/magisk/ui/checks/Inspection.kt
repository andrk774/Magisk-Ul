package com.topjohnwu.magisk.ui.checks

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import android.widget.Toast
import androidx.core.net.toUri
import com.topjohnwu.magisk.R
import com.topjohnwu.magisk.core.checks.*
import com.topjohnwu.magisk.ui.component.ConfirmDialogHandle
import com.topjohnwu.magisk.ui.component.ConfirmResult
import java.io.File
import kotlinx.coroutines.*

fun verdictLabel(value: Verdict) = when (value) {
    Verdict.MATCH -> R.string.ul_match
    Verdict.ROTATION -> R.string.ul_rotated
    Verdict.FOREIGN_PACKAGE -> R.string.ul_foreign
    Verdict.FOREIGN_SIGNER -> R.string.ul_signer
    Verdict.INVALID -> R.string.ul_invalid
    Verdict.NO_SPACE -> R.string.ul_space
    Verdict.OVERSIZE -> R.string.ul_limit
    Verdict.IO -> R.string.ul_io
}

private fun errorLabel(e: Exception) = when (e) {
    is ZipFailure -> when (e.reason) {
        ZipProblem.MISSING -> R.string.ul_missing
        ZipProblem.BROKEN -> R.string.ul_broken
        ZipProblem.AMBIGUOUS -> R.string.ul_ambiguous
        ZipProblem.INVALID -> R.string.ul_prop
        ZipProblem.LIMIT -> R.string.ul_limit
        ZipProblem.SPACE -> R.string.ul_space
    }
    is ReviewFailure -> verdictLabel(e.verdict)
    is java.io.IOException -> if ((e.cause as? android.system.ErrnoException)?.errno ==
        android.system.OsConstants.ENOSPC) R.string.ul_space else R.string.ul_io
    else -> R.string.ul_io
}

private suspend fun <T> inspect(
    context: Context, uri: Uri, apk: Boolean, error: (Int) -> T,
    result: suspend (String, File) -> T, keep: (T) -> Boolean
): T {
    var file: File? = null
    var transferred = false
    try {
        val text = withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, "ul-inspection")
            check(folder.isDirectory || folder.mkdirs() || folder.isDirectory)
            if (reviewBudget(folder) == 0L) throw ReviewFailure(Verdict.NO_SPACE)
            val copy = File.createTempFile("check-", if (apk) ".apk" else ".zip", folder)
            file = copy
            val job = currentCoroutineContext()
            val input = checkNotNull(context.contentResolver.openInputStream(uri))
            stageFile(input, copy, ModuleReviewer.MAX_INPUT) { job.ensureActive() }
            if (apk) return@withContext context.getString(verdictLabel(PackageReview.verify(context, copy)))
            val review = ModuleReviewer.review(copy, reviewBudget(folder)) { job.ensureActive() }
            val display = context.getString(R.string.ul_report,
                review.name, review.id, review.author, review.version, review.versionCode?.toString() ?: "—",
                Formatter.formatFileSize(context, review.bytes), Formatter.formatFileSize(context, review.expanded))
            if (review.versionCode == null) display + "\n" + context.getString(R.string.ul_version_missing)
            else display
        }
        return result(text, checkNotNull(file)).also { transferred = keep(it) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        return error(errorLabel(e))
    } finally {
        if (!transferred) withContext(NonCancellable + Dispatchers.IO) { file?.delete() }
    }
}

suspend fun reviewOnly(context: Context, uri: Uri, apk: Boolean): String =
    inspect(context, uri, apk, { context.getString(it) }, { text, _ -> text }, { false })

suspend fun confirmModule(context: Context, uri: Uri, dialog: ConfirmDialogHandle, title: String): Uri? =
    inspect<Uri?>(context, uri, false, {
        Toast.makeText(context, it, Toast.LENGTH_LONG).show()
        null
    }, { text, file ->
        if (dialog.awaitConfirm(title, text) == ConfirmResult.Confirmed) file.toUri() else null
    }, { it != null })
