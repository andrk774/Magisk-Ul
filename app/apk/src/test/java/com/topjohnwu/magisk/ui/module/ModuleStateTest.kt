package com.topjohnwu.magisk.ui.module

import android.app.Application
import com.topjohnwu.magisk.core.model.module.LocalModule
import com.topjohnwu.magisk.core.model.module.OnlineModule
import com.topjohnwu.superuser.nio.FileSystemManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [28])
class ModuleStateTest {
    @get:Rule val temp = TemporaryFolder()
    private val url = "https://example.invalid/metadata?q=a=b"

    private fun local(vararg props: String): LocalModule {
        val path = FileSystemManager.getLocal().getFile(temp.root.absolutePath)
        return LocalModule(path, props.toList())
    }

    private fun sample(code: Int = 10) =
        local("id=test", "version=v$code", "versionCode=$code", "updateJson=$url")

    private fun row(module: LocalModule, zygisk: Boolean = false) =
        ModuleItem(module, zygiskEnabled = zygisk)

    private fun available(code: Int) =
        OnlineModule("test", "test", "v$code", code, "https://example.invalid/test.zip", "")

    @Test
    fun sameFolderPublishesNewVersionAndMetadata() {
        val state = MutableStateFlow(ModuleViewModel.UiState(false, listOf(row(sample()))))
        val newer = sample(11)
        state.value = state.value.copy(modules = listOf(row(newer)))
        assertSame(newer, state.value.modules.single().module)
        assertEquals("v11", state.value.modules.single().module.version)
        val changed = local("id=test", "version=v11", "versionCode=11", "author=New")
        state.value = state.value.copy(modules = listOf(row(changed)))
        assertEquals("New", state.value.modules.single().module.author)
    }

    @Test
    fun invalidCodeDoesNotDiscardFollowingFieldsOrAdvertiseAnUpdate() = runBlocking {
        for (value in listOf("bad", "", "2147483648", "-3")) {
            val m = local("versionCode=$value", "id=example", "author=Alice", "description=a=b", "updateJson=$url")
            assertEquals(-1, m.versionCode)
            assertEquals("example", m.name)
            assertEquals("Alice", m.author)
            assertEquals("a=b", m.description)
            assertEquals(url, m.updateUrl)
            assertFalse(m.canCheckUpdates)
            assertNull(m.fetchUpdate())
            assertFalse(row(m).copy(updateInfo = available(11)).updateReady)
        }
    }

    @Test
    fun whitespaceCommentsAndFallbacks() {
        val m = local("#id=ignored", "broken line", " versionCode = 0 ", "updateJson = $url ")
        assertEquals(temp.root.name, m.id)
        assertEquals(m.id, m.name)
        assertEquals(0, m.versionCode)
        assertTrue(m.canCheckUpdates)
        assertFalse(local("updateJson=$url").canCheckUpdates)
        assertFalse(local("versionCode=1", "updateJson= ").canCheckUpdates)
    }

    @Test
    fun riruWarningUsesParsedIdAndCurrentZygiskState() {
        val m = local("versionCode=bad", " id = riru-core ")
        assertTrue(m.isRiru)
        assertTrue(row(m, zygisk = true).showNotice)
        assertFalse(row(m).showNotice)
        assertFalse(row(sample(), zygisk = true).showNotice)
        temp.newFolder("riru")
        assertTrue(row(sample(), zygisk = true).showNotice)
    }

    @Test
    fun updateCacheIsBoundToTheInstalledModuleAndSource() {
        val m = sample()
        assertTrue(m.hasSameUpdateSource(sample()))
        assertFalse(m.hasSameUpdateSource(sample(11)))
        assertFalse(m.hasSameUpdateSource(local("id=test", "version=v10", "versionCode=10", "updateJson=$url-new")))
        assertFalse(m.hasSameUpdateSource(local("id=other", "version=v10", "versionCode=10", "updateJson=$url")))
    }

    @Test
    fun readBackReflectsActualFlagsAndPreservesConcurrentUpdate() {
        val original = row(sample())
        val state = ModuleViewModel.UiState(false, listOf(original.copy(updateInfo = available(12))))
        val rejected = original.copy(isEnabled = false, isRemoved = true).readFlags()
        assertTrue(rejected.isEnabled)
        assertFalse(rejected.isRemoved)
        temp.newFile("disable")
        temp.newFile("update")
        val changed = state.withFlags(original.readFlags()).modules.single()
        assertFalse(changed.isEnabled)
        assertTrue(changed.isUpdated)
        assertEquals(12, changed.updateInfo?.versionCode)
        val replacement = row(sample(11))
        assertSame(replacement, state.copy(modules = listOf(replacement)).withFlags(changed).modules.single())
    }

    @Test
    fun duplicateIdAndFailedRefreshCannotTriggerUpdates() {
        val m = sample()
        val active = row(m).copy(updateInfo = available(15))
        assertTrue(active.updateReady)
        assertFalse(active.copy(duplicateId = true).updateReady)
        val offline = ModuleViewModel.UiState(false, listOf(active)).withUpdates(mapOf(m to null))
        assertTrue(offline.modules.single().stale)
        assertFalse(offline.modules.single().updateReady)
        assertFalse(offline.withFlags(active).modules.single().updateReady)
        assertTrue(offline.withUpdates(mapOf(m to available(16))).modules.single().updateReady)
    }

    @Test
    fun lateResponseCannotChangeNewScanOrUndoCurrentUiChanges() {
        val old = sample()
        val current = sample(11)
        val item = row(current).copy(isEnabled = false)
        val state = ModuleViewModel.UiState(false, listOf(item))
        val stale = state.withUpdates(mapOf(old to available(15)))
        assertNull(stale.modules.single().updateInfo)
        val latest = state.withUpdates(mapOf(current to available(12))).modules.single()
        assertEquals(12, latest.updateInfo?.versionCode)
        assertFalse(latest.updateReady)
        assertFalse(latest.isEnabled)
        assertTrue(latest.copy(isEnabled = true).updateReady)
        assertFalse(latest.copy(isEnabled = true, isRemoved = true).updateReady)
        assertFalse(latest.copy(isEnabled = true, updateInfo = available(11)).updateReady)
        assertNull(item.updateInfo)
    }
}
