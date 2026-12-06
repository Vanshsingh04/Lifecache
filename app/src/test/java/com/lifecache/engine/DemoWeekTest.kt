package com.lifecache.engine

import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * The demo week is generated relative to "now", so every suggestion chip must work whichever weekday the app is
 * shown on. This replays all chips for each of the seven days.
 */
class DemoWeekTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val engine = LifeCacheEngine(zone)
    private val chips = listOf(
        "What happened during my college presentation last Thursday?",
        "Birthday party on Saturday",
        "What did I do yesterday evening?",
        "Gym on Monday",
        "DBMS lab last Thursday"
    )
    private val days = (0L..6L).map { LocalDate.of(2026, 12, 7).plusDays(it) } // Monday to Sunday

    @Test fun everyChipFindsAnExperienceOnEveryWeekday() {
        for (d in days) {
            val now = d.atTime(11, 0).atZone(zone)
            val g = engine.build(DemoData.generate(now), DemoData.places)
            for (q in chips) {
                val r = engine.reconstruct(q, g, now)
                assertTrue("'$q' found nothing on ${d.dayOfWeek}", r.entries.isNotEmpty())
            }
        }
    }

    @Test fun cancelledLabStaysCancelledOnEveryWeekday() {
        for (d in days) {
            val now = d.atTime(11, 0).atZone(zone)
            val g = engine.build(DemoData.generate(now), DemoData.places)
            val r = engine.reconstruct("DBMS lab last Thursday", g, now)
            assertTrue("lab not cancelled on ${d.dayOfWeek}", r.entries.any { it.title.contains("likely cancelled") })
            assertTrue("lab marked as happened on ${d.dayOfWeek}", r.entries.none { it.title.contains("took place") })
        }
    }

    @Test fun cancelMessageIsNotPinnedOnAnUnrelatedPlan() {
        for (d in days) {
            val now = d.atTime(11, 0).atZone(zone)
            val g = engine.build(DemoData.generate(now), DemoData.places)
            val r = engine.reconstruct("hackathon team sync", g, now)
            assertTrue("false cancel on ${d.dayOfWeek}", r.contradictions.none { it.kind == ContradictionKind.MESSAGE_VS_PLAN })
        }
    }

    @Test fun venueChangeMessageExplainsTheMove() {
        val now = LocalDate.of(2026, 12, 8).atTime(11, 0).atZone(zone)
        val g = engine.build(DemoData.generate(now), DemoData.places)
        val r = engine.reconstruct("college presentation last Thursday", g, now)
        val move = r.entries.first { it.title.startsWith("Moved to Seminar Hall") }
        assertTrue(move.description.contains("Prompted by a message"))
        val window = (move.windowEnd ?: 0) - (move.windowStart ?: 0)
        assertTrue("move window should be under 10 min", window <= 10 * MIN)
    }

    @Test fun inTransitFixIsNotLabelledAsHome() {
        val now = LocalDate.of(2026, 12, 8).atTime(11, 0).atZone(zone)
        val g = engine.build(DemoData.generate(now), DemoData.places)
        val r = engine.reconstruct("college presentation last Thursday", g, now)
        val arrive = r.entries.first { it.title.startsWith("Arrived") }
        assertTrue(arrive.description, !arrive.description.contains("at Home at 08:58"))
    }

    @Test fun sameWeekdayQueryMeansLastWeek() {
        val sat = LocalDate.of(2026, 12, 12).atTime(11, 0).atZone(zone)
        val q = engine.parse("party on saturday", sat)
        assertTrue(q.rangeStart == LocalDate.of(2026, 12, 5).atStartOfDay(zone).toInstant().toEpochMilli())
        val qThis = engine.parse("party this saturday", sat)
        assertTrue(qThis.rangeStart == LocalDate.of(2026, 12, 12).atStartOfDay(zone).toInstant().toEpochMilli())
    }
}
