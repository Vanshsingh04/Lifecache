package com.lifecache.engine

import java.time.ZoneId
import java.time.ZonedDateTime

/** The full temporally-aligned experience graph built from all signals. */
class ExperienceGraph(
    val evidence: List<AlignedSignal>,
    val plans: List<AlignedSignal>,
    val episodes: List<Episode>,
    val contradictions: List<Contradiction>,
    val places: PlaceBook,
    val duplicatesMerged: Int,
    val rawCount: Int
) {
    val byId: Map<String, AlignedSignal> = (evidence + plans).associateBy { it.id }
}

/**
 * LifeCache engine — fully on-device pipeline:
 *  ingest → align → place resolution → outlier rejection → clustering → contradiction checks
 *  → query → reconstruction (direct evidence + inferred events + confidence).
 */
class LifeCacheEngine(val zone: ZoneId = ZoneId.systemDefault()) {

    val fmt = Fmt(zone)
    private val parser = QueryParser(zone)

    fun build(signals: List<Signal>, knownPlaces: List<Place>): ExperienceGraph {
        val book = PlaceBook(knownPlaces)

        // Learn unknown places from coordinates seen at least twice (stay points).
        val coords = signals.filter { it.hasGeo && it.meta["forwarded"] != "true" }.map { it.lat!! to it.lon!! }
        val frequent = coords.filter { c -> coords.count { o -> Geo.distanceKm(c.first, c.second, o.first, o.second) < 0.2 } >= 2 }
        book.learn(frequent)

        // Name auto-learned places after calendar locations seen there.
        for (cal in signals.filter { it.type == SignalType.CALENDAR }) {
            val loc = cal.meta["location"] ?: continue
            if (book.byName(loc) != null) continue
            val end = cal.endTimestamp ?: (cal.timestamp + HOUR)
            val inside = signals.filter { it.hasGeo && it.timestamp in cal.timestamp..end && it.meta["forwarded"] != "true" }
            val p = inside.mapNotNull { book.resolve(it.lat!!, it.lon!!) }.groupBy { it.id }.maxByOrNull { it.value.size }?.value?.first()
            if (p != null && p.id.startsWith("auto_")) book.rename(p.id, loc)
        }

        val aligned = Aligner.align(signals, book, fmt)
        val episodes = Clusterer.cluster(aligned.evidence, aligned.plans, fmt)
        val contradictions = aligned.contradictions.toMutableList()
        for (ep in episodes) contradictions += PlanChecker.check(ep, aligned.evidence, fmt)

        return ExperienceGraph(aligned.evidence, aligned.plans, episodes, contradictions, book, aligned.duplicatesMerged, signals.size)
    }

    fun parse(query: String, now: ZonedDateTime = ZonedDateTime.now(zone)): ParsedQuery = parser.parse(query, now)

    fun reconstruct(query: String, g: ExperienceGraph, now: ZonedDateTime = ZonedDateTime.now(zone), feedback: Map<String, Boolean> = emptyMap()): Reconstruction {
        val pq = parser.parse(query, now)
        val ranked = rank(pq, g)
        if (ranked.isEmpty()) {
            val where = pq.rangeLabel?.let { " for $it" } ?: ""
            return Reconstruction(
                pq, null, "No matching experience", pq.rangeStart ?: 0, pq.rangeEnd ?: 0,
                emptyList(), emptyList(), emptyList(), 0.0,
                "No signals were found$where. Try another day or load more sources.",
                0, 0, emptyList(), ""
            )
        }
        val (best, score) = ranked.first()
        val alternatives = ranked.drop(1).take(4).map { (ep, _) -> ep.id to "${ep.label} · ${fmt.day(ep.start)} ${fmt.hm(ep.start)}" }
        val why = buildString {
            append("Matched ")
            if (pq.rangeLabel != null) append("date '${pq.rangeLabel}'")
            if (pq.keywords.isNotEmpty()) {
                if (pq.rangeLabel != null) append(" + ")
                append("keywords ${pq.keywords.joinToString(", ")}")
            }
            if (pq.rangeLabel == null && pq.keywords.isEmpty()) append("most recent activity")
            append(" (score ${"%.1f".format(score)})")
        }
        return applyFeedback(Reconstructor(g, fmt).build(best, pq, alternatives, why), feedback)
    }

    fun reconstructEpisode(episodeId: String, g: ExperienceGraph, query: String, feedback: Map<String, Boolean> = emptyMap()): Reconstruction? {
        val ep = g.episodes.firstOrNull { it.id == episodeId } ?: return null
        val pq = parser.parse(query, ZonedDateTime.now(zone))
        return applyFeedback(Reconstructor(g, fmt).build(ep, pq, emptyList(), "Selected manually"), feedback)
    }

