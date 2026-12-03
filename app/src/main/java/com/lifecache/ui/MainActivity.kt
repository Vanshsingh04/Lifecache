package com.lifecache.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LifeCacheTheme {
                val vm: LifeCacheViewModel = viewModel()
                val snack = remember { SnackbarHostState() }
                LaunchedEffect(vm.message) {
                    vm.message?.let { snack.showSnackbar(it); vm.message = null }
                }
                BackHandler(enabled = vm.screen != Screen.HOME && vm.screen != Screen.ONBOARDING) {
                    vm.screen = if (vm.screen == Screen.GRAPH) Screen.TIMELINE else Screen.HOME
                }
                Box(Modifier.fillMaxSize().background(LC.Bg).systemBarsPadding()) {
                    when (vm.screen) {
                        Screen.ONBOARDING -> OnboardingScreen(vm)
                        Screen.HOME -> HomeScreen(vm)
                        Screen.TIMELINE -> TimelineScreen(vm)
                        Screen.GRAPH -> GraphScreen(vm)
                        Screen.SOURCES -> SourcesScreen(vm)
                    }
                    SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }
}
