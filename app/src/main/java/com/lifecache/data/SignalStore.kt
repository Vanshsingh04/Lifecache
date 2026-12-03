package com.lifecache.data

import android.content.Context
import com.lifecache.engine.Signal
import com.lifecache.engine.SignalType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Private on-device storage (app sandbox). Nothing is ever uploaded — the app has no INTERNET permission. */
class SignalStore(private val context: Context) {

    private val ingested = File(context.filesDir, "signals.json")
    private val live = File(context.filesDir, "live_signals.jsonl")
    private val prefs = context.getSharedPreferences("lifecache", Context.MODE_PRIVATE)

    var demoMode: Boolean
        get() = prefs.getBoolean("demo", true)
        set(v) = prefs.edit().putBoolean("demo", v).apply()

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    var trailOn: Boolean
        get() = prefs.getBoolean("trail", false)
        set(v) = prefs.edit().putBoolean("trail", v).apply()

    var docTreeUri: String?
        get() = prefs.getString("docTree", null)
        set(v) = prefs.edit().putString("docTree", v).apply()

    var lastIngest: Long
        get() = prefs.getLong("lastIngest", 0L)
        set(v) = prefs.edit().putLong("lastIngest", v).apply()

    fun saveIngested(list: List<Signal>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        ingested.writeText(arr.toString())
    }

    fun loadIngested(): List<Signal> = runCatching {
        if (!ingested.exists()) return emptyList()
        val arr = JSONArray(ingested.readText())
        (0 until arr.length()).map { signalFromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    /** Signals captured live (notification listener, manual location pings). */
    @Synchronized
    fun appendLive(s: Signal) {
        live.appendText(s.toJson().toString() + "\n")
    }

    fun loadLive(): List<Signal> = runCatching {
        if (!live.exists()) return emptyList()
        live.readLines().filter { it.isNotBlank() }.mapNotNull { line ->
            runCatching { signalFromJson(JSONObject(line)) }.getOrNull()
        }
    }.getOrDefault(emptyList())

    fun clearAll() {
        ingested.delete(); live.delete()
        prefs.edit().remove("lastIngest").apply()
    }

    companion object {
        fun Signal.toJson(): JSONObject = JSONObject().apply {
            put("id", id); put("type", type.name); put("ts", timestamp)
            endTimestamp?.let { put("end", it) }
            put("title", title); put("detail", detail)
            lat?.let { put("lat", it) }; lon?.let { put("lon", it) }
            put("source", source)
            put("meta", JSONObject(meta as Map<*, *>))
        }

        fun signalFromJson(o: JSONObject): Signal {
            val m = o.optJSONObject("meta")
            val meta = mutableMapOf<String, String>()
            m?.keys()?.forEach { k -> meta[k] = m.getString(k) }
            return Signal(
                id = o.getString("id"),
                type = SignalType.valueOf(o.getString("type")),
                timestamp = o.getLong("ts"),
                endTimestamp = if (o.has("end")) o.getLong("end") else null,
                title = o.optString("title"),
                detail = o.optString("detail"),
                lat = if (o.has("lat")) o.getDouble("lat") else null,
                lon = if (o.has("lon")) o.getDouble("lon") else null,
                source = o.optString("source"),
                meta = meta
            )
        }
    }
}
