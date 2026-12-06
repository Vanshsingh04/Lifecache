package com.lifecache.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lifecache.data.SignalStore
import com.lifecache.engine.DAY
import com.lifecache.engine.DemoData
import com.lifecache.engine.ExperienceGraph
import com.lifecache.engine.LifeCacheEngine
import com.lifecache.engine.Reconstruction
import com.lifecache.engine.Signal
import com.lifecache.ingest.DeviceIngestor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime

enum class Screen { ONBOARDING, HOME, TIMELINE, GRAPH, SOURCES }

class LifeCacheViewModel(app: Application) : AndroidViewModel(app) {

    val engine = LifeCacheEngine()
    private val store = SignalStore(app)
    private val ingestor = DeviceIngestor(app)

    var screen by mutableStateOf(if (store.onboarded) Screen.HOME else Screen.ONBOARDING)
    var trailOn by mutableStateOf(store.trailOn)
    var lockOn by mutableStateOf(store.appLock)
    var feedback by mutableStateOf<Map<String, Boolean>>(store.loadFeedback())
    var loading by mutableStateOf(false)
    var graph by mutableStateOf<ExperienceGraph?>(null)
    var reconstruction by mutableStateOf<Reconstruction?>(null)
    var signals by mutableStateOf<List<Signal>>(emptyList())
    var reports by mutableStateOf<List<DeviceIngestor.Report>>(emptyList())
    var demoMode by mutableStateOf(store.demoMode)
    var query by mutableStateOf("What happened during my college presentation last Thursday?")
    var message by mutableStateOf<String?>(null)

    val suggestions = listOf(
        "What happened during my college presentation last Thursday?",
        "Birthday party on Saturday",
        "What did I do yesterday evening?",
        "Gym on Monday",
        "DBMS lab last Thursday"
    )

    init { rebuild() }

    fun rebuild() = viewModelScope.launch {
        loading = true
        // Build off the main thread, but only write Compose state back on the main thread.
        val (list, g) = withContext(Dispatchers.Default) {
            val all = mutableListOf<Signal>()
            if (store.demoMode) all += DemoData.generate(ZonedDateTime.now(engine.zone))
            all += store.loadIngested()
            all += store.loadLive()
            val unique = all.distinctBy { it.id }
            unique to engine.build(unique, if (store.demoMode) DemoData.places else emptyList())
        }
        signals = list
        graph = g
        loading = false
    }

    fun setDemo(on: Boolean) {
        store.demoMode = on; demoMode = on; reconstruction = null; rebuild()
    }

    fun ingest() = viewModelScope.launch {
        loading = true
        val (list, rep) = withContext(Dispatchers.IO) {
            ingestor.ingestAll(System.currentTimeMillis() - 30 * DAY, store.docTreeUri)
        }
        store.saveIngested(list)
        store.lastIngest = System.currentTimeMillis()
        reports = rep
        message = "Ingested ${list.size} signals from your device"
        rebuild()
    }

    fun captureLocation() = viewModelScope.launch {
        val s = withContext(Dispatchers.IO) { runCatching { ingestor.lastLocation() }.getOrNull() }
        if (s != null) { store.appendLive(s); message = "Location ping saved"; rebuild() }
        else message = "No location available (grant permission / turn on GPS)"
    }

    fun setDocTree(uri: String) { store.docTreeUri = uri; message = "Documents folder linked — tap Ingest" }

    fun finishOnboarding(openSources: Boolean) {
        store.onboarded = true
        if (openSources) setDemo(false)
        screen = if (openSources) Screen.SOURCES else Screen.HOME
    }

    fun setTrail(on: Boolean) {
        store.trailOn = on; trailOn = on
        val app = getApplication<Application>()
        if (on) com.lifecache.ingest.LocationLogger.enable(app) else com.lifecache.ingest.LocationLogger.disable(app)
        message = if (on) "Location trail on (about every 15 min)" else "Location trail off"
    }

    fun setAppLock(on: Boolean) {
        if (on && !com.lifecache.security.AppLock.available(getApplication<Application>())) {
            message = "Set up a screen lock or fingerprint in your phone settings first"
            return
        }
        store.appLock = on; lockOn = on
        message = if (on) "App lock on" else "App lock off"
    }

    /** Save the user's verdict on an inferred entry and refresh the open timeline in place. */
    fun giveFeedback(entryId: String, verdict: Boolean?) {
        store.setFeedback(entryId, verdict)
        feedback = store.loadFeedback()
        val g = graph ?: return
        val epId = reconstruction?.episodeId ?: return
        val fb = feedback
        viewModelScope.launch {
            reconstruction = withContext(Dispatchers.Default) { engine.reconstructEpisode(epId, g, query, fb) } ?: reconstruction
        }
    }

    fun exportText(): String? = reconstruction?.let { com.lifecache.data.TimelineExporter.toText(it, engine.fmt) }

    private val voice = com.lifecache.ingest.VoiceCapture(app)
    var listening by mutableStateOf(false)

    fun dictate() {
        listening = true; message = "Listening... speak your note"
        voice.start(
            onText = { text, ms ->
                listening = false
                val now = System.currentTimeMillis()
                val loc = runCatching { ingestor.lastLocation() }.getOrNull()
                store.appendLive(Signal(
                    id = "dict_$now", type = com.lifecache.engine.SignalType.VOICE_NOTE,
                    timestamp = now - ms, endTimestamp = now, title = "Dictated note", detail = text,
                    lat = loc?.lat, lon = loc?.lon, source = "Voice dictation",
                    meta = mapOf("transcript" to "true", "accuracyM" to (loc?.meta?.get("accuracyM") ?: "50"))
                ))
                message = "Saved: \"${text.take(60)}\""; rebuild()
            },
            onError = { listening = false; message = it }
        )
    }

    fun clearDevice() { store.clearAll(); feedback = emptyMap(); reports = emptyList(); rebuild() }

    fun ask(q: String = query) {
        val g = graph ?: return
        query = q
        viewModelScope.launch {
            loading = true
            val fb = feedback
            reconstruction = withContext(Dispatchers.Default) { engine.reconstruct(q, g, feedback = fb) }
            loading = false
            screen = Screen.TIMELINE
        }
    }

    fun openEpisode(id: String) {
        val g = graph ?: return
        viewModelScope.launch {
            val fb = feedback
            reconstruction = withContext(Dispatchers.Default) { engine.reconstructEpisode(id, g, query, fb) }
            screen = Screen.TIMELINE
        }
    }

    val device: DeviceIngestor get() = ingestor
}
