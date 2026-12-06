package com.lifecache.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * A realistic synthetic week of personal signals, generated relative to "now" so that
 * "last Thursday", "yesterday", etc. always resolve to data. Deliberately contains
 * contradictions (venue change, forwarded geotagged photo, timestamp skew, duplicate photo,
 * a cancelled class, a late party start) to demonstrate the engine.
 */
object DemoData {

    val HOME = Place("home", "Home", 12.9352, 77.6245, 150.0)
    val MAIN_BLOCK = Place("main_block", "Campus Main Block", 12.9719, 77.5937, 150.0)
    val SEMINAR = Place("seminar", "Seminar Hall (Block C)", 12.9749, 77.5937, 120.0)
    val CAFE = Place("cafe", "Cafe Mocha", 12.9719, 77.6030, 120.0)
    val GYM = Place("gym", "FitZone Gym", 12.9381, 77.6272, 120.0)
    val PARTY = Place("party", "Skyline Rooftop, Indiranagar", 12.9784, 77.6408, 150.0)
    val GOA = Place("goa", "Baga Beach, Goa", 15.5527, 73.7517, 500.0)

    val places = listOf(HOME, MAIN_BLOCK, SEMINAR, CAFE, GYM, PARTY, GOA)

    fun generate(now: ZonedDateTime): List<Signal> {
        val zone = now.zone
        val today = now.toLocalDate()
        fun lastDow(d: DayOfWeek, strict: Boolean = true): LocalDate {
            var x = if (strict) today.minusDays(1) else today
            while (x.dayOfWeek != d) x = x.minusDays(1)
            return x
        }
        val out = mutableListOf<Signal>()
        var n = 0
        fun t(day: LocalDate, hh: Int, mm: Int): Long = day.atTime(hh, mm).atZone(zone).toInstant().toEpochMilli()
        fun add(
            type: SignalType, day: LocalDate, hh: Int, mm: Int, title: String, detail: String = "",
            p: Place? = null, endMin: Int? = null, source: String = "", meta: Map<String, String> = emptyMap(),
            dLat: Double = 0.0, dLon: Double = 0.0
        ) {
            val ts = t(day, hh, mm)
            out += Signal(
                id = "demo_${n++}", type = type, timestamp = ts, endTimestamp = endMin?.let { ts + it * MIN },
                title = title, detail = detail, lat = p?.lat?.plus(dLat), lon = p?.lon?.plus(dLon),
                source = source.ifBlank { defaultSource(type) }, meta = meta
            )
        }
        fun ping(day: LocalDate, hh: Int, mm: Int, p: Place, acc: Int = 15, dLat: Double = 0.0, dLon: Double = 0.0) =
            add(SignalType.LOCATION, day, hh, mm, "Location fix", p = p, dLat = dLat, dLon = dLon, meta = mapOf("accuracyM" to "$acc"))

        // ================= LAST THURSDAY — college presentation =================
        val thu = lastDow(DayOfWeek.THURSDAY)
        val wed = thu.minusDays(1)
        add(SignalType.CALENDAR, thu, 10, 0, "Final Year Project Presentation", "Panel: Prof. Mehta, Dr. Rao",
            endMin = 60, meta = mapOf("location" to "Room 204, Main Block"))
        add(SignalType.MESSAGE, wed, 21, 15, "Message", "Reminder: final presentations start 10 AM sharp tomorrow, Room 204.",
            meta = mapOf("contact" to "Prof. Mehta", "direction" to "received"))
        ping(thu, 7, 40, HOME); ping(thu, 8, 10, HOME); ping(thu, 8, 32, HOME, acc = 20)
        add(SignalType.APP_ACTIVITY, thu, 8, 15, "Spotify", endMin = 12, meta = mapOf("app" to "Spotify"))
        ping(thu, 8, 44, HOME, acc = 35, dLat = 0.0060, dLon = -0.0070)   // leaving, on the road
        ping(thu, 8, 58, HOME, acc = 40, dLat = 0.0300, dLon = -0.0250)   // in transit, ~4.5 km on
        ping(thu, 9, 12, MAIN_BLOCK, acc = 12)
        add(SignalType.SCREENSHOT, thu, 9, 25, "Screenshot_WhatsApp_FYP-Team.png", meta = mapOf("app" to "WhatsApp"))
        add(SignalType.APP_ACTIVITY, thu, 9, 38, "PowerPoint", "Rehearsal pass through slides", endMin = 20, meta = mapOf("app" to "PowerPoint"))
        add(SignalType.DOCUMENT, thu, 9, 40, "LifeCache_Final.pptx", "Opened from Downloads · 24 slides", meta = mapOf("action" to "opened"))
        add(SignalType.MESSAGE, thu, 9, 52, "Message", "Venue changed to Seminar Hall, Block C. Same time, come fast!",
            meta = mapOf("contact" to "Riya (FYP team)", "direction" to "received"))
        ping(thu, 9, 58, SEMINAR, acc = 10)
        add(SignalType.VOICE_NOTE, thu, 10, 3, "Recording_017.m4a", endMin = 16, meta = mapOf("app" to "Recorder"))
        add(SignalType.PHOTO, thu, 10, 21, "IMG_2041.jpg", "Pixel 7 · f/1.9", p = SEMINAR, dLat = 0.0001,
            meta = mapOf("exifTime" to t(thu, 10, 21).toString()))
        add(SignalType.PHOTO, thu, 10, 21, "IMG_2041(1).jpg", "Pixel 7 · cloud backup copy", p = SEMINAR, dLat = 0.0001,
            meta = mapOf("exifTime" to t(thu, 10, 21).toString()))
        // Group photo sent by a friend: file arrived 10:58, but EXIF says captured 10:24
        add(SignalType.PHOTO, thu, 10, 58, "IMG-20261126-WA0007.jpg", "Group photo with panel", p = SEMINAR, dLon = 0.0002,
            source = "WhatsApp Images", meta = mapOf("exifTime" to t(thu, 10, 24).toString(), "forwarded" to "true", "contact" to "Arjun"))
        // Forwarded holiday photo with a Goa geotag — impossible travel
        add(SignalType.PHOTO, thu, 10, 32, "IMG-20261126-WA0009.jpg", "Beach sunset", p = GOA,
            source = "WhatsApp Images", meta = mapOf("forwarded" to "true", "contact" to "Family group"))
        add(SignalType.MESSAGE, thu, 10, 45, "Message", "Sir, sharing our final report as discussed.",
            meta = mapOf("contact" to "Prof. Mehta", "direction" to "sent", "attachment" to "LifeCache_Report.pdf"))
        add(SignalType.DOCUMENT, thu, 10, 45, "LifeCache_Report.pdf", "Shared via Gmail", meta = mapOf("action" to "shared"))
        add(SignalType.SCREENSHOT, thu, 10, 50, "Screenshot_Forms_Feedback.png", meta = mapOf("app" to "Google Forms"))
        ping(thu, 11, 20, CAFE, acc = 18)
        add(SignalType.PHOTO, thu, 11, 26, "IMG_2043.jpg", "Cold coffee", p = CAFE, meta = mapOf("exifTime" to t(thu, 11, 26).toString()))
        add(SignalType.APP_ACTIVITY, thu, 11, 41, "Google Pay", endMin = 1, meta = mapOf("app" to "Google Pay"))
        add(SignalType.MESSAGE, thu, 11, 44, "Message", "Done!! Presentation went really well 🎉",
            meta = mapOf("contact" to "Mom", "direction" to "sent"))
        ping(thu, 12, 5, CAFE, acc = 20)
        // Afternoon class that was cancelled
        add(SignalType.CALENDAR, thu, 15, 0, "DBMS Lab", "Weekly lab", endMin = 120, meta = mapOf("location" to "Lab 3, Main Block"))
        add(SignalType.MESSAGE, thu, 13, 10, "Message", "DBMS lab is cancelled today, faculty on leave.",
            meta = mapOf("contact" to "Class Rep", "direction" to "received"))
        ping(thu, 13, 40, HOME); ping(thu, 16, 30, HOME)

        // ================= LAST SATURDAY — birthday party =================
        val sat = lastDow(DayOfWeek.SATURDAY)
        add(SignalType.CALENDAR, sat, 19, 0, "Neha's Birthday Party", endMin = 180, meta = mapOf("location" to "Skyline Rooftop, Indiranagar"))
        add(SignalType.MESSAGE, sat, 18, 40, "Message", "Running late, will be there by 8!",
            meta = mapOf("contact" to "Neha", "direction" to "sent"))
        ping(sat, 18, 30, HOME)
        ping(sat, 19, 55, PARTY)
        add(SignalType.PHOTO, sat, 20, 12, "IMG_1988.jpg", "Cake cutting", p = PARTY, meta = mapOf("exifTime" to t(sat, 20, 12).toString()))
        add(SignalType.PHOTO, sat, 20, 14, "IMG_1989.jpg", "Group selfie", p = PARTY, meta = mapOf("exifTime" to t(sat, 20, 14).toString()))
        add(SignalType.VOICE_NOTE, sat, 20, 30, "Voice_Birthday_Song.m4a", endMin = 2)
        add(SignalType.APP_ACTIVITY, sat, 21, 5, "Instagram", "Posted story", endMin = 9, meta = mapOf("app" to "Instagram"))
        add(SignalType.PHOTO, sat, 21, 40, "IMG_1995.jpg", "City view", p = PARTY, meta = mapOf("exifTime" to t(sat, 21, 40).toString()))
        add(SignalType.APP_ACTIVITY, sat, 22, 35, "Uber", "Ride home", endMin = 4, meta = mapOf("app" to "Uber"))
        ping(sat, 23, 15, HOME)

        // ================= LAST MONDAY — gym =================
        val mon = lastDow(DayOfWeek.MONDAY)
        ping(mon, 6, 20, HOME)
        ping(mon, 6, 42, GYM)
        add(SignalType.APP_ACTIVITY, mon, 6, 45, "Strava", "Strength workout", endMin = 52, meta = mapOf("app" to "Strava"))
        add(SignalType.SCREENSHOT, mon, 7, 40, "Screenshot_Strava_Summary.png", meta = mapOf("app" to "Strava"))
        ping(mon, 7, 50, GYM)
        ping(mon, 8, 10, HOME)

        // ================= YESTERDAY — team meeting at cafe =================
        val y = today.minusDays(1)
        // When yesterday was the party Saturday, hold the sync in the afternoon so the two scenarios don't overlap.
        val h = if (y == sat) -3 else 0
        add(SignalType.CALENDAR, y, 17 + h, 30, "Hackathon team sync", endMin = 60, meta = mapOf("location" to "Cafe Mocha"))
        ping(y, 16 + h, 50, HOME)
        ping(y, 17 + h, 32, CAFE)
        add(SignalType.DOCUMENT, y, 17 + h, 40, "LifeCache_Architecture.docx", "Edited", meta = mapOf("action" to "modified"))
        add(SignalType.PHOTO, y, 17 + h, 55, "IMG_2101.jpg", "Whiteboard sketch", p = CAFE, meta = mapOf("exifTime" to t(y, 17 + h, 55).toString()))
        add(SignalType.VOICE_NOTE, y, 18 + h, 5, "Meeting_notes.m4a", endMin = 9)
        add(SignalType.APP_ACTIVITY, y, 18 + h, 40, "PhonePe", endMin = 1, meta = mapOf("app" to "PhonePe"))
        ping(y, 19 + h, 20, HOME)

        return out
    }

    private fun defaultSource(t: SignalType) = when (t) {
        SignalType.PHOTO -> "Camera / EXIF"
        SignalType.SCREENSHOT -> "Screenshots"
        SignalType.VOICE_NOTE -> "Recorder"
        SignalType.LOCATION -> "Fused location"
        SignalType.CALENDAR -> "Calendar"
        SignalType.MESSAGE -> "SMS / chat"
        SignalType.DOCUMENT -> "Files"
        SignalType.APP_ACTIVITY -> "Usage stats"
    }
}
