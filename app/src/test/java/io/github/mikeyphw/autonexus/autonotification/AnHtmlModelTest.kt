package io.github.mikeyphw.autonexus.autonotification

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AnHtmlModelTest {
    private val event = AnTrace.Event(100, 12, 15, 1, 1, AnTrace.Stage.SHADE_BEFORE,
        AnTrace.Outcome.OBSERVED, AnTrace.Field.TEXT, AnTrace.Shape.PLAIN)
    private fun archive(vararg logs: Pair<String, String>): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip -> logs.forEach { (name, value) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(value.toByteArray()); zip.closeEntry()
        } }
        return ByteArrayInputStream(out.toByteArray())
    }
    @Test fun vectorCopiesAreDeduplicatedButConflictsReject() {
        val result = AnEvidenceInput.review(archive("log/verbose_test.log" to event.line(),
            "log/modules_test.log" to event.line(), "tombstones/private.log" to "secret"))
        assertEquals(listOf(event), result.events); assertEquals(1, result.duplicates)
        assertEquals(0, result.rejected); assertFalse(result.incomplete); assertFalse(result.report().contains("secret"))
        val conflict = AnEvidenceInput.review(archive("log/verbose_test.log" to event.line(),
            "log/modules_test.log" to event.copy(uptime=16).line()))
        assertEquals(1, conflict.rejected); assertTrue(conflict.incomplete)
    }
    @Test fun textDuplicatesAndNonLogMembersDoNotBecomeAcceptedEvidence() {
        val text = AnEvidenceInput.review(ByteArrayInputStream((event.line()+"\n"+event.line()).toByteArray()))
        assertEquals(1, text.rejected); assertTrue(text.incomplete)
        val bad = AnEvidenceInput.review(archive("../log/modules_test.log" to event.line()))
        assertTrue(bad.events.isEmpty()); assertTrue(bad.incomplete)
    }
    @Test fun reasonSchemaIsClosedAndLegacyCompatible() {
        val decision = event.copy(stage=AnTrace.Stage.SHADE_SKIPPED, outcome=AnTrace.Outcome.UNKNOWN,
            reason=AnTrace.Reason.VISIBLE_TYPE)
        assertEquals(decision, AnTrace.parse(decision.line()))
        assertEquals(event, AnTrace.parse(event.line()))
        assertNull(AnTrace.parse(decision.line().replace("schema=2", "schema=1")))
        assertNull(AnTrace.parse(decision.line().replace("VISIBLE_TYPE", "NONE")))
        assertNull(AnTrace.parse(event.line()+" reason=VISIBLE_TYPE"))
        assertFalse(event.copy(reason=AnTrace.Reason.VISIBLE_TYPE).valid())
    }
    @Test fun reviewedMissingFamiliesAndContrastOnly() {
        val source = listOf(AnSpanRestore.Style(1, 0, 2, 1), AnSpanRestore.Style(2, 2, 4),
            AnSpanRestore.Style(8, 0, 4, 0xffff0000.toInt()))
        val result = AnSpanRestore.plan(source, 1, 4, 0xffffffff.toInt())
        assertEquals(listOf(2,8), result.map { it.kind })
        assertTrue(AnSpanRestore.safeColor(result.last().value, 0xffffffff.toInt()))
        assertEquals(listOf(1,2), AnSpanRestore.plan(source, 0, 4, null).map { it.kind })
        assertTrue(AnSpanRestore.plan(source + AnSpanRestore.Style(4, 2, 5), 0, 4, null).isEmpty())
    }
}
