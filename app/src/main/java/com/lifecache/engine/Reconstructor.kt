package com.lifecache.engine

import kotlin.math.abs

/**
 * Stage 3 — Timeline reconstruction for one episode.
 * Produces DIRECT entries (one per observed signal), INFERRED entries (missing events reasoned from
 * evidence, each with an explanation and time window) and PLANNED entries (calendar intent with no proof).
 */
class Reconstructor(private val g: ExperienceGraph, private val fmt: Fmt) {

    private val paymentApps = listOf("gpay", "google pay", "phonepe", "paytm", "bhim", "upi", "wallet")
    private val presentationWords = setOf("present", "presentation", "ppt", "pptx", "slide", "deck", "pitch", "seminar", "viva", "talk", "demo", "keynote", "powerpoint")

    fun build(ep: Episode, pq: ParsedQuery, alternatives: List<Pair<String, String>>, why: String): Reconstruction {
        val sigs = ep.signals.sortedBy { it.time }
        val entries = mutableListOf<TimelineEntry>()
        val signalToEntry = mutableMapOf<String, String>()

        // ---------- DIRECT evidence ----------
        var lastLocPlace: String? = "__none__"
        var lastLocEntry: String? = null
        for (s in sigs) {
            if (s.type == SignalType.LOCATION) {
                val key = s.place?.id ?: "transit"
                if (key == lastLocPlace && lastLocEntry != null) {
                    signalToEntry[s.id] = lastLocEntry // collapse repeated pings at the same place
                    continue
                }
                lastLocPlace = key
            }
            val (title, desc) = narrate(s)
            val (conf, backers) = corroborated(s, sigs)
            val backedBy = if (backers.isEmpty()) " No other source type within 15 min, so confidence is the source reliability alone."
            else " Corroborated by " + backers.joinToString(", ") { "${it.type.label.lowercase()} at ${fmt.hm(it.time)}" } +
                " (independent source types within 15 min), giving ${Fmt.pct(conf)}."
            val e = TimelineEntry(
                id = "d_${s.id}", time = s.time, endTime = s.endTime, title = title, description = desc,
                provenance = Provenance.DIRECT, confidence = conf, signalType = s.type,
                evidenceIds = listOf(s.id), place = s.place?.name,
                reasoning = "Observed directly in ${s.type.label.lowercase()} (${s.signal.source}). Source reliability ${Fmt.pct(s.reliability)}." +
                    backedBy + (if (s.inheritedPlace) " Place inferred from neighbouring signals." else ""),
                flags = s.notes.toList()
            )
            entries += e
            signalToEntry[s.id] = e.id
            if (s.type == SignalType.LOCATION) lastLocEntry = e.id
        }

        // ---------- INFERRED: arrival / moves / departure ----------
        inferArrival(sigs)?.let { entries += it }
        entries += inferMoves(sigs)
        inferDeparture(sigs)?.let { entries += it }

        // ---------- INFERRED / PLANNED: plan outcomes ----------
        for (p in ep.plans) entries += planOutcome(p, ep)

        // ---------- INFERRED: activity rules ----------
        inferPresentation(ep, sigs)?.let { entries += it }
        entries += inferPayments(sigs)
        entries += inferGaps(sigs)

        entries.sortWith(compareBy<TimelineEntry> { it.time }.thenBy { it.provenance.ordinal })

        val contradictions = g.contradictions.filter { c -> c.signalIds.any { it in ep.allIds } }
        val edges = buildEdges(entries, contradictions, signalToEntry)

        val types = sigs.map { it.type }.distinct()
        val confidence = overallConfidence(sigs, contradictions)
        val start = entries.minOfOrNull { it.time } ?: ep.start
        val end = entries.maxOfOrNull { it.endTime ?: it.time } ?: ep.end
        val dir = entries.count { it.provenance == Provenance.DIRECT }
        val inf = entries.count { it.provenance == Provenance.INFERRED }
        val summary = if (sigs.isEmpty()) {
            "'${ep.label}' was planned for ${fmt.full(ep.start)}, but no device signal confirms it happened."
        } else buildString {
            append("Reconstructed '${ep.label}' on ${fmt.day(start)}, ${fmt.hm(start)}–${fmt.hm(end)}")
            ep.dominantPlace?.let { append(" at ${it.name}") }
            append(" from ${sigs.size} signals across ${types.size} source types. ")
            append("$dir direct, $inf inferred")
            if (contradictions.isNotEmpty()) append(", ${contradictions.size} contradiction(s) handled")
            append(". Overall confidence ${Fmt.pct(confidence)}.")
        }

        return Reconstruction(
            pq, ep.id, ep.label, start, end, entries, contradictions, edges, confidence, summary,
            types.size, sigs.size, alternatives, why
        )
    }

