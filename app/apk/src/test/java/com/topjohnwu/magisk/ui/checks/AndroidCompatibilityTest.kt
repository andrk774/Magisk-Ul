package com.topjohnwu.magisk.ui.checks

import android.app.Activity
import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.topjohnwu.magisk.core.base.ActivityExtension
import com.topjohnwu.magisk.core.base.ContentResultCallback
import com.topjohnwu.magisk.core.utils.RequestAuthentication
import kotlinx.parcelize.Parcelize
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [26, 28, 30, 33, 34, 36])
class AndroidCompatibilityTest {
    @Parcelize
    private data class Picker(val name: String) : ContentResultCallback {
        override fun onActivityResult(result: Uri) = Unit
    }

    @Test fun contentCallbackSurvivesStateRestoreAndWrongTypeIsIgnored() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).get()
        val extension = ActivityExtension(activity)
        val key = "content_callback"
        val pick = Picker("docs")
        val original = Bundle().apply { putParcelable(key, pick) }
        extension.onCreate(original)
        val saved = Bundle()
        extension.onSaveInstanceState(saved)
        assertTrue(saved.containsKey(key))
        extension.onCreate(Bundle().apply { putParcelable(key, Uri.EMPTY) })
        val reset = Bundle()
        extension.onSaveInstanceState(reset)
        assertFalse(reset.containsKey(key))
    }

    @Test fun onlyPositiveCredentialResultIsAccepted() {
        val contract = RequestAuthentication()
        assertFalse(contract.parseResult(Activity.RESULT_CANCELED, null))
        assertFalse(contract.parseResult(Activity.RESULT_FIRST_USER, null))
        assertTrue(contract.parseResult(Activity.RESULT_OK, null))
    }

    @Config(sdk = [30, 33, 34, 36])
    @Test fun modernPlatformDoesNotStartLegacyPrompt() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).get()
        assertThrows(IllegalStateException::class.java) {
            RequestAuthentication().createIntent(activity, Unit)
        }
    }
}
