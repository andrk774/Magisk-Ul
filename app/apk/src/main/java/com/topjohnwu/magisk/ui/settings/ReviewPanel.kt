package com.topjohnwu.magisk.ui.settings

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.os.Build
import android.os.StatFs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.topjohnwu.magisk.core.BuildConfig
import com.topjohnwu.magisk.core.R
import com.topjohnwu.magisk.ui.DisplayOptions
import com.topjohnwu.magisk.ui.DisplayStore
import com.topjohnwu.magisk.ui.LocalDisplayOptions
import com.topjohnwu.magisk.ui.component.*
import com.topjohnwu.magisk.ui.log.digestFile
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ReviewPanel() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val resolver = context.contentResolver
    val store = remember(context) { DisplayStore(context) }
    val options = LocalDisplayOptions.current
    var backupEnabled by remember(store) { mutableStateOf(store.backupEnabled) }
    val scope = rememberCoroutineScope()
    val auth = rememberBiometricAuth()
    var open by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<DisplayOptions?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var cleanup by remember { mutableStateOf(false) }
    var hash by remember { mutableStateOf("") }
    var expected by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(false) }
    var monitor by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }

    fun runJob(job: suspend CoroutineScope.() -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                job()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = resources.getString(R.string.review_failed)
            } finally {
                busy = false
            }
        }
    }

    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) runJob {
            val snapshot = options.encode()
            withContext(Dispatchers.IO) {
                checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(snapshot) }
            }
            message = resources.getString(R.string.review_saved)
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runJob {
            pending = withContext(Dispatchers.IO) {
                val text = checkNotNull(resolver.openInputStream(uri)).bufferedReader().use { reader ->
                    buildString {
                        while (length <= 80) {
                            val c = reader.read()
                            if (c < 0) break
                            append(c.toChar())
                        }
                    }
                }
                checkNotNull(DisplayOptions.decode(text))
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runJob {
            hash = ""
            expected = ""
            hash = withContext(Dispatchers.IO) {
                checkNotNull(resolver.openInputStream(uri)).use { input ->
                    digestFile(input) { ensureActive() }
                }
            }
        }
    }
    SettingsArrow(title = stringResource(R.string.review_title)) { open = !open }
    if (!open) return
    Column(Modifier.padding(horizontal = 12.dp)) {
        SettingsSwitch(stringResource(R.string.review_black), options.black) {
            store.apply(options.copy(black = it))
        }
        SettingsSwitch(stringResource(R.string.review_contrast), options.contrast) {
            store.apply(options.copy(contrast = it))
        }
        SettingsSwitch(stringResource(R.string.review_motion), options.reducedMotion) {
            store.apply(options.copy(reducedMotion = it))
        }
        SettingsSwitch(stringResource(R.string.review_compact), options.compactHome) {
            store.apply(options.copy(compactHome = it))
        }
        SettingsDropdown(stringResource(R.string.review_size), listOf("100%", "110%", "120%"), options.textSize) {
            store.apply(options.copy(textSize = it))
        }
        HorizontalDivider()
        Text(stringResource(R.string.review_scope))
        SettingsSwitch(
            title = stringResource(R.string.review_android_backup),
            summary = stringResource(R.string.review_android_backup_summary),
            checked = backupEnabled,
        ) {
            store.setBackupEnabled(it)
            backupEnabled = store.backupEnabled
        }
        TextButton(enabled = !busy, onClick = { exporting = true }) {
            Text(stringResource(R.string.review_backup))
        }
        TextButton(enabled = !busy, onClick = { restore.launch(arrayOf("text/plain")) }) {
            Text(stringResource(R.string.review_restore))
        }
        TextButton(onClick = { history = !history }) { Text(stringResource(R.string.review_history)) }
        if (history) {
            if (store.history.isEmpty()) Text(stringResource(R.string.review_empty))
            store.history.forEachIndexed { index, old ->
                TextButton(onClick = { pending = old }) { Text("#" + (index + 1) + " · " + describe(old)) }
            }
        }
        HorizontalDivider()
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message)
        TextButton(enabled = !busy, onClick = { pick.launch(arrayOf("*/*")) }) {
            Text(stringResource(R.string.review_hash))
        }
        if (hash.isNotEmpty()) {
            SelectionContainer { Text(hash) }
            OutlinedTextField(
                value = expected,
                onValueChange = { expected = it.trim().take(128) },
                label = { Text(stringResource(R.string.review_expected)) },
                singleLine = true,
            )
            if (expected.isNotBlank()) {
                Text(stringResource(if (hash.equals(expected, true)) R.string.review_match else R.string.review_mismatch))
            }
        }
        SettingsSwitch(stringResource(R.string.review_monitor), monitor) { monitor = it }
        if (monitor) Diagnostics()
        TextButton(enabled = !busy, onClick = { cleanup = true }) { Text(stringResource(R.string.review_cleanup)) }
        SettingsSwitch(stringResource(R.string.review_help), help) { help = it }
        if (help) Text(stringResource(R.string.review_help_text))
        Spacer(Modifier.height(12.dp))
    }
    if (exporting) MagiskDialog(
        title = stringResource(com.topjohnwu.magisk.R.string.ul_backup_title),
        onDismissRequest = { exporting = false },
        confirmText = stringResource(R.string.review_backup),
        onConfirm = { exporting = false; backup.launch("magisk-display.txt") },
        dismissText = stringResource(android.R.string.cancel),
        onDismiss = { exporting = false },
        scrollable = true,
    ) {
        Text(stringResource(com.topjohnwu.magisk.R.string.ul_scope) + "\n\n" + describe(options))
    }
    pending?.let { candidate ->
        MagiskDialog(
            title = stringResource(R.string.review_restore),
            onDismissRequest = { pending = null },
            confirmText = stringResource(android.R.string.ok),
            onConfirm = {
                pending = null
                auth(force = true) { store.apply(candidate) }
            },
            dismissText = stringResource(android.R.string.cancel),
            onDismiss = { pending = null },
            scrollable = true,
        ) {
            Text(stringResource(com.topjohnwu.magisk.R.string.ul_now) + "\n" + describe(options) +
                "\n\n" + stringResource(com.topjohnwu.magisk.R.string.ul_after) + "\n" + describe(candidate))
        }
    }
    if (cleanup) MagiskDialog(
        title = stringResource(R.string.review_cleanup),
        onDismissRequest = { cleanup = false },
        confirmText = stringResource(android.R.string.ok),
        onConfirm = {
            cleanup = false
            runJob {
                withContext(Dispatchers.IO) {
                    val cutoff = System.currentTimeMillis() - 30L * 86400000L
                    val dir = context.cacheDir
                    for (file in checkNotNull(dir.listFiles())) {
                        val version = file.name.removeSuffix(".md").toIntOrNull() ?: continue
                        if (file.name != "$version.md" || version >= BuildConfig.APP_VERSION_CODE) continue
                        if (file.isFile && file.lastModified() in 1L..cutoff && file.canonicalFile == file) {
                            check(file.delete())
                        }
                    }
                }
                message = resources.getString(R.string.review_finished)
            }
        },
        dismissText = stringResource(android.R.string.cancel),
        onDismiss = { cleanup = false }
    ) { Text(stringResource(R.string.review_cleanup_hint)) }
}

