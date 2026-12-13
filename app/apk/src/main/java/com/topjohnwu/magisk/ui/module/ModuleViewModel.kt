package com.topjohnwu.magisk.ui.module

import android.content.Context
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.topjohnwu.magisk.arch.AsyncLoadViewModel
import com.topjohnwu.magisk.core.Const
import com.topjohnwu.magisk.core.Info
import com.topjohnwu.magisk.core.download.Subject
import com.topjohnwu.magisk.core.model.module.LocalModule
import com.topjohnwu.magisk.core.model.module.OnlineModule
import com.topjohnwu.magisk.core.utils.TextHolder
import com.topjohnwu.magisk.core.utils.asText
import com.topjohnwu.magisk.ui.flash.FlashUtils
import com.topjohnwu.magisk.ui.navigation.Route
import com.topjohnwu.magisk.utils.asFlow
import com.topjohnwu.magisk.view.Notifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import com.topjohnwu.magisk.core.R as CoreR

data class ModuleItem(
    val module: LocalModule,
    val isEnabled: Boolean = module.enable,
    val isRemoved: Boolean = module.remove,
    val isUpdated: Boolean = module.updated,
    val updateInfo: OnlineModule? = null,
    private val zygiskEnabled: Boolean = Info.isZygiskEnabled,
    val duplicateId: Boolean = false,
    val stale: Boolean = false,
) {
    val showNotice: Boolean
    val showAction: Boolean
    val noticeText: TextHolder
    val updateReady get() = isEnabled && !isRemoved && !duplicateId && !stale &&
        !showNotice && module.canCheckUpdates &&
        updateInfo != null && updateInfo.versionCode > module.versionCode

    fun readFlags() = copy(
        isEnabled = module.enable,
        isRemoved = module.remove,
        isUpdated = module.updated,
    )

    init {
        val isZygisk = module.isZygisk
        val riruConflict = zygiskEnabled && module.isRiru
        val zygiskUnloaded = isZygisk && module.zygiskUnloaded

        showNotice = zygiskUnloaded || riruConflict || (!zygiskEnabled && isZygisk)
        showAction = module.hasAction && !showNotice
        noticeText =
            when {
                zygiskUnloaded -> CoreR.string.zygisk_module_unloaded.asText()
                riruConflict -> CoreR.string.suspend_text_riru.asText(CoreR.string.zygisk.asText())
                else -> CoreR.string.suspend_text_zygisk.asText(CoreR.string.zygisk.asText())
            }
    }
}

@Parcelize
class OnlineModuleSubject(
    override val module: OnlineModule,
    override val autoLaunch: Boolean,
    override val notifyId: Int = Notifications.nextId(),
) : Subject.Module() {
    override fun pendingIntent(context: Context) = FlashUtils.installIntent(context, file, notifyId)
}

class ModuleViewModel : AsyncLoadViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val modules: List<ModuleItem> = emptyList(),
    ) {
        fun withFlags(flags: ModuleItem) = copy(
            modules = modules.map { item ->
                if (item.module === flags.module) flags.copy(updateInfo = item.updateInfo, stale = item.stale) else item
            }
        )

        // A reload creates fresh LocalModule instances, even if directory names are reused.
        fun withUpdates(results: Map<LocalModule, OnlineModule?>) = copy(
            modules = modules.map { item ->
                if (item.module in results) item.copy(
                    updateInfo = results[item.module] ?: item.updateInfo,
                    stale = results[item.module] == null
                ) else item
            }
        )
    }

    private val scanLock = Mutex()
    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            Info.isConnected.asFlow().collect {
                startLoading()
            }
        }
    }

    override suspend fun doLoadWork() {
        val modules = try {
            scanLock.withLock {
                val previous = _uiState.value.modules.associateBy { it.module.base.name }
                val loaded = withContext(Dispatchers.IO) {
                    if (!Info.env.isActive || !LocalModule.loaded()) return@withContext emptyList()
                    val installed = LocalModule.installed()
                    val counts = installed.groupingBy { it.id }.eachCount()
                    installed.map { module ->
                        val cached = previous[module.base.name]
                            ?.takeIf { module.hasSameUpdateSource(it.module) }
                            ?.updateInfo
                        ModuleItem(module, updateInfo = cached, duplicateId = counts.getValue(module.id) > 1,
                            stale = cached != null)
                    }
                }
                _uiState.value = UiState(loading = false, modules = loaded)
                loaded
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _uiState.value = UiState(loading = false)
            showToast(CoreR.string.review_failed)
            return
        }
        // A slow update server must not block changes to the local list.
        if (modules.isNotEmpty()) loadUpdateInfo(modules)
    }

    private suspend fun loadUpdateInfo(modules: List<ModuleItem>) {
        // StateFlow may retry its update lambda. Do network I/O only once per scan.
        withContext(Dispatchers.IO) {
            for (batch in modules.filter { it.module.canCheckUpdates && !it.duplicateId }.chunked(4)) {
                val results = coroutineScope {
                    batch.map { async { it.module to it.module.fetchUpdate() } }.awaitAll().toMap()
                }
                _uiState.update { it.withUpdates(results) }
            }
        }
    }

    fun confirmLocalInstall(uri: Uri) {
        navigateTo(Route.Flash(Const.Value.FLASH_ZIP, uri.toString()))
    }

    fun runAction(dir: String, name: String) {
        navigateTo(Route.Action(dir, name))
    }

    fun toggleEnabled(item: ModuleItem) {
        changeFlag(item, { it.enable = !item.isEnabled }, { it.isEnabled != item.isEnabled })
    }

    fun toggleRemove(item: ModuleItem) {
        changeFlag(item, { it.remove = !item.isRemoved }, { it.isRemoved != item.isRemoved })
    }

    private fun changeFlag(
        item: ModuleItem,
        write: (LocalModule) -> Unit,
        confirmed: (ModuleItem) -> Boolean,
    ) {
        viewModelScope.launch {
            try {
                scanLock.withLock {
                    // Do not apply a click on an old card to a replacement in the same directory.
                    if (_uiState.value.modules.none { it.module === item.module }) return@withLock
                    val flags = withContext(Dispatchers.IO) {
                        write(item.module)
                        item.readFlags()
                    }
                    _uiState.update { state -> state.withFlags(flags) }
                    if (!confirmed(flags)) showToast(CoreR.string.review_failed)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showToast(CoreR.string.review_failed)
                reload()
            }
        }
    }
}