    // ---------------------------------------------------------------- narration
    private fun narrate(s: AlignedSignal): Pair<String, String> {
        val m = s.signal.meta
        val at = s.place?.let { " at ${it.name}" } ?: ""
        return when (s.type) {
            SignalType.PHOTO ->
                if (m["forwarded"] == "true") "Received photo${if (m["contact"] != null) " from ${m["contact"]}" else ""}" to "${s.signal.title} · ${s.signal.detail}"
                else "Captured photograph$at" to listOf(s.signal.title, s.signal.detail).filter { it.isNotBlank() }.joinToString(" · ")
            SignalType.SCREENSHOT -> "Took screenshot${m["app"]?.let { " of $it" } ?: ""}" to s.signal.title
            SignalType.VOICE_NOTE ->
                if (m["transcript"] == "true") "Dictated note${s.place?.let { " at ${it.name}" } ?: ""}" to "\"${s.signal.detail}\""
                else "Recorded audio (${maxOf(1, s.durationMin)} min)" to "${s.signal.title}${if (s.endTime != null) " · ${fmt.hm(s.time)}–${fmt.hm(s.endTime!!)}" else ""}"
            SignalType.LOCATION -> (if (s.place != null) "At ${s.place!!.name}" else "In transit") to
                "GPS fix ${"%.4f".format(s.signal.lat)}, ${"%.4f".format(s.signal.lon)} (±${m["accuracyM"] ?: "?"} m)"
            SignalType.MESSAGE -> {
                val who = m["contact"] ?: "contact"
                val att = m["attachment"]
                when {
                    att != null && m["direction"] == "sent" -> "Shared $att with $who" to "\"${s.signal.detail}\""
                    m["direction"] == "sent" -> "Messaged $who" to "\"${s.signal.detail}\""
                    else -> "Message from $who" to "\"${s.signal.detail}\""
                }
            }
            SignalType.DOCUMENT -> {
                val verb = when (m["action"]) { "shared" -> "Shared"; "modified" -> "Edited"; "created" -> "Created"; else -> "Opened" }
                "$verb ${s.signal.title}" to (s.signal.detail.ifBlank { "Document activity" })
            }
            SignalType.APP_ACTIVITY -> "Used ${m["app"] ?: s.signal.title} (${maxOf(1, s.durationMin)} min)" to (s.signal.detail.ifBlank { "Foreground app session" })
            SignalType.CALENDAR -> s.signal.title to s.signal.detail
        }
    }

    // ---------------------------------------------------------------- confidence
    /** Noisy-OR corroboration: independent sources near the same moment raise confidence. */
    private fun corroborated(s: AlignedSignal, sigs: List<AlignedSignal>): Pair<Double, List<AlignedSignal>> {
        val support = sigs.filter {
            it !== s && it.type != s.type && abs(it.time - s.time) <= 15 * MIN &&
                (it.place == null || s.place == null || it.place?.id == s.place?.id)
        }.groupBy { it.type }.map { (_, v) -> v.maxByOrNull { it.reliability }!! }.sortedBy { it.time }
        var miss = 1 - s.reliability
        for (b in support) miss *= (1 - 0.3 * b.reliability)
        return (1 - miss).coerceIn(0.05, 0.99) to support
    }

