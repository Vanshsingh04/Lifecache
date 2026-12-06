package com.lifecache.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FeedbackTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 1, 16, 41, 0, 0, zone)
    private val engine = LifeCacheEngine(zone)
    private val graph = engine.build(DemoData.generate(now), DemoData.places)
    private val q = "college presentation last Thursday"

    @Test fun confirmRaisesAndRejectLowersInferredConfidence() {
        val base = engine.reconstruct(q, graph, now)
        val target = base.entries.first { it.provenance == Provenance.INFERRED }
        val yes = engine.reconstruct(q, graph, now, mapOf(target.id to true)).entries.first { it.id == target.id }
        val no = engine.reconstruct(q, graph, now, mapOf(target.id to false)).entries.first { it.id == target.id }
        assertTrue(yes.confidence >= target.confidence)
        assertEquals(0.05, no.confidence, 0.0001)
        assertTrue("Confirmed by you" in yes.flags)
        assertTrue("Rejected by you" in no.flags)
    }

    @Test fun feedbackNeverChangesDirectEvidence() {
        val base = engine.reconstruct(q, graph, now)
        val direct = base.entries.first { it.provenance == Provenance.DIRECT }
        val after = engine.reconstruct(q, graph, now, mapOf(direct.id to false)).entries.first { it.id == direct.id }
        assertEquals(direct.confidence, after.confidence, 0.0)
        assertTrue(after.flags.none { it.contains("you") })
    }
}