@Composable
private fun describe(options: DisplayOptions): String {
    val on = stringResource(R.string.enabled)
    val off = stringResource(R.string.disabled)
    return listOf(
        stringResource(R.string.review_black) to options.black,
        stringResource(R.string.review_contrast) to options.contrast,
        stringResource(R.string.review_motion) to options.reducedMotion,
        stringResource(R.string.review_compact) to options.compactHome,
    ).joinToString("\n") { it.first + " · " + if (it.second) on else off } +
        "\n" + stringResource(R.string.review_size) + " · " + (100 + options.textSize * 10) + "%"
}

@Composable
private fun Diagnostics() {
    val context = LocalContext.current
    val resources = LocalResources.current
    var free by remember { mutableLongStateOf(-1L) }
    var history by remember { mutableStateOf("") }
    var samples by remember { mutableStateOf(emptyList<Long>()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, resources) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            history = withContext(Dispatchers.IO) {
                if (Build.VERSION.SDK_INT < 30) return@withContext resources.getString(R.string.review_api)
                runCatching {
                    val am = context.getSystemService(ActivityManager::class.java)
                    val rows = am.getHistoricalProcessExitReasons(null, 0, 10)
                    rows.filter { it.reason == ApplicationExitInfo.REASON_CRASH ||
                        it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
                        it.reason == ApplicationExitInfo.REASON_ANR }.joinToString("\n") {
                        DateFormat.getDateTimeInstance().format(Date(it.timestamp)) + " · " +
                            if (it.reason == ApplicationExitInfo.REASON_ANR) "ANR" else resources.getString(R.string.review_crash)
                    }.ifEmpty { resources.getString(R.string.review_empty) }
                }.getOrElse { resources.getString(R.string.review_failed) }
            }
            while (true) {
                free = withContext(Dispatchers.IO) {
                    runCatching { StatFs(context.filesDir.path).availableBytes shr 20 }.getOrDefault(-1L)
                }
                val runtime = Runtime.getRuntime()
                samples = (samples + ((runtime.totalMemory() - runtime.freeMemory()) shr 20)).takeLast(24)
                delay(5000)
            }
        }
    }
    Text(Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE +
        " · API " + Build.VERSION.SDK_INT + "\n" + Build.SUPPORTED_ABIS.joinToString())
    if (free >= 0) Text(stringResource(R.string.review_space, free))
    if (free in 0L..499L) Text(stringResource(R.string.review_low), color = MaterialTheme.colorScheme.error)
    Text(stringResource(R.string.review_heap, samples.lastOrNull() ?: 0L))
    val peak = (samples.maxOrNull() ?: 1L).coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
        samples.forEach { value ->
            Box(Modifier.weight(1f).padding(horizontal = 1.dp).fillMaxHeight(value.toFloat() / peak)
                .background(MaterialTheme.colorScheme.primary))
        }
    }
    Text(stringResource(R.string.review_exits))
    Text(history)
}
