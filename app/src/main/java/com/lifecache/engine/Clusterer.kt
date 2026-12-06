package com.lifecache.engine

/**
 * Stage 2 — Event clustering (spatio-temporal segmentation).
 *  - Splits the signal stream when there is a long silence or the user moves to a different place.
 *  - Calendar plans act as anchors: clusters overlapping the same plan are merged and labeled by it.
 *  - Signals without GPS inherit the place of their neighbours (marked as inherited).
 */
object Clusterer {

    const val GAP_MS = 45 * MIN
    const val MOVE_KM = 0.6
    const val PLAN_SLACK = 30 * MIN

    fun cluster(evidence: List<AlignedSignal>, plans: List<AlignedSignal>, fmt: Fmt): List<Episode> {
        val sorted = evidence.sortedBy { it.time }
        val episodes = mutableListOf<Episode>()
        var cur: Episode? = null
        var curEnd = 0L
        var curPlace: Place? = null
        var counter = 0

        for (s in sorted) {
            val place = if (s.locationOutlier) null else s.place
            val silence = cur != null && s.time - curEnd > GAP_MS
            val moved = cur != null && place != null && curPlace != null &&
                place.id != curPlace.id && Geo.distanceKm(place, curPlace) > MOVE_KM
            if (cur == null || silence || moved) {
                cur = Episode("ep${counter++}")
                episodes += cur
                curPlace = null
            }
            cur.signals += s
            curEnd = maxOf(curEnd, s.endTime ?: s.time)
            if (place != null) curPlace = place
        }

        // Anchor calendar plans
        for (p in plans.sortedBy { it.time }) {
            val ws = p.time - PLAN_SLACK
            val we = (p.endTime ?: (p.time + HOUR)) + PLAN_SLACK
            val overlapping = episodes.filter { ep -> ep.signals.any { it.time in ws..we } }
            if (overlapping.isEmpty()) {
                val ep = Episode("ep${counter++}")
                ep.plans += p
                episodes += ep
                continue
            }
            val target = overlapping.maxByOrNull { ep -> ep.signals.count { it.time in ws..we } }!!
            for (other in overlapping) {
                if (other === target) continue
                val a = dominantPlace(target)
                val b = dominantPlace(other)
                if (a == null || b == null || Geo.distanceKm(a, b) <= 1.0) {
                    target.signals += other.signals
                    target.plans += other.plans
                    episodes.remove(other)
                }
            }
            target.signals.sortBy { it.time }
            // the plan with the largest overlap becomes the anchor (first in list)
            target.plans += p
            target.plans.sortByDescending { pl ->
                val s0 = pl.time - PLAN_SLACK
                val e0 = (pl.endTime ?: (pl.time + HOUR)) + PLAN_SLACK
                target.signals.count { it.time in s0..e0 }
            }
        }

        episodes.sortBy { it.start }
        for (ep in episodes) {
            inheritPlaces(ep)
            ep.dominantPlace = dwellPlace(ep) ?: ep.anchor?.place
            ep.label = label(ep, fmt)
        }
        return episodes
    }

    fun dominantPlace(ep: Episode): Place? =
        ep.signals.filter { !it.inheritedPlace && !it.locationOutlier }
            .mapNotNull { it.place }
            .groupBy { it.id }
            .maxByOrNull { it.value.size }?.value?.first()

    /** Place where the most activity happened; passive location pings count half. */
    private fun dwellPlace(ep: Episode): Place? =
        ep.signals.filter { !it.locationOutlier && it.place != null }
            .groupBy { it.place!!.id }
            .maxByOrNull { (_, v) -> v.sumOf { if (it.type == SignalType.LOCATION) 0.5 else 1.0 } }
            ?.value?.first()?.place

    /**
     * Gives a place to signals that have no GPS of their own (screenshots, app use, messages).
     * A signal inherits only when the neighbours on both sides agree, or when there is a neighbour on one side only.
     * If the user was at A before and at B after, the place in between is honestly unknown, so nothing is inherited.
     * A signal with its own GPS that matches no known place (in transit) never inherits.
     */
    private fun inheritPlaces(ep: Episode) {
        val s = ep.signals.sortedBy { it.time }
        fun near(x: AlignedSignal, a: AlignedSignal) = kotlin.math.abs(x.time - a.time) <= 45 * MIN
        for ((i, a) in s.withIndex()) {
            if (a.place != null || a.usableGeo) continue
            val before = s.subList(0, i).lastOrNull { it.place != null && !it.inheritedPlace && !it.locationOutlier }?.takeIf { near(it, a) }
            val after = s.subList(i + 1, s.size).firstOrNull { it.place != null && !it.inheritedPlace && !it.locationOutlier }?.takeIf { near(it, a) }
            val pick = when {
                before != null && after != null -> if (before.place?.id == after.place?.id) before else null
                else -> before ?: after
            }
            if (pick != null) {
                a.place = pick.place
                a.inheritedPlace = true
            }
        }
    }

    private fun label(ep: Episode, fmt: Fmt): String {
        ep.anchor?.let { return it.signal.title }
        val part = fmt.partOfDay(ep.start).replaceFirstChar { it.uppercase() }
        val place = ep.dominantPlace?.name
        return if (place != null) "$part at $place" else "$part activity"
    }
}
