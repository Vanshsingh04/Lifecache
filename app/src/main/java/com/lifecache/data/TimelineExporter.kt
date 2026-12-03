package com.lifecache.data

import com.lifecache.engine.Fmt
import com.lifecache.engine.Provenance
import com.lifecache.engine.Reconstruction

/** Plain-text export of a reconstruction. Every line is tagged so evidence and inference stay separate. */
object TimelineExporter {
    fun toText(r: Reconstruction, fmt: Fmt): String = buildString {
        appendLine("LifeCache reconstruction: ${r.title}")
        if (r.signalCount > 0) appendLine("${fmt.day(r.start)}, ${fmt.hm(r.start)}-${fmt.hm(r.end)}")
        appendLine("Query: \"${r.query.raw}\"")
        appendLine(r.summary)
        appendLine()
        for (e in r.entries) {
            val tag = when (e.provenance) {
                Provenance.DIRECT -> "DIRECT"
                Provenance.INFERRED -> "INFERRED"
                Provenance.PLANNED -> "PLANNED"
            }
            appendLine("${fmt.hm(e.time)} [$tag ${Fmt.pct(e.confidence)}] ${e.title}")
            appendLine("    ${e.description}")
        }
        if (r.contradictions.isNotEmpty()) {
            appendLine()
            appendLine("Contradictions handled:")
            for (c in r.contradictions) {
                appendLine("- ${c.kind.label}: ${c.description}")
                appendLine("    Resolution: ${c.resolution}")
            }
        }
        appendLine()
        appendLine("Generated on-device by LifeCache. DIRECT = seen in a signal; INFERRED = reasoned by the engine.")
    }
}
