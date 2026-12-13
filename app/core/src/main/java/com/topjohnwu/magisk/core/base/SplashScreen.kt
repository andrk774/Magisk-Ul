package com.topjohnwu.magisk.core.base

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.topjohnwu.magisk.core.Config
import com.topjohnwu.magisk.core.JobService
import com.topjohnwu.magisk.core.R
import com.topjohnwu.magisk.core.utils.RootUtils
import com.topjohnwu.magisk.view.Notifications
import com.topjohnwu.magisk.view.Shortcuts
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import timber.log.Timber

interface SplashScreenHost : IActivityExtension {
    val splashController: SplashController<*>
    fun onCreateUi(savedInstanceState: Bundle?)
}

private val optionalStartup = StartupTask(CoroutineScope(SupervisorJob() + Dispatchers.IO))
private val startup = StartupTask(CoroutineScope(SupervisorJob() + Dispatchers.IO))

private inline fun stage(name: String, optional: Boolean = false, work: () -> Unit) {
    val start = SystemClock.elapsedRealtime()
    try {
        work()
    } catch (e: Exception) {
        if (!optional || e is CancellationException) throw e
        Timber.w(e, "Optional startup step failed: %s", name)
    } finally {
        Timber.d("Startup %s: %d ms", name, SystemClock.elapsedRealtime() - start)
    }
}

private suspend fun initializeApp(context: Context) {
    stage("shell") { Shell.getShell() }
    stage("settings") { Config.init() }
    stage("notifications", true) { Notifications.setup() }
    stage("connection") {
        withTimeout(30000L) { runInterruptible { RootUtils.Connection.await() } }
    }
}

class SplashController<T>(private val activity: T)
    where T: ComponentActivity, T: SplashScreenHost {

    private var keepSplash = true
    private var shouldCreateUiOnResume = false
    private var state: Bundle? = null

    fun preOnCreate() {}

    fun onCreate(savedInstanceState: Bundle?) {
        state = savedInstanceState
        activity.installSplashScreen().setKeepOnScreenCondition { keepSplash }
        begin()
    }

    private fun begin() {
        val context = activity.applicationContext
        val task = startup.start { initializeApp(context) }
        activity.lifecycleScope.launch {
            val slow = launch {
                delay(15000L)
                showStatus(false)
            }
            try {
                task.await()
            } catch (e: Exception) {
                if (e is CancellationException && !task.isCancelled) throw e
                Timber.e(e, "App initialization failed")
                showStatus(true)
                return@launch
            } finally {
                slow.cancel()
            }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            shouldCreateUiOnResume = true
            if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) onResume()
        }
    }

    private fun showStatus(failed: Boolean) {
        if (activity.isFinishing || activity.isDestroyed) return
        keepSplash = false
        activity.setContentView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.VERTICAL
            addView(TextView(activity).apply {
                gravity = Gravity.CENTER
                setText(if (failed) R.string.start_failed else R.string.start_slow)
            })
            if (failed) addView(Button(activity).apply {
                setText(R.string.start_retry)
                setOnClickListener { showStatus(false); begin() }
            })
            addView(Button(activity).apply {
                setText(android.R.string.cancel)
                setOnClickListener { activity.finish() }
            })
        })
    }

    fun onResume() {
        if (!shouldCreateUiOnResume) return
        shouldCreateUiOnResume = false
        keepSplash = false
        activity.onCreateUi(state)
        val context = activity.applicationContext
        activity.window.decorView.postOnAnimation {
            optionalStartup.start {
                stage("scheduler", true) { JobService.schedule(context) }
                stage("shortcuts", true) { Shortcuts.setupDynamic(context) }
            }
        }
        state = null
    }
}
