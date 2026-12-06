package com.lifecache.ui

import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lifecache.engine.AlignedSignal
import com.lifecache.engine.Fmt
import com.lifecache.engine.Provenance
import com.lifecache.engine.Reconstruction
import com.lifecache.engine.SignalType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Horizontal strip of the actual photos / screenshots behind a timeline entry (placeholders in demo mode). */
@Composable
fun EvidenceThumbs(evidence: List<AlignedSignal>) {
    val visual = evidence.filter { it.type == SignalType.PHOTO || it.type == SignalType.SCREENSHOT }.distinctBy { it.id }.take(8)
    if (visual.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) { visual.forEach { Thumb(it) } }
}

@Composable
private fun Thumb(s: AlignedSignal) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, s.id) { value = withContext(Dispatchers.IO) { loadThumb(ctx, s.id) } }
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.size(76.dp).clip(shape).border(1.dp, LC.Border, shape).background(LC.Surface2),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) Image(b, s.signal.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(typeIcon(s.type), s.signal.title, tint = typeColor(s.type), modifier = Modifier.size(24.dp))
    }
}

/** Real device photos have ids like "img_123" (MediaStore row id). Demo and other signals have no image. */
private fun loadThumb(ctx: Context, signalId: String): ImageBitmap? {
    if (!signalId.startsWith("img_")) return null
    val mediaId = signalId.removePrefix("img_").toLongOrNull() ?: return null
    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, mediaId)
    return runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            ctx.contentResolver.loadThumbnail(uri, Size(240, 240), null).asImageBitmap()
        } else {
            val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts)?.asImageBitmap() }
        }
    }.getOrNull()
}

/** One-glance summary of how much of a reconstruction is evidence, inference and conflict. */
@Composable
fun TrustPanel(r: Reconstruction) {
    val direct = r.directCount
    val inferred = r.inferredCount
    val planned = r.plannedCount
    val total = (direct + inferred + planned).coerceAtLeast(1)
    val confirmed = r.entries.count { "Confirmed by you" in it.flags }
    val rejected = r.entries.count { "Rejected by you" in it.flags }
    val resolved = r.contradictions.count { it.resolved }
    val open = r.contradictions.size - resolved

    LCCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Trust breakdown", color = LC.Text, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(LC.Surface2)) {
                if (direct > 0) Box(Modifier.weight(direct.toFloat()).fillMaxSize().background(LC.Direct))
                if (inferred > 0) Box(Modifier.weight(inferred.toFloat()).fillMaxSize().background(LC.Inferred))
                if (planned > 0) Box(Modifier.weight(planned.toFloat()).fillMaxSize().background(LC.Planned))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TrustStat("$direct", "direct", LC.Direct, "${direct * 100 / total}%")
                TrustStat("$inferred", "inferred", LC.Inferred, "${inferred * 100 / total}%")
                TrustStat("$planned", "planned only", LC.Planned, "${planned * 100 / total}%")
                TrustStat("${r.sourceTypes}", "source types", LC.Accent, "")
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "${r.contradictions.size} conflict(s): $resolved resolved, $open unresolved" +
                    (if (confirmed + rejected > 0) " · you confirmed $confirmed, rejected $rejected" else ""),
                color = LC.Text2, fontSize = 12.sp
            )
            Text("Overall confidence ${Fmt.pct(r.confidence)}", color = LC.Text2, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun TrustStat(value: String, label: String, color: androidx.compose.ui.graphics.Color, share: String) {
    Column {
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = LC.Text2, fontSize = 11.sp)
        if (share.isNotEmpty()) Text(share, color = LC.Text2, fontSize = 10.sp)
    }
}

/** Confirm / reject buttons shown under every non-direct entry. */
@Composable
fun FeedbackButtons(entryId: String, current: Boolean?, onVerdict: (Boolean?) -> Unit) {
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.OutlinedButton(onClick = { onVerdict(if (current == true) null else true) }) {
            Text(if (current == true) "Confirmed" else "Yes, this happened", fontSize = 12.sp, color = LC.Direct)
        }
        androidx.compose.material3.OutlinedButton(onClick = { onVerdict(if (current == false) null else false) }) {
            Text(if (current == false) "Marked wrong" else "No, wrong", fontSize = 12.sp, color = LC.Conflict)
        }
    }
}
