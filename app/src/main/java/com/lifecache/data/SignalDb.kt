package com.lifecache.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.lifecache.engine.Signal
import com.lifecache.engine.SignalType
import org.json.JSONObject

/**
 * Local SQLite store (framework SQLite, no extra dependency).
 * One table holds every raw signal. `origin` says how it arrived:
 *  - "ingested": bulk-read from the device; replaced wholesale on each ingest
 *  - "live": captured one at a time (notifications, location trail, dictation)
 */
class SignalDb private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "lifecache.db", null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE signals (
                id TEXT PRIMARY KEY,
                origin TEXT NOT NULL,
                type TEXT NOT NULL,
                ts INTEGER NOT NULL,
                end_ts INTEGER,
                title TEXT NOT NULL DEFAULT '',
                detail TEXT NOT NULL DEFAULT '',
                lat REAL,
                lon REAL,
                source TEXT NOT NULL DEFAULT '',
                meta TEXT NOT NULL DEFAULT '{}'
            )"""
        )
        db.execSQL("CREATE INDEX idx_signals_ts ON signals(ts)")
        db.execSQL("CREATE INDEX idx_signals_origin ON signals(origin)")
        createFeedback(db)
    }

    private fun createFeedback(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS feedback (entry_id TEXT PRIMARY KEY, verdict INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createFeedback(db) // v2: user feedback on inferred timeline entries
    }

    fun replaceOrigin(origin: String, list: List<Signal>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("signals", "origin = ?", arrayOf(origin))
            list.forEach { put(db, origin, it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun upsert(origin: String, s: Signal) = put(writableDatabase, origin, s)

    fun load(origin: String): List<Signal> = runCatching {
        val out = mutableListOf<Signal>()
        readableDatabase.query("signals", null, "origin = ?", arrayOf(origin), null, null, "ts ASC").use { c ->
            while (c.moveToNext()) out += fromCursor(c)
        }
        out
    }.getOrDefault(emptyList())

    fun clear() {
        writableDatabase.delete("signals", null, null)
        writableDatabase.delete("feedback", null, null)
    }

    /** verdict: true = user confirmed, false = user rejected, null = clear. */
    fun setFeedback(entryId: String, verdict: Boolean?) {
        if (verdict == null) { writableDatabase.delete("feedback", "entry_id = ?", arrayOf(entryId)); return }
        val v = ContentValues().apply { put("entry_id", entryId); put("verdict", if (verdict) 1 else 0) }
        writableDatabase.insertWithOnConflict("feedback", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadFeedback(): Map<String, Boolean> = runCatching {
        val out = mutableMapOf<String, Boolean>()
        readableDatabase.query("feedback", null, null, null, null, null, null).use { c ->
            while (c.moveToNext()) out[c.getString(c.getColumnIndexOrThrow("entry_id"))] = c.getInt(c.getColumnIndexOrThrow("verdict")) == 1
        }
        out
    }.getOrDefault(emptyMap())

    private fun put(db: SQLiteDatabase, origin: String, s: Signal) {
        val v = ContentValues().apply {
            put("id", s.id); put("origin", origin); put("type", s.type.name); put("ts", s.timestamp)
            if (s.endTimestamp != null) put("end_ts", s.endTimestamp) else putNull("end_ts")
            put("title", s.title); put("detail", s.detail)
            if (s.lat != null) put("lat", s.lat) else putNull("lat")
            if (s.lon != null) put("lon", s.lon) else putNull("lon")
            put("source", s.source)
            put("meta", JSONObject(s.meta as Map<*, *>).toString())
        }
        db.insertWithOnConflict("signals", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun fromCursor(c: Cursor): Signal {
        fun s(col: String) = c.getString(c.getColumnIndexOrThrow(col)) ?: ""
        fun idx(col: String) = c.getColumnIndexOrThrow(col)
        val meta = mutableMapOf<String, String>()
        runCatching {
            val o = JSONObject(s("meta"))
            o.keys().forEach { k -> meta[k] = o.getString(k) }
        }
        return Signal(
            id = s("id"),
            type = SignalType.valueOf(s("type")),
            timestamp = c.getLong(idx("ts")),
            endTimestamp = if (c.isNull(idx("end_ts"))) null else c.getLong(idx("end_ts")),
            title = s("title"), detail = s("detail"),
            lat = if (c.isNull(idx("lat"))) null else c.getDouble(idx("lat")),
            lon = if (c.isNull(idx("lon"))) null else c.getDouble(idx("lon")),
            source = s("source"), meta = meta
        )
    }

    companion object {
        private const val VERSION = 2
        @Volatile private var instance: SignalDb? = null
        fun get(ctx: Context): SignalDb =
            instance ?: synchronized(this) { instance ?: SignalDb(ctx.applicationContext).also { instance = it } }
    }
}
