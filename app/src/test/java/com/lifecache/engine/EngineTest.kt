package com.lifecache.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class EngineTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 1, 16, 41, 0, 0, zone)
    private val engine = LifeCacheEngine(zone)
    private val graph = engine.build(DemoData.generate(now), DemoData.places)

    @Test fun presentationIsReconstructed() {
        val r = engine.reconstruct("What happened during my college presentation last Thursday?", graph, now)
        assertEquals("Final Year Project Presentation", r.title)
        assertTrue(r.entries.any { it.provenance == Provenance.INFERRED && it.title.startsWith("Arrived") })
        assertTrue(r.entries.any { it.title == "Delivered the presentation" })
        val kinds = r.contradictions.map { it.kind }.toSet()
        assertTrue(ContradictionKind.LOCATION_MISMATCH in kinds)
        assertTrue(ContradictionKind.IMPOSSIBLE_TRAVEL in kinds)
        assertTrue(ContradictionKind.TIMESTAMP_SKEW in kinds)
        assertTrue(ContradictionKind.DUPLICATE in kinds)
    }

    @Test fun cancelledClassIsNotTreatedAsHappened() {
        val r = engine.reconstruct("DBMS lab last thursday", graph, now)
        assertTrue(r.entries.any { it.title.contains("likely cancelled") })
    }

    @Test fun lateStartDetected() {
        val r = engine.reconstruct("birthday party on saturday", graph, now)
        assertTrue(r.contradictions.any { it.kind == ContradictionKind.SCHEDULE_SHIFT })
    }
}
