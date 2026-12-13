package com.topjohnwu.magisk.ui.component

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.topjohnwu.magisk.core.Config
import com.topjohnwu.magisk.core.Info
import com.topjohnwu.magisk.core.base.IActivityExtension

class BiometricAuth internal constructor(
    private val launch: (force: Boolean, action: () -> Unit) -> Unit
) : ((() -> Unit) -> Unit) {
    override fun invoke(action: () -> Unit) {
        launch(false, action)
    }

    operator fun invoke(force: Boolean, action: () -> Unit) {
        launch(force, action)
    }
}

/**
 * Returns a lifecycle-safe authenticator that prompts for device credentials
 * (PIN, pattern, password) before executing sensitive actions.
 *
 * Pending actions belong to the composition. Disposing the screen discards the action.
 */
@Composable
fun rememberBiometricAuth(): BiometricAuth {
    val host = LocalActivity.current as? IActivityExtension
    var pendingAction by remember(host) { mutableStateOf<(() -> Unit)?>(null) }
    DisposableEffect(host) {
        onDispose { pendingAction = null }
    }
    return remember(host) {
        BiometricAuth { force, action ->
            if ((force || Config.suAuth) && Info.isDeviceSecure) {
                if (host != null && pendingAction == null) {
                    pendingAction = action
                    host.withAuthentication { success ->
                        val current = pendingAction
                        pendingAction = null
                        if (success) current?.invoke()
                    }
                }
            } else {
                action()
            }
        }
    }
}