    private fun overallConfidence(sigs: List<AlignedSignal>, cs: List<Contradiction>): Double {
        if (sigs.isEmpty()) return 0.2
        var miss = 1.0
        sigs.groupBy { it.type }.forEach { (_, v) -> miss *= (1 - 0.55 * v.maxOf { it.reliability }) }
        var c = 1 - miss
        c -= cs.count { !it.resolved } * 0.08
        c -= cs.count { it.resolved } * 0.015
        return c.coerceIn(0.05, 0.99)
    }

    private fun windowConfidence(windowMs: Long, base: Double): Double = base * when {
        windowMs <= 15 * MIN -> 0.88
        windowMs <= 45 * MIN -> 0.72
        else -> 0.5
    }

    // ---------------------------------------------------------------- inference rules
    private fun inferArrival(sigs: List<AlignedSignal>): TimelineEntry? {
        val first = sigs.firstOrNull { it.place != null && !it.inheritedPlace && it.usableGeo } ?: return null
        val place = first.place!!
        val prev = g.evidence.filter { it.usableGeo && it.time < first.time }.maxByOrNull { it.time }
        if (prev != null && prev.place?.id == place.id) return null
        val (ws, desc, base) = if (prev != null && first.time - prev.time < 6 * HOUR) {
            val d = Geo.distanceKm(place, prev.signal)
            val travel = Geo.travelMs(d)
            val ws = minOf(first.time, prev.time + travel)
            Triple(ws, "Last seen ${Fmt.km(d)} away${prev.place?.let { " at ${it.name}" } ?: ""} at ${fmt.hm(prev.time)}; first evidence at ${place.name} at ${fmt.hm(first.time)}. Travel ≈ ${travel / MIN} min → arrived between ${fmt.hm(ws)} and ${fmt.hm(first.time)}.", 0.95)
        } else {
            Triple(first.time - 30 * MIN, "No earlier location known; first evidence at ${place.name} is ${fmt.hm(first.time)}, so arrival was shortly before.", 0.6)
        }
        val est = ws + (first.time - ws) / 2
        return TimelineEntry(
            "i_arrive_${first.id}", est, null, "Arrived at ${place.name}", desc, Provenance.INFERRED,
            windowConfidence(first.time - ws, base), SignalType.LOCATION, listOfNotNull(prev?.id, first.id),
            reasoning = "Rule: ARRIVAL — gap between last location elsewhere and first evidence here, minus estimated travel time.",
            place = place.name, windowStart = ws, windowEnd = first.time
        )
    }

    private fun inferMoves(sigs: List<AlignedSignal>): List<TimelineEntry> {
        val out = mutableListOf<TimelineEntry>()
        val placed = sigs.filter { it.place != null && !it.inheritedPlace && it.usableGeo }
        for (i in 1 until placed.size) {
            val a = placed[i - 1]; val b = placed[i]
            if (a.place!!.id == b.place!!.id) continue
            val d = Geo.distanceKm(a.place!!, b.place!!)
            val lastAtA = sigs.filter { it.time < b.time && it.place?.id == a.place!!.id }.maxOf { it.time }
            // A message naming the destination inside the window (e.g. "venue changed to Seminar Hall")
            // explains the move and narrows when it can have started.
            val trigger = sigs.filter { it.type == SignalType.MESSAGE && it.time in lastAtA..b.time && PlanChecker.mentions(it, b.place!!) }
                .maxByOrNull { it.time }
            val ws = trigger?.time ?: lastAtA; val we = b.time
            val because = trigger?.let {
                " Prompted by a message from ${it.signal.meta["contact"] ?: "a contact"} at ${fmt.hm(it.time)} naming ${b.place!!.name}, so the move started after ${fmt.hm(it.time)}."
            } ?: ""
            out += TimelineEntry(
                "i_move_${b.id}", ws + (we - ws) / 2, null, "Moved to ${b.place!!.name}",
                "Last signal at ${a.place!!.name} at ${fmt.hm(lastAtA)}, next at ${b.place!!.name} at ${fmt.hm(b.time)} (${Fmt.km(d)} apart).$because",
                Provenance.INFERRED, windowConfidence(we - ws, 0.92), SignalType.LOCATION, listOfNotNull(a.id, trigger?.id, b.id),
                reasoning = "Rule: PLACE TRANSITION — consecutive evidence at two different places" +
                    (if (trigger != null) ", with a message that names the destination." else "."),
                place = b.place!!.name, windowStart = ws, windowEnd = we
            )
        }
        return out
    }

