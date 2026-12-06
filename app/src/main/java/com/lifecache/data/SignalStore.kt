package com.lifecache.data

import android.content.Context
import com.lifecache.engine.Signal
import java.io.File

/**
 * Private on-device storage in the app sandbox. Signals live in SQLite (SignalDb); small settings
 * live in SharedPreferences. Nothing is uploaded: the app has no INTERNET permission.
 */
class SignalStore(context: Context) {

    private val db = SignalDb.get(context)
    private val prefs = context.getSharedPreferences("lifecache", Context.MODE_PRIVATE)

    init {
        // Remove files written by the earliest prototype, which stored signals as JSON.
        File(context.filesDir, "signals.json").delete()
        File(context.filesDir, "live_signals.jsonl").delete()
    }

    var demoMode: Boolean
        get() = prefs.getBoolean("demo", true)
        set(v) = prefs.edit().putBoolean("demo", v).apply()

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    var trailOn: Boolean
        get() = prefs.getBoolean("trail", false)
        set(v) = prefs.edit().putBoolean("trail", v).apply()

    /** Require biometric or device credential to open the app. */
    var appLock: Boolean
        get() = prefs.getBoolean("appLock", false)
        set(v) = prefs.edit().putBoolean("appLock", v).apply()

    var docTreeUri: String?
        get() = prefs.getString("docTree", null)
        set(v) = prefs.edit().putString("docTree", v).apply()

    var lastIngest: Long
        get() = prefs.getLong("lastIngest", 0L)
        set(v) = prefs.edit().putLong("lastIngest", v).apply()

    fun saveIngested(list: List<Signal>) = db.replaceOrigin(ORIGIN_INGESTED, list)
    fun loadIngested(): List<Signal> = db.load(ORIGIN_INGESTED)

    /** Signals captured live (notification listener, location trail, dictation). */
    fun appendLive(s: Signal) = db.upsert(ORIGIN_LIVE, s)
    fun loadLive(): List<Signal> = db.load(ORIGIN_LIVE)

    fun setFeedback(entryId: String, verdict: Boolean?) = db.setFeedback(entryId, verdict)
    fun loadFeedback(): Map<String, Boolean> = db.loadFeedback()

    fun clearAll() {
        db.clear()
        prefs.edit().remove("lastIngest").apply()
    }

    companion object {
        private const val ORIGIN_INGESTED = "ingested"
        private const val ORIGIN_LIVE = "live"
    }
}
