package com.topjohnwu.magisk.ui.log

import android.system.Os
import androidx.lifecycle.viewModelScope
import com.topjohnwu.magisk.arch.AsyncLoadViewModel
import com.topjohnwu.magisk.core.BuildConfig
import com.topjohnwu.magisk.core.Info
import com.topjohnwu.magisk.core.R
import com.topjohnwu.magisk.core.ktx.timeFormatStandard
import com.topjohnwu.magisk.core.ktx.toTime
import com.topjohnwu.magisk.core.model.su.SuLog
import com.topjohnwu.magisk.core.repository.LogRepository
import com.topjohnwu.magisk.core.su.SuEvents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileInputStream

class LogViewModel(
    private val repo: LogRepository
) : AsyncLoadViewModel() {

    init {
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        viewModelScope.launch {
            SuEvents.logUpdated.debounce(500).collect { reload() }
        }
    }

    data class UiState(
        val loading: Boolean = true,
        val magiskLog: String = "",
        val magiskLogEntries: List<MagiskLogEntry> = emptyList(),
        val suLogs: List<SuLog> = emptyList(),
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()


    private val operations = Mutex()
    private var clearing = false

    override suspend fun doLoadWork() {
        operations.withLock {
            try {
                val raw = repo.fetchMagiskLogs()
                val su = if (Info.env.isActive) repo.fetchSuLogs() else emptyList()
                val entries = withContext(Dispatchers.Default) {
                    val context = currentCoroutineContext()
                    MagiskLogParser.parse(raw) { context.ensureActive() }
                }
                currentCoroutineContext().ensureActive()
                _uiState.value = UiState(false, raw, entries, su)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(loading = false) }
                showToast(R.string.log_operation_failed)
            }
        }
    }

    fun saveSummary(text: String, json: Boolean) {
        if (text.isBlank()) return
        val ext = if (json) "json" else "txt"
        saveLogFile("magisk_summary_${System.currentTimeMillis()}.$ext") { it.write(text) }
    }

    fun saveMagiskLog() {
        val magiskLogRaw = _uiState.value.magiskLog
        val filename = "magisk_log_%s.log".format(
            System.currentTimeMillis().toTime(timeFormatStandard))
        saveLogFile(filename) { file ->
            file.write("---Detected Device Info---\n\n")
            file.write("isAB=${Info.isAB}\n")
            file.write("isSAR=${Info.isSAR}\n")
            file.write("ramdisk=${Info.ramdisk}\n")
            val uname = Os.uname()
            file.write("kernel=${uname.sysname} ${uname.machine} ${uname.release} ${uname.version}\n")

            file.write("\n\n---System Properties---\n\n")
            ProcessBuilder("getprop").start()
                .inputStream.reader().use { it.copyTo(file) }

            file.write("\n\n---Environment Variables---\n\n")
            System.getenv().forEach { (key, value) -> file.write("${key}=${value}\n") }

            file.write("\n\n---System MountInfo---\n\n")
            FileInputStream("/proc/self/mountinfo").reader().use { it.copyTo(file) }

            file.write("\n---Magisk Logs---\n")
            file.write("${Info.env.versionString} (${Info.env.versionCode})\n\n")
            if (Info.env.isActive) file.write(magiskLogRaw)

            file.write("\n---Manager Logs---\n")
            file.write("${Info.appVersionName} (${BuildConfig.APP_VERSION_CODE})\n\n")
            ProcessBuilder("logcat", "-d").start()
                .inputStream.reader().use { it.copyTo(file) }
        }
    }

    fun clearMagiskLog() = clear(true)
    fun clearLog() = clear(false)

    private fun clear(magisk: Boolean) {
        if (clearing) return
        clearing = true
        viewModelScope.launch {
            try {
                operations.withLock {
                    if (magisk) check(repo.clearMagiskLogs()) else repo.clearLogs()
                    _uiState.update {
                        if (magisk) it.copy(magiskLog = "", magiskLogEntries = emptyList())
                        else it.copy(suLogs = emptyList())
                    }
                }
                showToast(R.string.logs_cleared)
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showToast(R.string.log_operation_failed)
            } finally {
                clearing = false
            }
        }
    }
}
