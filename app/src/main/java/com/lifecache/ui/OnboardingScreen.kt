package com.lifecache.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun OnboardingScreen(vm: LifeCacheViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(24.dp))
        Text("LifeCache", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = LC.Text)
        Text("Ask what happened. Get a timeline that separates what your phone saw from what the app inferred.", color = LC.Text2, fontSize = 16.sp)
        Point("Direct evidence", "Photos, audio, messages, calendar and app activity appear exactly as recorded.")
        Point("AI inference", "Arrivals, departures and gaps are reasoned, shown dashed, with the rule and evidence behind each.")
        Point("Contradictions", "When sources disagree, LifeCache says so and explains which one it trusted.")
        Point("Private by design", "This app has no internet permission. Everything stays on this phone, and you can delete it in one tap.")
        Spacer(Modifier.height(8.dp))
        Button(onClick = { vm.finishOnboarding(openSources = false) }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Try the demo week") }
        OutlinedButton(onClick = { vm.finishOnboarding(openSources = true) }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Connect my phone data") }
    }
}

@Composable
private fun Point(title: String, body: String) {
    Column {
        Text(title, color = LC.Accent, fontWeight = FontWeight.SemiBold)
        Text(body, color = LC.Text, fontSize = 14.sp)
    }
}