    private fun inferDeparture(sigs: List<AlignedSignal>): TimelineEntry? {
        val last = sigs.lastOrNull() ?: return null
        val lastPlaced = sigs.lastOrNull { it.place != null } ?: return null
        val place = lastPlaced.place!!
        val next = g.evidence.filter { it.usableGeo && it.time > last.time }.minByOrNull { it.time } ?: return null
        if (next.place?.id == place.id || Geo.distanceKm(place, next.signal) < 0.3) return null
        if (next.time - last.time > 6 * HOUR) return null
        val d = Geo.distanceKm(place, next.signal)
        val travel = Geo.travelMs(d)
        val ws = last.time
        val we = maxOf(ws, next.time - travel)
        return TimelineEntry(
            "i_leave_${last.id}", ws + (we - ws) / 2, null, "Left ${place.name}",
            "Last signal here at ${fmt.hm(last.time)}; next seen ${Fmt.km(d)} away${next.place?.let { " at ${it.name}" } ?: ""} at ${fmt.hm(next.time)}. Travel ≈ ${travel / MIN} min → left between ${fmt.hm(ws)} and ${fmt.hm(we)}.",
            Provenance.INFERRED, windowConfidence(we - ws, 0.93), SignalType.LOCATION, listOf(last.id, next.id),
            reasoning = "Rule: DEPARTURE — last evidence here vs. next location elsewhere, minus travel time.",
            place = place.name, windowStart = ws, windowEnd = we
        )
    }

