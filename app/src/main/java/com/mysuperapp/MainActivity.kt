package com.mysuperapp

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import com.mysuperapp.data.Prefs
import com.mysuperapp.data.BillReminders
import com.mysuperapp.ui.App
import com.mysuperapp.ui.AppLock
import com.mysuperapp.ui.AppTheme
import com.mysuperapp.ui.AppViewModel
import com.mysuperapp.ui.LocalAppLock
import com.mysuperapp.ui.LockScreen

class MainActivity : FragmentActivity() {
    private val vm: AppViewModel by viewModels()
    private lateinit var lock: AppLock
    private lateinit var prefs: Prefs

    /** Locked until the user passes fingerprint / face / PIN (only when app lock is on). */
    private var locked by mutableStateOf(false)
    private var stoppedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
            navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
        )
        prefs = Prefs(this)
        lock = AppLock(this)
        locked = savedInstanceState?.getBoolean(KEY_LOCKED) ?: prefs.lockEnabled
        if (savedInstanceState == null && intent.action == BillReminders.OPEN_BILLS) vm.requestBills(true)
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalAppLock provides lock) {
                    if (locked) LockScreen(onUnlock = ::unlock) else App(vm)
                }
            }
        }
    }

    private fun unlock() {
        lock.authenticate("Unlock BirrPulse", "Fingerprint, face or phone PIN", onSuccess = { locked = false; stoppedAt = 0L })
    }

    override fun onStart() {
        super.onStart()
        // Re-lock after the app was in the background for a while (not while the PIN screen itself is up).
        if (prefs.lockEnabled && !lock.inProgress && stoppedAt != 0L &&
            SystemClock.elapsedRealtime() - stoppedAt > RELOCK_AFTER_MS
        ) locked = true
        stoppedAt = 0L
    }

    override fun onStop() {
        super.onStop()
        if (!lock.inProgress) stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == BillReminders.OPEN_BILLS) vm.requestBills(true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LOCKED, locked)
    }

    private companion object {
        const val KEY_LOCKED = "locked"
        const val RELOCK_AFTER_MS = 60_000L
    }
}
