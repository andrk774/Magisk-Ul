package com.topjohnwu.magisk.ui.checks

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.topjohnwu.magisk.R
import com.topjohnwu.magisk.core.Info
import com.topjohnwu.magisk.core.checks.*
import com.topjohnwu.magisk.core.di.ServiceLocator
import com.topjohnwu.magisk.core.ktx.getProperty
import com.topjohnwu.magisk.core.model.su.SuPolicy
import com.topjohnwu.magisk.ui.superuser.PolicyItem
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*

enum class SlotStatus { EMULATOR, SINGLE, UNKNOWN, NO_TOOL, VALID }

fun slotStatus(emulator: Boolean, ab: Boolean, suffix: String, noTool: Boolean, reported: Boolean = true) = when {
    emulator -> SlotStatus.EMULATOR
    !reported -> SlotStatus.UNKNOWN
    !ab && suffix.isBlank() -> SlotStatus.SINGLE
    !ab || suffix !in setOf("_a", "_b") -> SlotStatus.UNKNOWN
    noTool -> SlotStatus.NO_TOOL
    else -> SlotStatus.VALID
}

@Composable
fun slotLabel(): String {
    val noTool by OperationState.bootUnavailable.collectAsState()
    val expectsAB = remember { getProperty("ro.build.ab_update", "") == "true" }
    val state = slotStatus(Info.isEmulator, Info.isAB || expectsAB, Info.slot, noTool, Info.slotsReported)
    return when (state) {
        SlotStatus.EMULATOR -> stringResource(R.string.ul_ab_emulator)
        SlotStatus.SINGLE -> stringResource(R.string.ul_ab_none)
        SlotStatus.UNKNOWN -> stringResource(R.string.ul_ab_unknown)
        SlotStatus.NO_TOOL -> stringResource(R.string.ul_ab_tool)
        SlotStatus.VALID -> Info.slot
    }
}

@Composable
fun StatusDialogs() {
    val scope = rememberCoroutineScope()
    val pending by OperationState.interrupted.collectAsState()
    val blocked by PackageReview.lastRejection.collectAsState()
    val app = LocalContext.current.applicationContext
    LaunchedEffect(app) {
        withContext(Dispatchers.IO) {
            OperationState.refresh()
            // A process death can skip finally. Only delete our expired review copies.
            val expired = System.currentTimeMillis() - 24L * 60 * 60 * 1000
            java.io.File(app.cacheDir, "ul-inspection").listFiles()?.forEach { f ->
                if (f.isFile && f.name.startsWith("check-") && f.lastModified() in 1L..expired) f.delete()
            }
        }
    }
    val current = pending
    if (current != null) {
        val label = when (current.step) {
            Checkpoint.START -> R.string.ul_checkpoint_start
            Checkpoint.INPUT -> R.string.ul_checkpoint_input
            Checkpoint.PREPARED -> R.string.ul_checkpoint_image
            Checkpoint.WRITTEN -> R.string.ul_checkpoint_written
            Checkpoint.UNKNOWN -> R.string.ul_unknown
        }
        val reminder by OperationState.reminder.collectAsState()
        var postponed by remember(current, reminder) { mutableStateOf(false) }
        if (!postponed) AlertDialog(
            onDismissRequest = { postponed = true },
            title = { Text(stringResource(R.string.ul_recovery)) },
            text = { Text(stringResource(R.string.ul_recovery_body, stringResource(label),
                if (current.time > 0) DateFormat.getDateTimeInstance().format(Date(current.time)) else "—",
                slotLabel())) },
            confirmButton = { TextButton(onClick = {
                scope.launch(Dispatchers.IO) {
                    OperationState.ledger.acknowledge(current)
                    OperationState.refresh()
                }
            }) { Text(stringResource(R.string.ul_ack)) } },
            dismissButton = { TextButton(onClick = { postponed = true }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
    blocked?.let { reason ->
        AlertDialog(onDismissRequest = { PackageReview.lastRejection.value = null },
            text = { Text(stringResource(verdictLabel(reason))) },
            confirmButton = { TextButton(onClick = { PackageReview.lastRejection.value = null }) {
                Text(stringResource(android.R.string.ok))
            } })
    }
}

@Composable
fun PermissionSummary(items: List<PolicyItem>) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (items.size > 1 || items.any { it.isSharedUid }) {
            Text(stringResource(R.string.ul_shared), color = MaterialTheme.colorScheme.error)
        }
        for (item in items) key(item.packageName, item.uid) {
            val since by produceState<Long?>(null, item.uid, item.packageName) {
                value = withContext(Dispatchers.IO) {
                    try {
                        val first = context.packageManager.getPackageInfo(item.packageName, 0).firstInstallTime
                        ServiceLocator.sulogDB.latestRequest(item.uid, item.packageName,
                            maxOf(first, System.currentTimeMillis() - 14L * 86400000L))
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { null }
                }
            }
            Text(item.packageName, style = MaterialTheme.typography.labelLarge)
            Text(stringResource(when (item.policyValue) {
                SuPolicy.ALLOW -> R.string.ul_su_allow
                SuPolicy.DENY -> R.string.ul_su_deny
                SuPolicy.QUERY -> R.string.ul_su_query
                SuPolicy.RESTRICT -> R.string.ul_su_restrict
                else -> R.string.ul_su_unknown
            }))
            val time = since
            Text(if (time == null) stringResource(R.string.ul_no_history)
                else stringResource(R.string.ul_last_use, DateFormat.getDateTimeInstance().format(Date(time))),
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = {
                context.openSystem(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", item.packageName, null)))
            }) { Text(stringResource(R.string.ul_permissions)) }
        }
    }
}
