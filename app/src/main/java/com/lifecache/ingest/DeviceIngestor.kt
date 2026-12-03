package com.lifecache.ingest

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.CalendarContract
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.lifecache.engine.MIN
import com.lifecache.engine.Signal
import com.lifecache.engine.SignalType
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Multimodal on-device ingestion. Every reader is independent and fails soft:
 * a missing permission just yields "permission needed" in the report.
 */
class DeviceIngestor(private val context: Context) {

    private val cr = context.contentResolver
    private val zone = ZoneId.systemDefault()

    data class Report(val source: String, val count: Int, val status: String)

    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    fun ingestAll(sinceMs: Long, docTree: String?): Pair<List<Signal>, List<Report>> {
        val out = mutableListOf<Signal>()
        val reports = mutableListOf<Report>()
        fun run(name: String, ok: Boolean, block: () -> List<Signal>) {
            if (!ok) { reports += Report(name, 0, "Permission needed"); return }
            val r = runCatching(block)
            r.onSuccess { out += it; reports += Report(name, it.size, "OK") }
            r.onFailure { reports += Report(name, 0, "Error: ${it.javaClass.simpleName}") }
        }
        run("Photos & screenshots", hasImages()) { photos(sinceMs) }
        run("Voice notes", hasAudio()) { audio(sinceMs) }
        run("Calendar", has(Manifest.permission.READ_CALENDAR)) { calendar(sinceMs) }
        run("Messages (SMS)", has(Manifest.permission.READ_SMS)) { sms(sinceMs) }
        run("App activity", hasUsageAccess()) { usage(sinceMs) }
        run("Location", has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION)) { listOfNotNull(lastLocation()) }
        if (docTree != null) run("Documents folder", true) { documents(Uri.parse(docTree), sinceMs) }
        else reports += Report("Documents folder", 0, "Pick a folder")
        return out to reports
    }

    fun hasImages() = if (Build.VERSION.SDK_INT >= 33) has(Manifest.permission.READ_MEDIA_IMAGES) ||
        (Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
    else has(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasAudio() = if (Build.VERSION.SDK_INT >= 33) has(Manifest.permission.READ_MEDIA_AUDIO)
    else has(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasUsageAccess(): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    // ------------------------------------------------------------------ Photos
    @Suppress("DEPRECATION")
    private fun photos(since: Long): List<Signal> {
        val out = mutableListOf<Signal>()
        val pathCol = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        val proj = arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.BUCKET_DISPLAY_NAME, pathCol
        )
        cr.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj,
            "${MediaStore.Images.Media.DATE_ADDED} >= ?", arrayOf((since / 1000).toString()),
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { c ->
            var exifReads = 0
            while (c.moveToNext() && out.size < 600) {
                val id = c.getLong(0)
                val name = c.getString(1) ?: "image"
                val taken = c.getLong(2)
                val added = c.getLong(3) * 1000
                val bucket = (c.getString(4) ?: "")
                val path = (c.getString(5) ?: "") + " " + bucket
                val lower = (path + " " + name).lowercase()
                val isShot = lower.contains("screenshot")
                val forwarded = listOf("whatsapp", "telegram", "download", "received", "instagram").any { lower.contains(it) }
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                val meta = mutableMapOf<String, String>()
                if (forwarded) meta["forwarded"] = "true"
                var lat: Double? = null
                var lon: Double? = null
                if (!isShot && exifReads < 300) {
                    exifReads++
                    readExif(uri)?.let { ex ->
                        ex.time?.let { meta["exifTime"] = it.toString() }
                        ex.offset?.let { meta["exifOffset"] = it }
                        ex.model?.let { meta["camera"] = it }
                        lat = ex.lat; lon = ex.lon
                    }
                }
                val fileTime = if (taken > 0 && !forwarded) taken else added
                if (isShot) {
                    val app = Regex("_([A-Za-z][A-Za-z0-9 .]+)\\.(png|jpg|jpeg|webp)$", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)
                    app?.let { meta["app"] = it.substringAfterLast('.') }
                    out += Signal("img_$id", SignalType.SCREENSHOT, fileTime, null, name, bucket, null, null, "MediaStore", meta)
                } else {
                    out += Signal("img_$id", SignalType.PHOTO, fileTime, null, name, listOfNotNull(meta["camera"], bucket.ifBlank { null }).joinToString(" · "),
                        lat, lon, if (forwarded) bucket else "Camera / EXIF", meta)
                }
            }
        }
        return out
    }

    private class Exif(val time: Long?, val offset: String?, val lat: Double?, val lon: Double?, val model: String?)

    private fun readExif(uri: Uri): Exif? = runCatching {
        val u = if (Build.VERSION.SDK_INT >= 29 && has(Manifest.permission.ACCESS_MEDIA_LOCATION))
            MediaStore.setRequireOriginal(uri) else uri
        cr.openInputStream(u)?.use { ins ->
            val ex = ExifInterface(ins)
            val dt = ex.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: ex.getAttribute(ExifInterface.TAG_DATETIME)
            val off = ex.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
            val time = dt?.let { s ->
                runCatching {
                    val ldt = LocalDateTime.parse(s, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
                    if (off != null) OffsetDateTime.of(ldt, java.time.ZoneOffset.of(off)).toInstant().toEpochMilli()
                    else ldt.atZone(zone).toInstant().toEpochMilli()
                }.getOrNull()
            }
            val ll = ex.latLong
            Exif(time, off, ll?.getOrNull(0), ll?.getOrNull(1), ex.getAttribute(ExifInterface.TAG_MODEL))
        }
    }.getOrNull()

    // ------------------------------------------------------------------ Audio
    @Suppress("DEPRECATION")
    private fun audio(since: Long): List<Signal> {
        val out = mutableListOf<Signal>()
        val pathCol = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        val proj = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.IS_MUSIC, pathCol
        )
        cr.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
            "${MediaStore.Audio.Media.DATE_ADDED} >= ?", arrayOf((since / 1000).toString()),
            "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        )?.use { c ->
            while (c.moveToNext() && out.size < 300) {
                val id = c.getLong(0)
                val name = c.getString(1) ?: "audio"
                val added = c.getLong(2) * 1000
                val dur = c.getLong(3)
                val isMusic = c.getInt(4) != 0
                val path = (c.getString(5) ?: "").lowercase()
                val voicey = listOf("record", "voice", "call", "sound", "audio", "whatsapp voice", "notes").any { path.contains(it) || name.lowercase().contains(it) }
                if (isMusic && !voicey) continue
                val start = if (dur > 0) added - dur else added // files are saved when recording ends
                val meta = mutableMapOf("durationMs" to dur.toString())
                if (path.contains("whatsapp")) meta["forwarded"] = "true"
                out += Signal("aud_$id", SignalType.VOICE_NOTE, start, if (dur > 0) added else null, name, path, null, null, "MediaStore audio", meta)
            }
        }
        return out
    }

    // ------------------------------------------------------------------ Calendar
    private fun calendar(since: Long): List<Signal> {
        val out = mutableListOf<Signal>()
        val now = System.currentTimeMillis()
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, since)
        ContentUris.appendId(builder, now + 7 * 24 * 60 * MIN)
        val proj = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.ALL_DAY
        )
        cr.query(builder.build(), proj, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext()) {
                if (c.getInt(6) == 1) continue // all-day events are too coarse
                val id = c.getLong(0)
                val begin = c.getLong(2)
                val meta = mutableMapOf<String, String>()
                c.getString(4)?.takeIf { it.isNotBlank() }?.let { meta["location"] = it }
                out += Signal("cal_${id}_$begin", SignalType.CALENDAR, begin, c.getLong(3), c.getString(1) ?: "Event",
                    (c.getString(5) ?: "").take(200), null, null, "Calendar", meta)
            }
        }
        return out
    }

    // ------------------------------------------------------------------ SMS
    private fun sms(since: Long): List<Signal> {
        val out = mutableListOf<Signal>()
        cr.query(
            Uri.parse("content://sms"), arrayOf("_id", "address", "body", "date", "type"),
            "date >= ?", arrayOf(since.toString()), "date DESC"
        )?.use { c ->
            while (c.moveToNext() && out.size < 500) {
                val type = c.getInt(4)
                if (type != 1 && type != 2) continue
                val addr = c.getString(1) ?: "unknown"
                out += Signal("sms_${c.getLong(0)}", SignalType.MESSAGE, c.getLong(3), null, "SMS",
                    (c.getString(2) ?: "").take(300), null, null, "SMS",
                    mapOf("contact" to addr, "direction" to if (type == 2) "sent" else "received"))
            }
        }
        return out
    }

    // ------------------------------------------------------------------ App usage
    private fun usage(since: Long): List<Signal> {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val events = usm.queryEvents(since, System.currentTimeMillis())
        val e = UsageEvents.Event()
        val open = mutableMapOf<String, Long>()
        val sessions = mutableListOf<Triple<String, Long, Long>>()
        val skip = setOf(context.packageName, "com.android.systemui", "android")
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            if (pkg in skip || pkg.contains("launcher")) continue
            when (e.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> open[pkg] = e.timeStamp
                UsageEvents.Event.MOVE_TO_BACKGROUND -> open.remove(pkg)?.let { st -> sessions += Triple(pkg, st, e.timeStamp) }
            }
        }
        // merge sessions of the same app separated by < 60 s
        val merged = mutableListOf<Triple<String, Long, Long>>()
        for (s in sessions.sortedBy { it.second }) {
            val i = merged.indexOfLast { it.first == s.first }
            if (i >= 0 && s.second - merged[i].third < 60_000) merged[i] = Triple(s.first, merged[i].second, s.third)
            else merged += s
        }
        val pm = context.packageManager
        return merged.filter { it.third - it.second >= 60_000 }.map { (pkg, st, en) ->
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg.substringAfterLast('.'))
            Signal("app_${pkg}_$st", SignalType.APP_ACTIVITY, st, en, label, pkg, null, null, "Usage stats", mapOf("app" to label, "package" to pkg))
        }.takeLast(800)
    }

    // ------------------------------------------------------------------ Location
    @SuppressLint("MissingPermission")
    fun lastLocation(): Signal? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val best = lm.getProviders(true).mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time } ?: return null
        return Signal("loc_${best.time}", SignalType.LOCATION, best.time, null, "Location fix", best.provider ?: "",
            best.latitude, best.longitude, "LocationManager", mapOf("accuracyM" to best.accuracy.toInt().toString()))
    }

    // ------------------------------------------------------------------ Documents (Storage Access Framework)
    private fun documents(tree: Uri, since: Long): List<Signal> {
        val out = mutableListOf<Signal>()
        val exts = setOf("pdf", "ppt", "pptx", "doc", "docx", "xls", "xlsx", "txt", "key", "odt", "odp", "csv")
        fun walk(docId: String, depth: Int) {
            if (depth > 3 || out.size > 400) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            cr.query(children, arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED
            ), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0); val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""; val mod = c.getLong(3)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { walk(id, depth + 1); continue }
                    if (name.substringAfterLast('.', "").lowercase() !in exts || mod < since) continue
                    out += Signal("doc_${id.hashCode()}_$mod", SignalType.DOCUMENT, mod, null, name, "Modified in picked folder",
                        null, null, "Files", mapOf("action" to "modified"))
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), 0)
        return out
    }
}
