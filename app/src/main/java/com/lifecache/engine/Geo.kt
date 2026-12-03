package com.lifecache.engine

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }

    fun distanceKm(a: Signal, b: Signal): Double =
        distanceKm(a.lat!!, a.lon!!, b.lat!!, b.lon!!)

    fun distanceKm(a: Place, b: Place): Double = distanceKm(a.lat, a.lon, b.lat, b.lon)

    fun distanceKm(p: Place, s: Signal): Double = distanceKm(p.lat, p.lon, s.lat!!, s.lon!!)

    /** Average urban travel speed used to estimate travel time between places. */
    const val CITY_SPEED_KMH = 25.0

    fun travelMs(km: Double): Long = maxOf(3 * MIN, (km / CITY_SPEED_KMH * HOUR).toLong())
}

/** Registry of meaningful places. Known places come from the user / demo; unknown ones are auto-learned. */
class PlaceBook(known: List<Place>) {
    private val places = known.toMutableList()
    private var autoCounter = 1

    fun all(): List<Place> = places.toList()

    fun resolve(lat: Double, lon: Double): Place? =
        places.map { it to Geo.distanceKm(it.lat, it.lon, lat, lon) * 1000 }
            .filter { (p, d) -> d <= p.radiusM }
            .minByOrNull { it.second }?.first

    /** Fuzzy match free text (e.g. a calendar location) to a known place by meaningful-token overlap. */
    fun byName(text: String?): Place? {
        if (text.isNullOrBlank()) return null
        val q = tokens(text)
        if (q.isEmpty()) return null
        return places.map { it to tokens(it.name).intersect(q).size }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }?.first
    }

    /** Create anonymous places for frequently-seen coordinates that match nothing known. */
    fun learn(coords: List<Pair<Double, Double>>) {
        for ((lat, lon) in coords) {
            if (resolve(lat, lon) == null) {
                places += Place("auto_${autoCounter}", "Place ${autoCounter}", lat, lon, 200.0)
                autoCounter++
            }
        }
    }

    fun rename(id: String, newName: String) {
        val i = places.indexOfFirst { it.id == id }
        if (i >= 0) places[i] = places[i].copy(name = newName)
    }

    companion object {
        private val generic = setOf("the", "and", "room", "near", "floor", "building", "road", "street", "place")
        fun tokens(s: String): Set<String> =
            Regex("[a-z0-9]+").findAll(s.lowercase()).map { it.value }
                .filter { it.length > 1 && it !in generic }.toSet()
    }
}

/** Time formatting helper bound to the user's zone. */
class Fmt(val zone: ZoneId) {
    private val hm = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val full = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH)

    fun hm(ms: Long): String = hm.format(Instant.ofEpochMilli(ms).atZone(zone))
    fun day(ms: Long): String = day.format(Instant.ofEpochMilli(ms).atZone(zone))
    fun full(ms: Long): String = full.format(Instant.ofEpochMilli(ms).atZone(zone))
    fun hourOf(ms: Long): Int = Instant.ofEpochMilli(ms).atZone(zone).hour

    fun partOfDay(ms: Long): String = when (hourOf(ms)) {
        in 5..11 -> "morning"
        in 12..16 -> "afternoon"
        in 17..21 -> "evening"
        else -> "night"
    }

    companion object {
        fun km(d: Double): String = if (d < 1) "${(d * 1000).toInt()} m" else String.format(Locale.ENGLISH, "%.1f km", d)
        fun pct(c: Double): String = "${(c * 100).toInt()}%"
    }
}
