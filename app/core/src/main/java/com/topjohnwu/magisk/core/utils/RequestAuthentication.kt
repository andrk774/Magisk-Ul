package com.topjohnwu.magisk.core.utils

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.RequiresApi
import com.topjohnwu.magisk.core.R

class RequestAuthentication : ActivityResultContract<Unit, Boolean>() {
    // The platform supports credential-only BiometricPrompt starting with API 30.
    override fun createIntent(context: Context, input: Unit): Intent {
        check(Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        return checkNotNull(keyguard.createConfirmDeviceCredentialIntent(null, null))
    }

    override fun parseResult(resultCode: Int, intent: Intent?) = resultCode == Activity.RESULT_OK

    companion object {
        @RequiresApi(Build.VERSION_CODES.R)
        fun show(activity: Activity, signal: CancellationSignal, result: (Boolean) -> Unit) {
            BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(R.string.settings_su_auth_title))
                .setAllowedAuthenticators(DEVICE_CREDENTIAL)
                .build()
                .authenticate(signal, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(value: BiometricPrompt.AuthenticationResult) {
                        result(!signal.isCanceled && !activity.isFinishing && !activity.isDestroyed)
                    }

                    override fun onAuthenticationError(code: Int, message: CharSequence) {
                        result(false)
                    }
                })
        }
    }
}
