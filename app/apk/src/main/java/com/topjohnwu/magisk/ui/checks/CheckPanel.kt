package com.topjohnwu.magisk.ui.checks

import androidx.core.content.edit
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.topjohnwu.magisk.R
import com.topjohnwu.magisk.core.checks.PackageReview
import com.topjohnwu.magisk.core.BuildConfig
import com.topjohnwu.magisk.core.Config
import com.topjohnwu.magisk.core.Info
import com.topjohnwu.magisk.utils.asFlow
import com.topjohnwu.magisk.core.di.ServiceLocator
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

internal fun Context.openSystem(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.ul_unknown, Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(this, R.string.ul_unknown, Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun FileChecks() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<Job?>(null) }
    var apk by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && busy == null) {
            message = ""
            busy = scope.launch {
                try { message = reviewOnly(context, uri, apk) }
                finally { busy = null }
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { open = !open }) { Text(stringResource(R.string.ul_tools)) }
        if (open) {
            HorizontalDivider()
            if (busy != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.ul_verifying))
                TextButton(onClick = { busy?.cancel() }) { Text(stringResource(android.R.string.cancel)) }
            } else {
                for (mode in listOf(true, false)) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { apk = mode; pick.launch(arrayOf("*/*")) }
                    ) { Text(stringResource(if (mode) R.string.ul_apk else R.string.ul_zip)) }
                }
            }
            if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { context.openSystem(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)) }) {
                Text(stringResource(R.string.ul_permissions))
            }
            HorizontalDivider()
            PaymentHelp()
        }
    }
}

enum class NfcState { ABSENT, OFF, ON, UNKNOWN }

fun nfcState(hasFeature: Boolean, enabled: Boolean?) = when {
    !hasFeature -> NfcState.ABSENT
    enabled == null -> NfcState.UNKNOWN
    enabled -> NfcState.ON
    else -> NfcState.OFF
}

@Composable
private fun PaymentHelp() {
    val context = LocalContext.current
    var state by remember { mutableStateOf(NfcState.UNKNOWN) }
    var service by rememberSaveable { mutableIntStateOf(0) }
    var stage by rememberSaveable { mutableIntStateOf(0) }
    val services = listOf("Google Wallet", "Mir Pay", "СБПэй")
    val actions = listOf(R.string.ul_contactless, R.string.ul_qr, R.string.ul_launch)
    LifecycleResumeEffect(Unit) {
        state = try {
            val feature = context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC)
            nfcState(feature, if (feature) context.getSystemService(NfcManager::class.java)?.defaultAdapter?.isEnabled else null)
        } catch (_: RuntimeException) { NfcState.UNKNOWN }
        onPauseOrDispose { }
    }
    Text(stringResource(R.string.ul_pay), style = MaterialTheme.typography.titleMedium)
    Choice(services, service) { service = it; stage = if (it == 2) 1 else 0 }
    Choice(actions.map { stringResource(it) }, stage) { stage = it }
    val message = when (stage) {
        1 -> R.string.ul_qr_help
        2 -> R.string.ul_pay_help
        else -> when (state) {
            NfcState.ABSENT -> R.string.ul_nfc_absent
            NfcState.OFF -> R.string.ul_nfc_off
            NfcState.ON -> R.string.ul_nfc_on
            NfcState.UNKNOWN -> R.string.ul_unknown
        }
    }
    Text(stringResource(message))
    if (stage == 0 && state in setOf(NfcState.ON, NfcState.OFF)) {
        TextButton(onClick = { context.openSystem(Intent(Settings.ACTION_NFC_SETTINGS)) }) {
            Text(stringResource(R.string.ul_nfc_settings))
        }
    }
    Text(services[service] + " · Android " + Build.VERSION.RELEASE + " · " + stringResource(actions[stage]),
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    Text(stringResource(R.string.ul_pay_hint), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Choice(items: List<String>, selected: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(items[selected] + "  ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEachIndexed { index, label ->
                DropdownMenuItem(text = { Text(if (selected == index) "✓  $label" else label) },
                    onClick = { onChange(index); open = false })
            }
        }
    }
}

private const val TEST_KEY = "1665c97ce74984b7f6dfd97c837eba2c8db7aef385699e79b9e4f18a976f132b"

@Composable
fun BuildIdentity() {
    val context = LocalContext.current
    var details by rememberSaveable { mutableStateOf(false) }
    val custom = Config.updateChannel == Config.Value.CUSTOM_CHANNEL && Config.customChannelUrl.startsWith("https://", ignoreCase = true)
    var signer by remember { mutableStateOf("") }
    var news by remember { mutableStateOf("") }
    var checked by remember { mutableLongStateOf(0L) }
    LaunchedEffect(context) {
        signer = withContext(Dispatchers.IO) {
            try { PackageReview.installed(context).sorted().joinToString() }
            catch (_: Exception) { "" }
        }
    }
    val connected by remember { Info.isConnected.asFlow() }.collectAsState(initial = false)
    LaunchedEffect(connected, Config.updateChannel) {
        val prefs = withContext(Dispatchers.IO) {
            context.getSharedPreferences("upstream-news", Context.MODE_PRIVATE)
        }
        val suffix = Config.updateChannel.toString()
        val cached = withContext(Dispatchers.IO) {
            prefs.getString("tag$suffix", "").orEmpty() to prefs.getLong("time$suffix", 0L)
        }
        news = cached.first
        checked = cached.second
        if (connected == true) {
            val item = withContext(Dispatchers.IO) { ServiceLocator.networkService.originalNews() }
            if (item != null && item.version.isNotBlank()) {
                news = item.version.take(50)
                checked = System.currentTimeMillis()
                prefs.edit {
                    putString("tag$suffix", news)
                    putLong("time$suffix", checked)
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.ul_origin), style = MaterialTheme.typography.titleMedium)
        if (signer == TEST_KEY) Text(stringResource(R.string.ul_test_signer), color = MaterialTheme.colorScheme.error)
        Text(stringResource(if (custom) R.string.ul_feed_custom else R.string.ul_feed_none),
            style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.ul_upstream, news.ifBlank { stringResource(R.string.ul_unknown) }),
            style = MaterialTheme.typography.bodySmall)
        if (checked > 0) Text(stringResource(R.string.ul_last,
            DateFormat.getDateTimeInstance().format(Date(checked))), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { details = !details }) { Text(stringResource(R.string.ul_build)) }
        if (details) {
            Text(context.packageName + " · " + BuildConfig.APP_VERSION_CODE)
            Text(stringResource(R.string.ul_other_signer, signer.ifBlank { "—" }))
            Text(stringResource(R.string.ul_slot, slotLabel()))
            Text(stringResource(R.string.ul_local_source))
        }
    }
}
