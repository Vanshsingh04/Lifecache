package com.lifecache.ui

import android.os.Bundle
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lifecache.data.SignalStore
import com.lifecache.security.AppLock

/** FragmentActivity (a ComponentActivity subclass) because BiometricPrompt needs a FragmentActivity. */
class MainActivity : FragmentActivity() {

    private var locked by mutableStateOf(false)
    private var lockError by mutableStateOf<String?>(null)
    private var stoppedAt = 0L

    private fun lockWanted() = SignalStore(this).appLock && AppLock.available(this)

    private fun promptUnlock() {
        lockError = null
        AppLock.prompt(this, onSuccess = { locked = false }, onFailure = { lockError = it })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        locked = lockWanted()
        setContent {
            LifeCacheTheme {
                val vm: LifeCacheViewModel = viewModel()
                val snack = remember { SnackbarHostState() }
                LaunchedEffect(vm.message) {
                    vm.message?.let { snack.showSnackbar(it); vm.message = null }
                }
                LaunchedEffect(locked) { if (locked) promptUnlock() }
                BackHandler(enabled = !locked && vm.screen != Screen.HOME && vm.screen != Screen.ONBOARDING) {
                    vm.screen = if (vm.screen == Screen.GRAPH) Screen.TIMELINE else Screen.HOME
                }
                Box(Modifier.fillMaxSize().background(LC.Bg).systemBarsPadding()) {
                    if (locked) {
                        LockScreen(lockError) { promptUnlock() }
                    } else {
                        when (vm.screen) {
                            Screen.ONBOARDING -> OnboardingScreen(vm)
                            Screen.HOME -> HomeScreen(vm)
                            Screen.TIMELINE -> TimelineScreen(vm)
                            Screen.GRAPH -> GraphScreen(vm)
                            Screen.SOURCES -> SourcesScreen(vm)
                        }
                    }
                    SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = SystemClock.elapsedRealtime()
    }

    /** Re-lock after 30 seconds in the background, so permission dialogs and pickers don't trigger it. */
    override fun onStart() {
        super.onStart()
        if (stoppedAt != 0L && SystemClock.elapsedRealtime() - stoppedAt > 30_000L && lockWanted()) locked = true
    }
}
