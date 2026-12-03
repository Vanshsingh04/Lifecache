package com.lifecache.engine

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Stage 1 — Temporal alignment.
 *  - Scores how reliable each source is as evidence.
 *  - Fixes conflicting timestamps (EXIF capture time vs file time).
 *  - Merges duplicate copies of the same signal.
 *  - Resolves coordinates to places.
 *  - Detects physically impossible location jumps and quarantines the outlier.
 */
object Aligner {

    fun baseReliability(s: Signal): Double = when (s.type) {
        SignalType.PHOTO -> if (s.meta["exifTime"] != null) 0.93 else 0.82
        SignalType.SCREENSHOT -> 0.90
        SignalType.VOICE_NOTE -> 0.90
        SignalType.LOCATION -> {
            val acc = s.meta["accuracyM"]?.toDoubleOrNull() ?: 30.0
            when {
                acc <= 30 -> 0.88
                acc <= 100 -> 0.78
                else -> 0.60
            }
        }
        SignalType.MESSAGE -> 0.95
        SignalType.DOCUMENT -> if (s.meta["action"] == "shared") 0.90 else 0.78
        SignalType.APP_ACTIVITY -> 0.88
        SignalType.CALENDAR -> 0.55 // a plan is intent, not proof
    }

    class Result(
        val evidence: List<AlignedSignal>,
        val plans: List<AlignedSignal>,
        val contradictions: List<Contradiction>,
        val duplicatesMerged: Int
    )

    fun align(signals: List<Signal>, places: PlaceBook, fmt: Fmt): Result {
        val contradictions = mutableListOf<Contradiction>()
        val aligned = mutableListOf<AlignedSignal>()

        for (s in signals) {
            var t = s.timestamp
            var rel = baseReliability(s)
            val notes = mutableListOf<String>()

            // --- Timestamp conflict: EXIF capture time vs file/system time ---
            val exif = s.meta["exifTime"]?.toLongOrNull()
            if (exif != null && abs(exif - s.timestamp) > 5 * MIN) {
                val diff = abs(exif - s.timestamp)
                val hours = diff.toDouble() / HOUR
                val whole = hours.roundToLong()
                val nearWholeHour = whole in 1..14 && abs(hours - whole) * 60 < 2
                val resolution: String
                if (nearWholeHour && s.meta["exifOffset"] == null) {
                    resolution = "Gap is exactly ${whole}h → camera clock set to a different timezone. Kept system time ${fmt.hm(s.timestamp)}."
                } else {
                    t = exif
                    val why = if (s.meta["forwarded"] == "true") "it was received/forwarded later" else "the file was copied or edited later"
                    resolution = "Kept EXIF capture time ${fmt.hm(exif)}; file time ${fmt.hm(s.timestamp)} reflects when $why."
                }
                rel *= 0.95
                notes += "Timestamp corrected"
                contradictions += Contradiction(
                    id = "ts_${s.id}",
                    kind = ContradictionKind.TIMESTAMP_SKEW,
                    description = "'${s.title}': capture time ${fmt.hm(exif)} vs file time ${fmt.hm(s.timestamp)}.",
                    signalIds = listOf(s.id),
                    resolution = resolution
                )
            }

            val end = s.endTimestamp?.let { it + (t - s.timestamp) }
            val place = if (s.hasGeo) places.resolve(s.lat!!, s.lon!!) else null
            aligned += AlignedSignal(s, t, end, place, rel, notes)
        }

        // --- Duplicate merging ---
        aligned.sortBy { it.time }
        val kept = mutableListOf<AlignedSignal>()
        var merged = 0
        for (a in aligned) {
            val dup = kept.asReversed().take(25).firstOrNull {
                it.type == a.type && abs(it.time - a.time) < 90_000 && norm(it.signal.title) == norm(a.signal.title)
            }
            if (dup != null) {
                merged++
                dup.notes += "Merged duplicate '${a.signal.title}'"
                dup.reliability = minOf(0.99, dup.reliability + 0.02)
                contradictions += Contradiction(
                    id = "dup_${a.id}",
                    kind = ContradictionKind.DUPLICATE,
                    description = "'${a.signal.title}' and '${dup.signal.title}' are the same item stored twice.",
                    signalIds = listOf(dup.id, a.id),
                    resolution = "Merged into one piece of evidence so it isn't double-counted."
                )
            } else kept += a
        }

        val evidence = kept.filter { it.type != SignalType.CALENDAR }
        val plans = kept.filter { it.type == SignalType.CALENDAR }
        for (p in plans) {
            if (p.place == null) p.place = places.byName(p.signal.meta["location"])
        }

        contradictions += detectImpossibleTravel(evidence, fmt)
        return Result(evidence, plans, contradictions, merged)
    }

    private fun norm(title: String): String =
        title.lowercase()
            .replace(Regex("\\(\\d+\\)"), "")
            .replace(Regex("[-_ ]copy"), "")
            .replace(Regex("-\\d+(?=\\.[a-z0-9]+$)"), "")
            .replace(Regex("\\s+"), "")

    /** Flags location jumps faster than any ground travel and quarantines the outlier signal. */
    private fun detectImpossibleTravel(evidence: List<AlignedSignal>, fmt: Fmt): List<Contradiction> {
        val out = mutableListOf<Contradiction>()
        val geo = evidence.filter { it.signal.hasGeo }.sortedBy { it.time }
        var lastGood: AlignedSignal? = null
        for (i in geo.indices) {
            val cur = geo[i]
            val prev = lastGood
            if (prev == null) { lastGood = cur; continue }
            val d = Geo.distanceKm(prev.signal, cur.signal)
            val dtH = maxOf(abs(cur.time - prev.time), MIN).toDouble() / HOUR
            val speed = d / dtH
            if (d > 5 && speed > 250) {
                val next = geo.getOrNull(i + 1)
                val sandwiched = next != null && Geo.distanceKm(prev.signal, next.signal) < 2.0
                val forwarded = cur.signal.meta["forwarded"] == "true"
                if (forwarded || sandwiched) {
                    cur.locationOutlier = true
                    cur.place = null
                    cur.reliability *= 0.6
                    cur.notes += "Location ignored (impossible jump)"
                    val why = if (forwarded) "it was a forwarded/downloaded image" else "signals before and after agree with each other"
                    out += Contradiction(
                        id = "geo_${cur.id}",
                        kind = ContradictionKind.IMPOSSIBLE_TRAVEL,
                        description = "'${cur.signal.title}' is geotagged ${Fmt.km(d)} away, ${(abs(cur.time - prev.time) / MIN)} min after '${prev.signal.title}' (${speed.toInt()} km/h).",
                        signalIds = listOf(prev.id, cur.id),
                        resolution = "Its GPS tag was discarded as location evidence because $why. The item itself is kept."
                    )
                    continue // don't advance lastGood
                } else {
                    prev.reliability *= 0.85
                    cur.reliability *= 0.85
                    out += Contradiction(
                        id = "geo_${cur.id}",
                        kind = ContradictionKind.IMPOSSIBLE_TRAVEL,
                        description = "'${prev.signal.title}' (${fmt.hm(prev.time)}) and '${cur.signal.title}' (${fmt.hm(cur.time)}) are ${Fmt.km(d)} apart — ${speed.toInt()} km/h.",
                        signalIds = listOf(prev.id, cur.id),
                        resolution = "Unable to tell which is wrong; both down-weighted.",
                        resolved = false
                    )
                }
            }
            lastGood = cur
        }
        return out
    }
}
