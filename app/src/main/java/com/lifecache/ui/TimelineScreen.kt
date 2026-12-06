@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.lifecache.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lifecache.engine.Contradiction
import com.lifecache.engine.Fmt
import com.lifecache.engine.Provenance
import com.lifecache.engine.TimelineEntry

@Composable
fun TimelineScreen(vm: LifeCacheViewModel) {
    val r = vm.reconstruction ?: run { vm.screen = Screen.HOME; return }
    val fmt = vm.engine.fmt
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = r.entries.filter { filter == null || it.provenance.name == filter }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.screen = Screen.HOME }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = LC.Text) }
                Column(Modifier.weight(1f)) {
                    Text(r.title, color = LC.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (r.signalCount > 0) Text("${fmt.day(r.start)} · ${fmt.hm(r.start)}–${fmt.hm(r.end)}", color = LC.Text2, fontSize = 13.sp)
                }
                val ctx = androidx.compose.ui.platform.LocalContext.current
                IconButton(onClick = {
                    vm.exportText()?.let { txt ->
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, txt)
                        }
                        ctx.startActivity(android.content.Intent.createChooser(send, "Share timeline"))
                    }
                }, enabled = r.entries.isNotEmpty()) { Icon(Icons.Filled.Share, "Share", tint = LC.Accent) }
                IconButton(onClick = { vm.screen = Screen.GRAPH }, enabled = r.entries.isNotEmpty()) {
                    Icon(Icons.Filled.AccountTree, "Graph", tint = LC.Accent)
                }
            }
        }
        item {
            LCCard(colors = CardDefaults.cardColors(containerColor = LC.Surface)) {
                Column(Modifier.padding(16.dp)) {
                    Text("\"${r.query.raw}\"", color = LC.Text2, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(r.summary, color = LC.Text, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Confidence", color = LC.Text2, fontSize = 12.sp, modifier = Modifier.width(80.dp))
                        LinearProgressIndicator(progress = { r.confidence.toFloat() }, modifier = Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = confColor(r.confidence), trackColor = LC.Surface2)
                        Text(" ${Fmt.pct(r.confidence)}", color = LC.Text, fontWeight = FontWeight.Bold)
                    }
                    if (r.matchExplanation.isNotBlank()) Text(r.matchExplanation, color = LC.Text2, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (r.signalCount > 0) item { TrustPanel(r) }
        if (r.entries.isNotEmpty()) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All ${r.entries.size}") })
                FilterChip(selected = filter == "DIRECT", onClick = { filter = "DIRECT" }, label = { Text("Direct ${r.directCount}") })
                FilterChip(selected = filter == "INFERRED", onClick = { filter = "INFERRED" }, label = { Text("Inferred ${r.inferredCount}") })
                if (r.plannedCount > 0) FilterChip(selected = filter == "PLANNED", onClick = { filter = "PLANNED" }, label = { Text("Planned ${r.plannedCount}") })
            }
        }
        items(shown, key = { it.id }) { e -> EntryRow(e, vm) }
        if (r.contradictions.isNotEmpty()) {
            item { Text("Contradictions handled (${r.contradictions.size})", color = LC.Conflict, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp)) }
            items(r.contradictions, key = { "c_" + it.id }) { ContradictionCard(it) }
        }
        if (r.alternatives.isNotEmpty()) {
            item { Text("Other matching experiences", color = LC.Text2, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp)) }
            items(r.alternatives, key = { "a_" + it.first }) { (id, label) ->
                OutlinedButton(onClick = { vm.openEpisode(id) }, modifier = Modifier.fillMaxWidth()) { Text(label, color = LC.Accent) }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

fun confColor(c: Double) = when {
    c >= 0.8 -> LC.Direct
    c >= 0.55 -> androidx.compose.ui.graphics.Color(0xFFFBBF24)
    else -> LC.Conflict
}

@Composable
private fun EntryRow(e: TimelineEntry, vm: LifeCacheViewModel) {
    val fmt = vm.engine.fmt
    var open by remember { mutableStateOf(false) }
    val pc = provColor(e.provenance)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Text(fmt.hm(e.time), color = if (e.provenance == Provenance.DIRECT) LC.Text else LC.Text2, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.width(48.dp).padding(top = 14.dp))
        // timeline rail: solid for direct evidence, dashed for AI inference
        Box(Modifier.width(24.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            Canvas(Modifier.fillMaxSize()) {
                drawLine(LC.Surface2, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 4f,
                    pathEffect = if (e.provenance == Provenance.DIRECT) null else PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
            }
            Box(Modifier.padding(top = 16.dp).size(14.dp).clip(CircleShape)
                .background(if (e.provenance == Provenance.DIRECT) pc else LC.Bg).border(2.dp, pc, CircleShape))
        }
        LCCard(
            Modifier.weight(1f).padding(bottom = 2.dp).clickable { open = !open },
            colors = CardDefaults.cardColors(containerColor = if (e.provenance == Provenance.DIRECT) LC.Surface else LC.Bg),
            border = if (e.provenance == Provenance.DIRECT) BorderStroke(1.dp, LC.Border) else BorderStroke(1.dp, pc.copy(alpha = 0.6f))
        ) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(typeIcon(e.signalType), null, tint = typeColor(e.signalType), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(e.title, color = LC.Text, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (e.provenance) { Provenance.DIRECT -> "DIRECT EVIDENCE"; Provenance.INFERRED -> "AI INFERENCE"; Provenance.PLANNED -> "PLANNED ONLY" },
                        color = pc, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(pc.copy(alpha = 0.15f)).padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    LinearProgressIndicator(progress = { e.confidence.toFloat() }, modifier = Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = confColor(e.confidence), trackColor = LC.Surface2)
                    Text(" ${Fmt.pct(e.confidence)}", color = LC.Text2, fontSize = 11.sp)
                }
                Text(e.description, color = LC.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                if (e.flags.isNotEmpty()) Text("⚑ " + e.flags.joinToString(" · "), color = LC.Conflict, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                if (open) {
                    Spacer(Modifier.height(8.dp))
                    Text("Why?", color = LC.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(e.reasoning, color = LC.Text2, fontSize = 12.sp)
                    if (e.windowStart != null && e.windowEnd != null)
                        Text("Time window: ${fmt.hm(e.windowStart)} – ${fmt.hm(e.windowEnd)}", color = LC.Text2, fontSize = 12.sp)
                    e.place?.let { Text("Place: $it", color = LC.Text2, fontSize = 12.sp) }
                    val g = vm.graph
                    if (g != null) {
                        EvidenceThumbs(e.evidenceIds.mapNotNull { g.byId[it] })
                        Text("Evidence:", color = LC.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                        e.evidenceIds.mapNotNull { g.byId[it] }.take(8).forEach { s ->
                            Text("• ${s.type.label}: ${s.signal.title} (${fmt.hm(s.time)}, ${s.signal.source})", color = LC.Text2, fontSize = 11.sp)
                        }
                    }
                    if (e.provenance != Provenance.DIRECT) {
                        FeedbackButtons(e.id, vm.feedback[e.id]) { verdict -> vm.giveFeedback(e.id, verdict) }
                    }
                } else Text("Tap for reasoning & evidence", color = LC.Text2.copy(alpha = 0.6f), fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun ContradictionCard(c: Contradiction) {
    LCCard(colors = CardDefaults.cardColors(containerColor = LC.Surface), border = BorderStroke(1.dp, LC.Conflict.copy(alpha = 0.5f))) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = LC.Conflict, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(c.kind.label, color = LC.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (c.resolved) Icon(Icons.Filled.CheckCircle, "Resolved", tint = LC.Direct, modifier = Modifier.size(16.dp))
                Text(if (c.resolved) " Resolved" else " Unresolved", color = if (c.resolved) LC.Direct else LC.Conflict, fontSize = 11.sp)
            }
            Text(c.description, color = LC.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Text("→ ${c.resolution}", color = LC.Text, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