    private fun planOutcome(p: AlignedSignal, ep: Episode): TimelineEntry {
        val pEnd = p.endTime ?: (p.time + HOUR)
        val inWin = PlanChecker.support(p, ep, g.evidence)
        val cancelled = g.contradictions.any { it.id == "cancel_${p.id}" && inWin.size < 2 }
        val elsewhere = PlanChecker.inWindow(p, ep)
            .filter { it.usableGeo && !it.inheritedPlace && it.place != null && it.place?.id != p.place?.id }
            .groupBy { it.place!!.id }.maxByOrNull { it.value.size }?.value?.first()?.place
            ?.takeIf { p.place != null && Geo.distanceKm(it, p.place!!) > 1.0 }
        val loc = p.signal.meta["location"]
        val planned = "Planned ${fmt.hm(p.time)}–${fmt.hm(pEnd)}${loc?.let { " at $it" } ?: ""}"
        if (inWin.size >= 2) {
            val shift = g.contradictions.firstOrNull { it.id == "shift_${p.id}" }
            val start = shift?.signalIds?.mapNotNull { g.byId[it] }?.filter { it.type != SignalType.CALENDAR && it.type != SignalType.MESSAGE }?.minOfOrNull { it.time }
                ?: maxOf(p.time, inWin.first().time)
            var miss = 1.0
            inWin.groupBy { it.type }.forEach { (_, v) -> miss *= (1 - 0.45 * v.maxOf { it.reliability }) }
            val kinds = inWin.map { it.type.label.lowercase() }.distinct().joinToString(", ")
            return TimelineEntry(
                "i_plan_${p.id}", start, pEnd, "${p.signal.title} took place",
                "$planned. Confirmed by ${inWin.size} signals ($kinds).", Provenance.INFERRED,
                ((1 - miss) * 0.97).coerceIn(0.05, 0.98), SignalType.CALENDAR, listOf(p.id) + inWin.map { it.id },
                reasoning = "Rule: PLAN CONFIRMATION — calendar intent corroborated by independent evidence inside the slot.",
                place = inWin.firstNotNullOfOrNull { it.place?.name } ?: loc
            )
        }
        if (cancelled) {
            return TimelineEntry(
                "i_plan_${p.id}", p.time, pEnd, "${p.signal.title} likely cancelled",
                "$planned. A message mentions cancellation and nothing on the phone shows you at the event" +
                    (elsewhere?.let { "; GPS places you at ${it.name} during the slot." } ?: "."),
                Provenance.INFERRED, 0.7, SignalType.CALENDAR, listOf(p.id),
                reasoning = "Rule: CANCELLATION — explicit message + absence of evidence.", place = loc
            )
        }
        return TimelineEntry(
            "p_${p.id}", p.time, pEnd, "Scheduled: ${p.signal.title}",
            "$planned. No photo, audio, location or app activity confirms it happened" +
                (elsewhere?.let { "; GPS places you at ${it.name} during the slot." } ?: "."),
            Provenance.PLANNED, 0.3, SignalType.CALENDAR, listOf(p.id),
            reasoning = "Calendar entries record intent, not occurrence. Shown separately until evidence appears.",
            place = loc
        )
    }

    private fun inferPresentation(ep: Episode, sigs: List<AlignedSignal>): TimelineEntry? {
        val planText = ep.plans.joinToString(" ") { it.signal.title }
        val docText = sigs.filter { it.type == SignalType.DOCUMENT || it.type == SignalType.APP_ACTIVITY }
            .joinToString(" ") { it.signal.title + " " + (it.signal.meta["app"] ?: "") }
        val planMatch = QueryParser.tokens(planText).any { it in presentationWords }
        val docMatch = QueryParser.tokens(docText).any { it in presentationWords }
        if (!planMatch && !docMatch) return null
        val audio = sigs.filter { it.type == SignalType.VOICE_NOTE && it.durationMin >= 5 }.maxByOrNull { it.durationMin } ?: return null
        val prep = sigs.filter { (it.type == SignalType.DOCUMENT || it.type == SignalType.APP_ACTIVITY) && it.time <= audio.time && QueryParser.tokens(it.signal.title + " " + (it.signal.meta["app"] ?: "")).any { t -> t in presentationWords } }
        val photos = sigs.filter { it.type == SignalType.PHOTO && !it.locationOutlier && it.time in audio.time..((audio.endTime ?: audio.time) + 15 * MIN) }
        var conf = 0.5 + (if (planMatch) 0.2 else 0.0) + (if (prep.isNotEmpty()) 0.12 else 0.0) + (if (photos.isNotEmpty()) 0.08 else 0.0)
        conf = conf.coerceAtMost(0.9)
        val parts = mutableListOf("a ${audio.durationMin}-min recording ${fmt.hm(audio.time)}–${fmt.hm(audio.endTime ?: audio.time)}")
        if (planMatch) parts += "inside the calendar slot '${ep.anchor?.signal?.title}'"
        if (prep.isNotEmpty()) parts += "slides opened at ${fmt.hm(prep.first().time)}"
        if (photos.isNotEmpty()) parts += "${photos.size} photo(s) right after"
        return TimelineEntry(
            "i_present_${audio.id}", audio.time, audio.endTime, "Delivered the presentation",
            "Supported by ${parts.joinToString(", ")}.", Provenance.INFERRED, conf, SignalType.VOICE_NOTE,
            listOf(audio.id) + prep.map { it.id } + photos.map { it.id } + ep.plans.map { it.id },
            reasoning = "Rule: ACTIVITY — long audio capture + presentation context (plan title / slide files).",
            place = audio.place?.name
        )
    }

