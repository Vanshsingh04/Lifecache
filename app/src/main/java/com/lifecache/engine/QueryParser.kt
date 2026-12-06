package com.lifecache.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Offline natural-language query understanding: relative dates, parts of day and topic keywords
 * (with a small on-device synonym lexicon). No network, no cloud LLM.
 */
class QueryParser(private val zone: ZoneId) {

    private val weekdays = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY
    )
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    private val stop = setOf(
        "what", "happened", "happen", "during", "my", "the", "a", "an", "in", "on", "at", "of", "to", "for",
        "did", "i", "do", "me", "show", "tell", "about", "was", "were", "is", "last", "this", "past", "ago",
        "day", "days", "week", "and", "with", "from", "how", "when", "where", "reconstruct", "timeline", "go",
        "went", "us", "our", "we", "it", "that", "today", "yesterday", "morning", "afternoon", "evening",
        "night", "before", "after", "who", "all", "everything", "time", "whole", "get", "got", "doing"
    ) + weekdays.keys + months

    private val synonymGroups: List<Set<String>> = listOf(
        setOf("present", "presentation", "ppt", "pptx", "slide", "deck", "talk", "seminar", "pitch", "demo", "viva", "keynote", "powerpoint", "project"),
        setOf("college", "campus", "university", "uni", "class", "lecture", "school", "block", "hall", "professor", "prof"),
        setOf("meeting", "meet", "standup", "call", "sync", "zoom", "review"),
        setOf("lunch", "dinner", "breakfast", "cafe", "coffee", "food", "restaurant", "eat", "mocha"),
        setOf("party", "birthday", "bday", "celebration", "cake"),
        setOf("gym", "workout", "exercise", "run", "fitness", "fit"),
        setOf("trip", "travel", "flight", "airport", "station", "commute")
    ).map { g -> g.map { stem(it) }.toSet() }

    fun parse(raw: String, now: ZonedDateTime): ParsedQuery {
        val q = raw.lowercase()
        val today = now.toLocalDate()
        var day: LocalDate? = null
        var multiDay: Pair<LocalDate, LocalDate>? = null
        var label: String? = null

        Regex("(\\d+)\\s+days?\\s+ago").find(q)?.let {
            day = today.minusDays(it.groupValues[1].toLong()); label = "${it.groupValues[1]} days ago"
        }
        when {
            q.contains("day before yesterday") -> { day = today.minusDays(2); label = "day before yesterday" }
            q.contains("yesterday") || q.contains("last night") -> { day = today.minusDays(1); label = "yesterday" }
            q.contains("today") || q.contains("this morning") || q.contains("tonight") -> { day = today; label = "today" }
            q.contains("last week") -> { multiDay = today.minusDays(7) to today.minusDays(1); label = "last week" }
            q.contains("this week") -> { multiDay = today.with(DayOfWeek.MONDAY) to today; label = "this week" }
        }

        if (day == null && multiDay == null) {
            val wd = Regex("\\b(last|this|on|past|previous)?\\s*(" + weekdays.keys.joinToString("|") + ")\\b").find(q)
            if (wd != null) {
                val target = weekdays.getValue(wd.groupValues[2])
                val strict = wd.groupValues[1] in setOf("last", "previous", "past")
                // "on Saturday" asked on a Saturday means last week's Saturday; only "this Saturday" means today.
                val sameDay = target == today.dayOfWeek && wd.groupValues[1] != "this"
                var d = today
                if (strict || sameDay) d = d.minusDays(1)
                while (d.dayOfWeek != target) d = d.minusDays(1)
                day = d
                label = (if (strict) "last " else "") + target.name.lowercase().replaceFirstChar { it.uppercase() }
            }
        }

        if (day == null && multiDay == null) {
            val m = months.joinToString("|")
            val r1 = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+($m)[a-z]*").find(q)
            val r2 = Regex("\\b($m)[a-z]*\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b").find(q)
            val (dd, mm) = when {
                r1 != null -> r1.groupValues[1].toInt() to months.indexOf(r1.groupValues[2]) + 1
                r2 != null -> r2.groupValues[2].toInt() to months.indexOf(r2.groupValues[1]) + 1
                else -> null to null
            }
            if (dd != null && mm != null && dd in 1..31) {
                runCatching {
                    var d = LocalDate.of(today.year, mm, dd)
                    if (d.isAfter(today)) d = d.minusYears(1)
                    day = d; label = d.toString()
                }
            }
        }

        // Part of day
        val part: Pair<Int, Int>? = when {
            q.contains("last night") -> 19 to 28
            q.contains("tonight") -> 17 to 28
            q.contains("morning") -> 5 to 12
            q.contains("afternoon") -> 12 to 17
            q.contains("evening") -> 17 to 23
            q.contains("night") -> 19 to 28
            else -> null
        }
        if (part != null && day == null && multiDay == null) { day = today; label = "today" }

        var start: Long? = null
        var end: Long? = null
        val d0 = day
        val md = multiDay
        if (d0 != null) {
            val base = d0.atStartOfDay(zone)
            if (part != null) {
                start = base.plusHours(part.first.toLong()).toInstant().toEpochMilli()
                end = base.plusHours(part.second.toLong()).toInstant().toEpochMilli()
                label = "$label ${partName(part)}"
            } else {
                start = base.toInstant().toEpochMilli()
                end = base.plusDays(1).toInstant().toEpochMilli()
            }
        } else if (md != null) {
            start = md.first.atStartOfDay(zone).toInstant().toEpochMilli()
            end = md.second.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        }

        val kws = Regex("[a-z0-9]+").findAll(q).map { it.value }
            .filter { it !in stop && it.length > 1 && !it.all(Char::isDigit) }
            .map { stem(it) }.distinct().toList()
        val expanded = kws.toMutableSet()
        for (k in kws) synonymGroups.filter { k in it }.forEach { expanded += it }

        return ParsedQuery(raw, start, end, label, kws, expanded)
    }

    private fun partName(p: Pair<Int, Int>) = when (p.first) {
        5 -> "morning"; 12 -> "afternoon"; 17 -> "evening"; else -> "night"
    }

    companion object {
        fun stem(w: String): String {
            var s = w.lowercase()
            if (s.endsWith("ies") && s.length > 4) s = s.dropLast(3) + "y"
            else if (s.endsWith("ing") && s.length > 5) s = s.dropLast(3)
            else if (s.endsWith("s") && !s.endsWith("ss") && s.length > 3) s = s.dropLast(1)
            return s
        }

        fun tokens(text: String): Set<String> =
            Regex("[a-z0-9]+").findAll(text.lowercase()).map { stem(it.value) }.toSet()
    }
}
