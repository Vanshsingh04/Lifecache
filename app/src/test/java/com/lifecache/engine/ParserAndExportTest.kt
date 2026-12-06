package com.lifecache.engine

import com.lifecache.data.TimelineExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ParserAndExportTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 1, 16, 41, 0, 0, zone) // a Tuesday
    private val engine = LifeCacheEngine(zone)

    private fun dayStart(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun lastThursdayResolvesToPreviousThursday() {
        val q = engine.parse("What happened last Thursday?", now)
        assertEquals(dayStart(LocalDate.of(2026, 11, 26)), q.rangeStart)
    }

    @Test fun yesterdayEveningIsAnEveningWindow() {
        val q = engine.parse("what did I do yesterday evening", now)
        assertEquals(dayStart(LocalDate.of(2026, 11, 30)) + 17 * HOUR, q.rangeStart)
    }

    @Test fun keywordsAreExpandedWithSynonyms() {
        val q = engine.parse("college presentation", now)
        assertTrue(q.expanded.size > q.keywords.size)
    }

    @Test fun emptyDayGivesNoMatchInsteadOfGuessing() {
        val g = engine.build(DemoData.generate(now), DemoData.places)
        val r = engine.reconstruct("what happened today", g, now)
        assertTrue(r.entries.isEmpty())
    }

    @Test fun exportTagsEveryEntryAsDirectOrInferred() {
        val g = engine.build(DemoData.generate(now), DemoData.places)
        val r = engine.reconstruct("birthday party on saturday", g, now)
        val text = TimelineExporter.toText(r, engine.fmt)
        assertTrue(text.contains("[DIRECT"))
        assertTrue(text.contains("[INFERRED"))
    }

    @Test fun forwardedGeotaggedPhotoNeverMovesTheEpisode() {
        val g = engine.build(DemoData.generate(now), DemoData.places)
        val r = engine.reconstruct("college presentation last Thursday", g, now)
        assertTrue(r.entries.none { it.place?.contains("Goa") == true })
    }
}