    private fun inferPayments(sigs: List<AlignedSignal>): List<TimelineEntry> =
        sigs.filter { s -> s.type == SignalType.APP_ACTIVITY && paymentApps.any { (s.signal.meta["app"] ?: s.signal.title).lowercase().contains(it) } }
            .map { s ->
                TimelineEntry(
                    "i_pay_${s.id}", s.time, null, "Likely paid${s.place?.let { " at ${it.name}" } ?: ""}",
                    "A payment app was opened for ${maxOf(1, s.durationMin)} min${s.place?.let { " while at ${it.name}" } ?: ""}. The transaction itself is not visible on-device.",
                    Provenance.INFERRED, 0.55, SignalType.APP_ACTIVITY, listOf(s.id),
                    reasoning = "Rule: PAYMENT — payment-app session at a venue.", place = s.place?.name
                )
            }

    private fun inferGaps(sigs: List<AlignedSignal>): List<TimelineEntry> {
        val out = mutableListOf<TimelineEntry>()
        for (i in 1 until sigs.size) {
            val a = sigs[i - 1]; val b = sigs[i]
            val aEnd = a.endTime ?: a.time
            val gap = b.time - aEnd
            if (gap >= 25 * MIN) {
                val samePlace = a.place != null && a.place?.id == b.place?.id
                out += TimelineEntry(
                    "i_gap_${b.id}", aEnd, b.time, "Unrecorded interval (${gap / MIN} min)",
                    if (samePlace) "No signals between ${fmt.hm(aEnd)} and ${fmt.hm(b.time)}; evidence on both sides is at ${a.place!!.name}, so you most likely stayed there."
                    else "No signals between ${fmt.hm(aEnd)} and ${fmt.hm(b.time)}. Activity in this window is unknown.",
                    Provenance.INFERRED, if (samePlace) 0.55 else 0.3, null, listOf(a.id, b.id),
                    reasoning = "Rule: GAP — silence inside an episode. Flagged so it isn't mistaken for 'nothing happened'.",
                    place = if (samePlace) a.place?.name else null, windowStart = aEnd, windowEnd = b.time
                )
            }
        }
        return out
    }

    // ---------------------------------------------------------------- graph
    private fun buildEdges(entries: List<TimelineEntry>, cs: List<Contradiction>, sig2entry: Map<String, String>): List<GraphEdge> {
        val edges = mutableListOf<GraphEdge>()
        for (i in 1 until entries.size) edges += GraphEdge(entries[i - 1].id, entries[i].id, EdgeKind.NEXT)
        val ids = entries.map { it.id }.toSet()
        for (e in entries.filter { it.provenance != Provenance.DIRECT }) {
            e.evidenceIds.mapNotNull { sig2entry[it] }.distinct().filter { it in ids }
                .forEach { edges += GraphEdge(it, e.id, EdgeKind.SUPPORTS) }
        }
        val direct = entries.filter { it.provenance == Provenance.DIRECT }
        for (i in direct.indices) for (j in i + 1 until direct.size) {
            val a = direct[i]; val b = direct[j]
            if (b.time - a.time > 10 * MIN) break
            if (a.signalType != b.signalType) edges += GraphEdge(a.id, b.id, EdgeKind.CORROBORATES)
        }
        for (c in cs) {
            val involved = entries.filter { e -> e.evidenceIds.any { it in c.signalIds } && (e.provenance != Provenance.INFERRED || e.signalType == SignalType.CALENDAR) }
                .map { it.id }.distinct()
            if (involved.size >= 2) edges += GraphEdge(involved[0], involved[1], EdgeKind.CONTRADICTS)
        }
        return edges.distinct()
    }
}
