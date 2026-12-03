package com.lifecache.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.lifecache.engine.Provenance
import com.lifecache.engine.SignalType

object LC {
    val Bg = Color(0xFF09090B)
    val Surface = Color(0xFF111113)
    val Surface2 = Color(0xFF1C1C1F)
    val Border = Color(0xFF27272A)
    val Accent = Color(0xFFFAFAFA)
    val Direct = Color(0xFF34D399)
    val Inferred = Color(0xFFA78BFA)
    val Planned = Color(0xFF71717A)
    val Conflict = Color(0xFFF87171)
    val Text = Color(0xFFFAFAFA)
    val Text2 = Color(0xFFA1A1AA)
}

fun provColor(p: Provenance) = when (p) {
    Provenance.DIRECT -> LC.Direct
    Provenance.INFERRED -> LC.Inferred
    Provenance.PLANNED -> LC.Planned
}

fun typeColor(t: SignalType?): Color = when (t) {
    SignalType.PHOTO -> Color(0xFFF59E0B)
    SignalType.SCREENSHOT -> Color(0xFFFBBF24)
    SignalType.VOICE_NOTE -> Color(0xFFEC4899)
    SignalType.LOCATION -> Color(0xFF38BDF8)
    SignalType.CALENDAR -> Color(0xFF94A3B8)
    SignalType.MESSAGE -> Color(0xFF22C55E)
    SignalType.DOCUMENT -> Color(0xFF60A5FA)
    SignalType.APP_ACTIVITY -> Color(0xFF2DD4BF)
    null -> LC.Inferred
}

fun typeIcon(t: SignalType?): ImageVector = when (t) {
    SignalType.PHOTO -> Icons.Filled.PhotoCamera
    SignalType.SCREENSHOT -> Icons.Filled.Screenshot
    SignalType.VOICE_NOTE -> Icons.Filled.Mic
    SignalType.LOCATION -> Icons.Filled.Place
    SignalType.CALENDAR -> Icons.Filled.Event
    SignalType.MESSAGE -> Icons.Filled.Sms
    SignalType.DOCUMENT -> Icons.Filled.Description
    SignalType.APP_ACTIVITY -> Icons.Filled.Apps
    null -> Icons.Filled.Lightbulb
}

/** Flat, hairline-bordered surface in the shadcn / 21st.dev style. */
@Composable
fun LCCard(
    modifier: Modifier = Modifier,
    colors: CardColors = CardDefaults.cardColors(containerColor = LC.Surface),
    border: BorderStroke? = BorderStroke(1.dp, LC.Border),
    content: @Composable ColumnScope.() -> Unit
) = Card(modifier, RoundedCornerShape(12.dp), colors, CardDefaults.cardElevation(0.dp), border, content)

@Composable
fun LifeCacheTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = LC.Accent, onPrimary = Color(0xFF09090B), outline = LC.Border, outlineVariant = LC.Border,
            background = LC.Bg, surface = LC.Surface, surfaceVariant = LC.Surface2,
            onBackground = LC.Text, onSurface = LC.Text, onSurfaceVariant = LC.Text2,
            secondary = LC.Inferred, error = LC.Conflict
        ),
        content = content
    )
}
