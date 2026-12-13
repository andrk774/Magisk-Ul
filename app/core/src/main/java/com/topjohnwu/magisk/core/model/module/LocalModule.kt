package com.topjohnwu.magisk.core.model.module

import com.topjohnwu.magisk.core.Const
import com.topjohnwu.magisk.core.di.ServiceLocator
import com.topjohnwu.magisk.core.utils.RootUtils
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.nio.ExtendedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

// One instance represents one scan. A directory can contain different metadata on reload.
class LocalModule(
    val base: ExtendedFile,
    properties: List<String> = readProperties(base),
) : Module() {
    override var id: String = ""
    override var name: String = ""
    override var version: String = ""
    override var versionCode: Int = -1
    var author: String = ""
        private set
    var description: String = ""
        private set
    var updateUrl: String = ""
        private set

    init {
        parseProps(properties)
        if (id.isEmpty()) id = base.name
        if (name.isEmpty()) name = id
    }

    private val removeFile = base.getChildFile("remove")
    private val disableFile = base.getChildFile("disable")
    private val updateFile = base.getChildFile("update")
    val zygiskFolder = base.getChildFile("zygisk")

    val updated get() = updateFile.exists()
    val isRiru = (id == "riru-core") || base.getChildFile("riru").exists()
    val isZygisk = zygiskFolder.exists()
    val zygiskUnloaded = zygiskFolder.getChildFile("unloaded").exists()
    val hasAction = base.getChildFile("action.sh").exists()

    var enable: Boolean
        get() = !disableFile.exists()
        set(enable) {
            if (enable) {
                disableFile.delete()
                Shell.cmd("copy_preinit_files").submit()
            } else {
                disableFile.createNewFile()
                Shell.cmd("copy_preinit_files").submit()
            }
        }

    var remove: Boolean
        get() = removeFile.exists()
        set(remove) {
            if (remove) {
                if (updateFile.exists()) return
                removeFile.createNewFile()
                Shell.cmd("copy_preinit_files").submit()
            } else {
                removeFile.delete()
                Shell.cmd("copy_preinit_files").submit()
            }
        }

    private fun parseProps(props: List<String>) {
        for (line in props) {
            val separator = line.indexOf('=')
            if (separator < 1) continue
            val key = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()

            when (key) {
                "id" -> id = value
                "name" -> name = value
                "version" -> version = value
                "versionCode" -> versionCode = value.toIntOrNull()?.takeIf { it >= 0 } ?: -1
                "author" -> author = value
                "description" -> description = value
                "updateJson" -> updateUrl = value
            }
        }
    }

    val canCheckUpdates get() = versionCode >= 0 && updateUrl.isNotBlank()

    fun hasSameUpdateSource(other: LocalModule): Boolean =
        canCheckUpdates && base == other.base && id == other.id && name == other.name &&
            versionCode == other.versionCode && version == other.version && updateUrl == other.updateUrl

    suspend fun fetchUpdate(): OnlineModule? {
        if (!canCheckUpdates) return null
        return try {
            val json = ServiceLocator.networkService.fetchModuleJson(updateUrl)
            OnlineModule(this, json)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The URL and the JSON come from the module, so anything can be wrong with them,
            // e.g. a malformed URL makes Retrofit throw IllegalArgumentException
            Timber.w(e)
            null
        }
    }

    companion object {
        private fun readProperties(base: ExtendedFile): List<String> = try {
            Shell.cmd("dos2unix < $base/module.prop").exec().out
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e)
            emptyList()
        }

        fun loaded() = RootUtils.fs.getFile(Const.MODULE_PATH).exists()

        suspend fun installed() = withContext(Dispatchers.IO) {
            RootUtils.fs.getFile(Const.MODULE_PATH)
                .listFiles()
                .orEmpty()
                .filter { !it.isFile && !it.isHidden }
                .map { LocalModule(it) }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
        }
    }
}
