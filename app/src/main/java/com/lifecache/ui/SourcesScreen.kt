package com.lifecache.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lifecache.engine.SignalType

@Composable
fun SourcesScreen(vm: LifeCacheViewModel) {
    val ctx = LocalContext.current
    val dev = vm.device
    var refresh by remember { mutableIntStateOf(0) }

    val perms = buildList {
        if (Build.VERSION.SDK_INT >= 33) { add(Manifest.permission.READ_MEDIA_IMAGES); add(Manifest.permission.READ_MEDIA_AUDIO) }
        else add(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        add(Manifest.permission.READ_CALENDAR); add(Manifest.permission.READ_SMS)
        add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
    }.toTypedArray()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            vm.setDocTree(uri.toString()); refresh++
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.screen = Screen.HOME }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = LC.Text) }
            Text("Data sources", color = LC.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Text("Everything is read and processed locally. LifeCache has no internet permission, so nothing can leave this phone.",
            color = LC.Text2, fontSize = 13.sp)

        key(refresh) {
            LCCard(colors = CardDefaults.cardColors(containerColor = LC.Surface)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SourceRow(SignalType.PHOTO, "Photos, screenshots (EXIF time + GPS)", dev.hasImages())
                    SourceRow(SignalType.VOICE_NOTE, "Voice notes & recordings", dev.hasAudio())
                    SourceRow(SignalType.CALENDAR, "Calendar events (plans)", dev.has(Manifest.permission.READ_CALENDAR))
                    SourceRow(SignalType.MESSAGE, "SMS messages", dev.has(Manifest.permission.READ_SMS))
                    SourceRow(SignalType.LOCATION, "Location", dev.has(Manifest.permission.ACCESS_FINE_LOCATION))
                    SourceRow(SignalType.APP_ACTIVITY, "App activity (usage access)", dev.hasUsageAccess())
                    SourceRow(SignalType.DOCUMENT, "Documents folder", false, "Linked folder is scanned on ingest")
                }
            }
        }
        Button(onClick = { launcher.launch(perms) }, modifier = Modifier.fillMaxWidth()) { Text("Grant media, calendar, SMS & location") }
        OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) {
            Text("Enable app-activity access")
        }
        OutlinedButton(onClick = { ctx.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }, modifier = Modifier.fillMaxWidth()) {
            Text("Capture WhatsApp/Telegram messages (notification access)")
        }
        OutlinedButton(onClick = { treePicker.launch(null) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Link a documents folder")
        }
        OutlinedButton(onClick = { vm.captureLocation() }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.MyLocation, null); Spacer(Modifier.width(8.dp)); Text("Save a location ping now")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Background location trail", color = LC.Text, fontSize = 14.sp)
                Text("Saves a location point about every 15 minutes so arrivals and departures can be inferred", color = LC.Text2, fontSize = 11.sp)
            }
            androidx.compose.material3.Switch(checked = vm.trailOn, onCheckedChange = { vm.setTrail(it) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("App lock", color = LC.Text, fontSize = 14.sp)
                Text("Ask for fingerprint, face or phone PIN when opening LifeCache", color = LC.Text2, fontSize = 11.sp)
            }
            androidx.compose.material3.Switch(checked = vm.lockOn, onCheckedChange = { vm.setAppLock(it) })
        }
        Button(onClick = { vm.ingest() }, enabled = !vm.loading, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(8.dp)); Text("Ingest last 30 days from this device")
        }
        if (vm.reports.isNotEmpty()) {
            LCCard(colors = CardDefaults.cardColors(containerColor = LC.Surface)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Last ingestion", color = LC.Text, fontWeight = FontWeight.SemiBold)
                    vm.reports.forEach { r ->
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Text(r.source, color = LC.Text2, modifier = Modifier.weight(1f), fontSize = 13.sp)
                            Text(if (r.status == "OK") "${r.count}" else r.status, color = if (r.status == "OK") LC.Direct else LC.Conflict, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        TextButton(onClick = { vm.clearDevice() }) { Text("Delete all ingested device data", color = LC.Conflict) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun key(k: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

@Composable
private fun SourceRow(t: SignalType, label: String, granted: Boolean, note: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(typeIcon(t), null, tint = typeColor(t), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = LC.Text, fontSize = 14.sp)
            note?.let { Text(it, color = LC.Text2, fontSize = 11.sp) }
        }
        if (note == null) Text(if (granted) "Granted" else "Off", color = if (granted) LC.Direct else LC.Text2, fontSize = 12.sp)
    }
}
