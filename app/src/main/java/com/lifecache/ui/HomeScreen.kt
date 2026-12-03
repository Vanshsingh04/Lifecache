package com.lifecache.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HomeScreen(vm: LifeCacheViewModel) {
    val g = vm.graph
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("LifeCache", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.8).sp, color = LC.Text)
                    Text("Personal experience reconstruction engine", color = LC.Text2, fontSize = 13.sp)
                }
                IconButton(onClick = { vm.screen = Screen.SOURCES }) { Icon(Icons.Filled.Tune, "Sources", tint = LC.Accent) }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(LC.Surface).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Icon(Icons.Filled.Lock, null, tint = LC.Direct, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("100% on-device · no internet permission", color = LC.Text2, fontSize = 12.sp)
            }
        }
        item {
            LCCard(colors = CardDefaults.cardColors(containerColor = LC.Surface)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Ask about any moment", fontWeight = FontWeight.SemiBold, color = LC.Text)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = vm.query, onValueChange = { vm.query = it },
                        modifier = Modifier.fillMaxWidth(), maxLines = 3,
                        placeholder = { Text("e.g. What happened at the party on Saturday?") }
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { vm.ask() }, enabled = g != null && !vm.loading, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Search, null); Spacer(Modifier.width(8.dp)); Text("Reconstruct")
                    }
                    if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        vm.suggestions.forEach { s ->
                            Text(s, color = LC.Accent, fontSize = 12.sp,
                                modifier = Modifier.border(1.dp, LC.Border, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(LC.Surface)
                                    .clickable { vm.ask(s) }.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }
        item {
            LCCard(colors = CardDefaults.cardColors(containerColor = LC.Surface)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("${vm.signals.size}", "signals")
                    Stat("${g?.episodes?.size ?: 0}", "episodes")
                    Stat("${g?.contradictions?.size ?: 0}", "conflicts")
                    Stat("${vm.signals.map { it.type }.distinct().size}", "sources")
                }
            }
        }
        item {
            val micPerm = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { ok -> if (ok) vm.dictate() else vm.message = "Microphone permission is needed to dictate" }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            androidx.compose.material3.OutlinedButton(
                onClick = {
                    if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) vm.dictate()
                    else micPerm.launch(android.Manifest.permission.RECORD_AUDIO)
                },
                enabled = !vm.listening, modifier = Modifier.fillMaxWidth()
            ) { Text(if (vm.listening) "Listening..." else "Dictate a moment note (adds a transcribed voice signal)") }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Demo dataset", color = LC.Text, fontWeight = FontWeight.SemiBold)
                    Text("Synthetic week incl. venue change, forwarded photo, cancelled class", color = LC.Text2, fontSize = 12.sp)
                }
                Switch(checked = vm.demoMode, onCheckedChange = { vm.setDemo(it) })
            }
        }
        item { Text("Reconstructed experiences", color = LC.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp)) }
        val eps = g?.episodes?.sortedByDescending { it.start } ?: emptyList()
        if (eps.isEmpty()) item { Text("No signals yet. Turn on the demo dataset or ingest your device data from Sources.", color = LC.Text2) }
        items(eps, key = { it.id }) { ep ->
            LCCard(Modifier.fillMaxWidth().clickable { vm.openEpisode(ep.id) }, colors = CardDefaults.cardColors(containerColor = LC.Surface)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (ep.signals.isEmpty()) LC.Planned else LC.Direct))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(ep.label, color = LC.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${vm.engine.fmt.day(ep.start)} · ${vm.engine.fmt.hm(ep.start)}–${vm.engine.fmt.hm(ep.end)} · ${ep.signals.size} signals",
                            color = LC.Text2, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        ep.signals.map { it.type }.distinct().take(5).forEach {
                            Icon(typeIcon(it), null, tint = typeColor(it), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = LC.Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(label, color = LC.Text2, fontSize = 12.sp)
    }
}
