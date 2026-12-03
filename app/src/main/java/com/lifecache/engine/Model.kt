package com.lifecache.engine

/**
 * Core data model of the LifeCache experience graph.
 * Pure Kotlin (no Android imports) so the engine can be unit-tested on the JVM.
 */

const val MIN = 60_000L
const val HOUR = 60 * MIN
const val DAY = 24 * HOUR

enum class SignalType(val label: String) {
    PHOTO("Photo"),
    SCREENSHOT("Screenshot"),
    VOICE_NOTE("Voice note"),
    LOCATION("Location"),
    CALENDAR("Calendar"),
    MESSAGE("Message"),
    DOCUMENT("Document"),
    APP_ACTIVITY("App activity")
}

/** One raw, fragmented personal signal exactly as ingested from the device. */
data class Signal(
    val id: String,
    val type: SignalType,
    val timestamp: Long,
    val endTimestamp: Long? = null,
    val title: String,
    val detail: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    val source: String = "",
    val meta: Map<String, String> = emptyMap()
) {
    val hasGeo: Boolean get() = lat != null && lon != null
}

data class Place(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Double = 180.0
)

/** A signal after temporal alignment, place resolution and reliability scoring. */
class AlignedSignal(
    val signal: Signal,
    var time: Long,
    var endTime: Long?,
    var place: Place?,
    var reliability: Double,
    val notes: MutableList<String> = mutableListOf(),
    var locationOutlier: Boolean = false,
    var inheritedPlace: Boolean = false
) {
    val id: String get() = signal.id
    val type: SignalType get() = signal.type
    val usableGeo: Boolean get() = signal.hasGeo && !locationOutlier
    val durationMin: Long get() = ((endTime ?: time) - time) / MIN
}

/** DIRECT = observed in a signal. INFERRED = reasoned by the engine. PLANNED = intent only (calendar). */
enum class Provenance { DIRECT, INFERRED, PLANNED }

enum class ContradictionKind(val label: String) {
    IMPOSSIBLE_TRAVEL("Impossible travel"),
    TIMESTAMP_SKEW("Timestamp conflict"),
    LOCATION_MISMATCH("Venue mismatch"),
    SCHEDULE_SHIFT("Schedule shift"),
    MESSAGE_VS_PLAN("Message vs plan"),
    DUPLICATE("Duplicate evidence")
}

data class Contradiction(
    val id: String,
    val kind: ContradictionKind,
    val description: String,
    val signalIds: List<String>,
    val resolution: String,
    val resolved: Boolean = true
)

data class TimelineEntry(
    val id: String,
    val time: Long,
    val endTime: Long?,
    val title: String,
    val description: String,
    val provenance: Provenance,
    val confidence: Double,
    val signalType: SignalType?,
    val evidenceIds: List<String>,
    val reasoning: String = "",
    val place: String? = null,
    val windowStart: Long? = null,
    val windowEnd: Long? = null,
    val flags: List<String> = emptyList()
)

/** A cluster of signals that belong to one real-world experience. */
class Episode(
    val id: String,
    val signals: MutableList<AlignedSignal> = mutableListOf(),
    val plans: MutableList<AlignedSignal> = mutableListOf()
) {
    var label: String = ""
    var dominantPlace: Place? = null

    val anchor: AlignedSignal? get() = plans.firstOrNull()

    val start: Long
        get() = if (signals.isNotEmpty()) signals.minOf { it.time } else plans.minOfOrNull { it.time } ?: 0L

    val end: Long
        get() = if (signals.isNotEmpty()) signals.maxOf { it.endTime ?: it.time }
        else plans.maxOfOrNull { it.endTime ?: it.time } ?: 0L

    val allIds: Set<String> get() = (signals.map { it.id } + plans.map { it.id }).toSet()
}

enum class EdgeKind { NEXT, SUPPORTS, CORROBORATES, CONTRADICTS }

data class GraphEdge(val from: String, val to: String, val kind: EdgeKind)

data class ParsedQuery(
    val raw: String,
    val rangeStart: Long?,
    val rangeEnd: Long?,
    val rangeLabel: String?,
    val keywords: List<String>,
    val expanded: Set<String>
)

data class Reconstruction(
    val query: ParsedQuery,
    val episodeId: String?,
    val title: String,
    val start: Long,
    val end: Long,
    val entries: List<TimelineEntry>,
    val contradictions: List<Contradiction>,
    val edges: List<GraphEdge>,
    val confidence: Double,
    val summary: String,
    val sourceTypes: Int,
    val signalCount: Int,
    val alternatives: List<Pair<String, String>>,
    val matchExplanation: String
) {
    val directCount: Int get() = entries.count { it.provenance == Provenance.DIRECT }
    val inferredCount: Int get() = entries.count { it.provenance == Provenance.INFERRED }
    val plannedCount: Int get() = entries.count { it.provenance == Provenance.PLANNED }
}
