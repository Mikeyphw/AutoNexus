package io.github.mikeyphw.autonexus.autonotification

import io.github.mikeyphw.autonexus.diagnostics.BoundedTraceInput
import java.io.InputStream

/** User-selected evidence only; shared reader never extracts raw log files. */
object AnEvidenceInput {
    fun review(input: InputStream): AnTrace.Review {
        val scan = BoundedTraceInput.scan(input, AnTrace.MAX_BYTES, AnTrace.MAX_LINES, AnTrace.MAX_LINE,
            AnTrace.MAX_EVENTS * 16, listOf(AnTrace.PREFIX)) { line -> AnTrace.parse(line)?.line() ?: AnTrace.PREFIX }
        return AnTrace.review(scan.records.asSequence(), scan.clipped, allowExactDuplicates = scan.zip)
    }
}