    /**
     * Human-in-the-loop correction: a confirmed inference is treated as near-certain, a rejected one is kept
     * visible but marked and given minimal confidence. Direct evidence is never altered by feedback.
     */
    private fun applyFeedback(r: Reconstruction, fb: Map<String, Boolean>): Reconstruction {
        if (fb.isEmpty()) return r
        var up = 0
        var down = 0
        val entries = r.entries.map { e ->
            if (e.provenance == Provenance.DIRECT) return@map e
            when (fb[e.id]) {
                true -> { up++; e.copy(confidence = maxOf(e.confidence, 0.97), flags = e.flags + "Confirmed by you", reasoning = e.reasoning + " You confirmed this.") }
                false -> { down++; e.copy(confidence = 0.05, flags = e.flags + "Rejected by you", reasoning = e.reasoning + " You marked this as wrong.") }
                null -> e
            }
        }
        if (up + down == 0) return r
        return r.copy(entries = entries, confidence = (r.confidence + 0.01 * up - 0.03 * down).coerceIn(0.05, 0.99))
    }

    private fun rank(pq: ParsedQuery, g: ExperienceGraph): List<Pair<Episode, Double>> {
        val now = System.currentTimeMillis()
        return g.episodes.mapNotNull { ep ->
            var score = 0.0
            if (pq.rangeStart != null && pq.rangeEnd != null) {
                val overlaps = ep.end >= pq.rangeStart && ep.start <= pq.rangeEnd
                if (!overlaps) return@mapNotNull null
                score += 3.0
            }
            val text = buildString {
                append(ep.label).append(' ')
                ep.plans.forEach { append(it.signal.title).append(' ').append(it.signal.meta["location"] ?: "").append(' ') }
                ep.signals.forEach {
                    append(it.signal.title).append(' ').append(it.signal.detail).append(' ')
                    it.place?.let { p -> append(p.name).append(' ') }
                    it.signal.meta["app"]?.let { a -> append(a).append(' ') }
                }
            }
            val toks = QueryParser.tokens(text)
            for (k in pq.keywords) if (k in toks) score += 2.0
            for (k in pq.expanded - pq.keywords.toSet()) if (k in toks) score += 0.6
            if (pq.keywords.isNotEmpty() && score < 0.5) return@mapNotNull null
            score += 0.15 * minOf(ep.signals.size, 20) / 20.0
            if (ep.anchor != null) score += 0.3
            score += 0.1 * (1.0 - minOf(1.0, (now - ep.end).toDouble() / (30.0 * DAY)))
            ep to score
        }.sortedByDescending { it.second }
    }
}

/** Compares calendar plans with what the evidence shows actually happened. */
object PlanChecker {
    private val cancelRx = Regex("cancel|postpon|resched|called off|not happening", RegexOption.IGNORE_CASE)
    private val lateRx = Regex("running late|late by|delayed|be late|start(ing)? late", RegexOption.IGNORE_CASE)
    private val weak = setOf("the", "and", "for", "you", "are", "will", "with", "this", "that", "has", "have", "been",
        "not", "our", "your", "today", "tomorrow", "now", "all", "its", "can", "get")

    /** Distance from the planned venue beyond which a GPS fix shows the user was somewhere else. */
    private const val ELSEWHERE_KM = 1.0

    /** Signals inside the plan's time slot (with 30 min slack either side). */
    fun inWindow(p: AlignedSignal, ep: Episode): List<AlignedSignal> {
        val pEnd = p.endTime ?: (p.time + HOUR)
        return ep.signals.filter { it.time in (p.time - 30 * MIN)..(pEnd + 30 * MIN) }
    }

    /** True if a message names a place (at least two name words, or all of them). */
    fun mentions(m: AlignedSignal, place: Place): Boolean {
        val t = PlaceBook.tokens(m.signal.detail + " " + m.signal.title)
        val name = PlaceBook.tokens(place.name)
        return name.isNotEmpty() && (name.intersect(t).size >= 2 || t.containsAll(name))
    }

    /** True if a message is about this plan: it shares a meaningful word with the plan's title or venue. */
    fun refersTo(m: AlignedSignal, p: AlignedSignal): Boolean {
        fun words(s: String) = PlaceBook.tokens(s).filter { it.length >= 3 && it !in weak }.toSet()
        val plan = words(p.signal.title + " " + (p.signal.meta["location"] ?: ""))
        return words(m.signal.detail + " " + m.signal.title).intersect(plan).isNotEmpty()
    }

    /**
     * Evidence that the planned event actually took place. A GPS fix far from the planned venue is evidence of
     * being elsewhere, so it never counts. If most located evidence in the slot is far from the venue and no
     * message announced a move there, the user was somewhere else and nothing in the slot supports the plan.
     */
    fun support(p: AlignedSignal, ep: Episode, allEvidence: List<AlignedSignal>): List<AlignedSignal> {
        val inWin = inWindow(p, ep)
        val venue = p.place ?: return inWin
        fun far(s: AlignedSignal) = s.usableGeo && Geo.distanceKm(venue, s.signal) > ELSEWHERE_KM
        val located = inWin.filter { it.usableGeo }
        val farOnes = located.filter { far(it) }
        if (located.isNotEmpty() && farOnes.size * 2 > located.size) {
            val pEnd = p.endTime ?: (p.time + HOUR)
            val elsewhere = farOnes.mapNotNull { it.place }.groupBy { it.id }.maxByOrNull { it.value.size }?.value?.first()
            val announced = elsewhere != null && allEvidence.any {
                it.type == SignalType.MESSAGE && it.time in (p.time - DAY)..pEnd && mentions(it, elsewhere)
            }
            if (!announced) return emptyList()
        }
        return inWin.filter { !(it.type == SignalType.LOCATION && far(it)) }
    }

