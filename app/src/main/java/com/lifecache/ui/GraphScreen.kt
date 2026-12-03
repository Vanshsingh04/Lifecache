package com.lifecache.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lifecache.engine.EdgeKind
import com.lifecache.engine.Fmt
import com.lifecache.engine.Provenance
import com.lifecache.engine.SignalType
import kotlin.math.hypot

/** The temporally reconstructed experience graph: time on X, signal modality lanes on Y. */
@Composable
fun GraphScreen(vm: LifeCacheViewModel) {
    val r = vm.reconstruction ?: run { vm.screen = Screen.HOME; return }
    val fmt = vm.engine.fmt
    var selected by remember { mutableStateOf<String?>(null) }
    val lanes = listOf<SignalType?>(
        SignalType.CALENDAR, SignalType.LOCATION, SignalType.MESSAGE, SignalType.APP_ACTIVITY,
        SignalType.DOCUMENT, SignalType.PHOTO, SignalType.SCREENSHOT, SignalType.VOICE_NOTE, null
    )
    val density = LocalDensity.current
    val widthDp = maxOf(400, r.entries.size * 70)
    val laneH = 64f * density.density
    val left = 90f * density.density
    val top = 30f * density.density
    val span = (r.end - r.start).coerceAtLeast(1L)

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.screen = Screen.TIMELINE }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = LC.Text) }
            Column {
                Text("Experience graph", color = LC.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${r.entries.size} nodes · ${r.edges.size} edges", color = LC.Text2, fontSize = 12.sp)
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend(LC.Text2.copy(alpha = 0.5f), "sequence"); Legend(LC.Inferred, "supports")
            Legend(LC.Direct, "corroborates"); Legend(LC.Conflict, "contradicts")
        }
        Text("Filled = direct evidence · hollow = AI inference · grey = plan", color = LC.Text2, fontSize = 11.sp, modifier = Modifier.padding(16.dp, 4.dp))

        Box(Modifier.weight(1f).fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Canvas(
                Modifier.width(widthDp.dp).height((laneH * lanes.size / density.density + 60).dp)
                    .pointerInput(r) {
                        detectTapGestures { tap ->
                            val plotW = size.width - left - 30f
                            selected = r.entries.minByOrNull { e ->
                                val x = left + plotW * (e.time - r.start).toFloat() / span
                                val y = top + laneH * lanes.indexOf(e.signalType).coerceAtLeast(0) + laneH / 2
                                hypot(x - tap.x, y - tap.y)
                            }?.id
                        }
                    }
            ) {
                val plotW = size.width - left - 30f
                val paint = Paint().apply { isAntiAlias = true; textSize = 11f * density.density; color = LC.Text2.toArgb() }
                fun pos(id: String): Offset? {
                    val e = r.entries.firstOrNull { it.id == id } ?: return null
                    val x = left + plotW * (e.time - r.start).toFloat() / span
                    val lane = lanes.indexOf(e.signalType).coerceAtLeast(0)
                    return Offset(x, top + laneH * lane + laneH / 2)
                }
                lanes.forEachIndexed { i, t ->
                    val y = top + laneH * i + laneH / 2
                    drawLine(LC.Surface2, Offset(left, y), Offset(size.width - 10f, y), strokeWidth = 1f)
                    drawContext.canvas.nativeCanvas.drawText(t?.label ?: "Inferred", 8f, y + 4f, paint)
                }
                // hour ticks
                val hourMs = 3_600_000L
                var tk = (r.start / hourMs + 1) * hourMs
                while (tk < r.end) {
                    val x = left + plotW * (tk - r.start).toFloat() / span
                    drawLine(LC.Surface2, Offset(x, top - 10f), Offset(x, size.height - 20f), strokeWidth = 1f)
                    drawContext.canvas.nativeCanvas.drawText(fmt.hm(tk), x - 16f, top - 14f, paint)
                    tk += hourMs
                }
                for (ed in r.edges) {
                    val a = pos(ed.from) ?: continue
                    val b = pos(ed.to) ?: continue
                    val (c, w, dash) = when (ed.kind) {
                        EdgeKind.NEXT -> Triple(LC.Text2.copy(alpha = 0.35f), 2f, null)
                        EdgeKind.SUPPORTS -> Triple(LC.Inferred.copy(alpha = 0.7f), 2.5f, PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
                        EdgeKind.CORROBORATES -> Triple(LC.Direct.copy(alpha = 0.7f), 3f, null)
                        EdgeKind.CONTRADICTS -> Triple(LC.Conflict, 4f, PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                    }
                    drawLine(c, a, b, strokeWidth = w, pathEffect = dash)
                }
                for (e in r.entries) {
                    val p = pos(e.id) ?: continue
                    val col = if (e.provenance == Provenance.PLANNED) LC.Planned else typeColor(e.signalType)
                    val rad = (8f + 8f * e.confidence.toFloat()) * density.density / 2f
                    if (e.provenance == Provenance.DIRECT) drawCircle(col, rad, p)
                    else { drawCircle(LC.Bg, rad, p); drawCircle(col, rad, p, style = Stroke(width = 5f)) }
                    if (e.id == selected) drawCircle(Color.White, rad + 8f, p, style = Stroke(width = 3f))
                }
            }
        }
        val sel = r.entries.firstOrNull { it.id == selected }
        LCCard(Modifier.fillMaxWidth().padding(16.dp), colors = CardDefaults.cardColors(containerColor = LC.Surface)) {
            Column(Modifier.padding(14.dp)) {
                if (sel == null) Text("Tap a node to inspect it", color = LC.Text2)
                else {
                    Text("${fmt.hm(sel.time)} · ${sel.title}", color = LC.Text, fontWeight = FontWeight.SemiBold)
                    Text("${sel.provenance} · confidence ${Fmt.pct(sel.confidence)}", color = provColor(sel.provenance), fontSize = 12.sp)
                    Text(sel.description, color = LC.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    val links = r.edges.filter { it.from == sel.id || it.to == sel.id }.groupingBy { it.kind }.eachCount()
                    Text(links.entries.joinToString(" · ") { "${it.value} ${it.key.name.lowercase()}" }, color = LC.Text2, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun Legend(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(4.dp))
        Text(label, color = LC.Text2, fontSize = 11.sp)
    }
}