    fun check(ep: Episode, allEvidence: List<AlignedSignal>, fmt: Fmt): List<Contradiction> {
        val out = mutableListOf<Contradiction>()
        for (p in ep.plans) {
            val pEnd = p.endTime ?: (p.time + HOUR)
            val inWin = inWindow(p, ep)
            val support = support(p, ep, allEvidence)
            val msgs = allEvidence.filter {
                it.type == SignalType.MESSAGE && it.time in (p.time - DAY)..pEnd
            }
            val planPlace = p.place
            val dominant = inWin.filter { !it.inheritedPlace && !it.locationOutlier }
                .mapNotNull { it.place }.groupBy { it.id }.maxByOrNull { it.value.size }

            val happened = support.size >= 2

            // Venue mismatch (only meaningful if the event actually happened)
            if (happened && planPlace != null && dominant != null) {
                val d = dominant.value.first()
                if (d.id != planPlace.id && Geo.distanceKm(d, planPlace) > 0.15) {
                    val confirmMsg = msgs.firstOrNull { m -> mentions(m, d) }
                    val extra = confirmMsg?.let { " Consistent with message from ${it.signal.meta["contact"] ?: "contact"} at ${fmt.hm(it.time)}: \"${it.signal.detail.take(70)}\"." } ?: ""
                    out += Contradiction(
                        id = "venue_${p.id}",
                        kind = ContradictionKind.LOCATION_MISMATCH,
                        description = "Calendar says '${p.signal.meta["location"] ?: planPlace.name}', but ${dominant.value.size} geotagged signals place you at ${d.name} (${Fmt.km(Geo.distanceKm(d, planPlace))} away).",
                        signalIds = listOf(p.id) + dominant.value.let { _ -> inWin.filter { it.place?.id == d.id && !it.inheritedPlace }.map { it.id } } + listOfNotNull(confirmMsg?.id),
                        resolution = "Trusted observed evidence over the plan: the event happened at ${d.name}.$extra"
                    )
                }
            }

            // Cancellation messages (only those that are about this plan)
            msgs.firstOrNull { cancelRx.containsMatchIn(it.signal.detail) && refersTo(it, p) }?.let { m ->
                if (happened) {
                    out += Contradiction(
                        "cancel_${p.id}", ContradictionKind.MESSAGE_VS_PLAN,
                        "Message at ${fmt.hm(m.time)} suggests '${p.signal.title}' was cancelled, yet ${support.size} signals were captured during it.",
                        listOf(p.id, m.id),
                        "Evidence shows the event went ahead; the message likely referred to something else or was reversed."
                    )
                } else {
                    val elsewhere = dominant?.value?.first()?.takeIf { planPlace == null || it.id != planPlace.id }
                    out += Contradiction(
                        "cancel_${p.id}", ContradictionKind.MESSAGE_VS_PLAN,
                        "Calendar still lists '${p.signal.title}', but a message at ${fmt.hm(m.time)} says: \"${m.signal.detail.take(70)}\".",
                        listOf(p.id, m.id) + inWin.map { it.id },
                        "No evidence of the event during the slot" +
                            (elsewhere?.let { " (location shows you at ${it.name})" } ?: "") +
                            " → it most likely did not happen."
                    )
                }
            }

            // Schedule shift
            val core = support.filter { it.time >= p.time - 15 * MIN }
            val evPlaceId = dominant?.key ?: planPlace?.id
            val actualStart = core.firstOrNull { evPlaceId != null && it.place?.id == evPlaceId && !it.inheritedPlace }?.time
                ?: core.firstOrNull { it.type == SignalType.PHOTO || it.type == SignalType.VOICE_NOTE }?.time
            if (happened && actualStart != null && actualStart - p.time > 20 * MIN) {
                val late = msgs.firstOrNull { lateRx.containsMatchIn(it.signal.detail) }
                out += Contradiction(
                    "shift_${p.id}", ContradictionKind.SCHEDULE_SHIFT,
                    "Planned start ${fmt.hm(p.time)}, but activity only begins at ${fmt.hm(actualStart)} (+${(actualStart - p.time) / MIN} min).",
                    listOf(p.id) + listOfNotNull(late?.id) + core.filter { it.time == actualStart }.map { it.id },
                    "Timeline uses the observed start ${fmt.hm(actualStart)}." +
                        (late?.let { " Explained by message at ${fmt.hm(it.time)}: \"${it.signal.detail.take(60)}\"." } ?: "")
                )
            }
        }
        return out
    }
}
