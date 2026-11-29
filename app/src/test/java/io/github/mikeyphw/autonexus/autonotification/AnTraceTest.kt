package io.github.mikeyphw.autonexus.autonotification

import org.junit.Test
import org.junit.Assert.*
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Stage
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Outcome
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Shape
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Field
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Input

class AnTraceTest {
    private val event = AnTrace.Event(100, 12, 15, 1, 1, Stage.HTML, Outcome.RETURNED, Field.HTML, Shape.SPANNED, 9, Input.MARKUP)
    @Test fun strictClosedRoundTripAndUntrustedSuffix() {
        assertEquals(event, AnTrace.parse("LSPosed marker " + event.line()))
        assertNull(AnTrace.parse(event.line() + " secret=private"))
        assertNull(AnTrace.parse(event.copy(mask = 512).line()))
        assertNull(AnTrace.parse(event.copy(shape = Shape.PLAIN).line()))
        assertNull(AnTrace.parse(event.copy(group = 0).line()))
        assertNull(AnTrace.parse(event.copy(field = Field.TITLE).line()))
        assertNull(AnTrace.parse(event.copy(outcome = Outcome.OBSERVED).line()))
        assertNull(AnTrace.parse(event.copy(instance = 16).line()))
        assertNull(AnTrace.parse(event.line().replace("schema=1", "schema=2")))
        assertNull(AnTrace.parse("x".repeat(AnTrace.MAX_LINE) + event.line()))
    }
    @Test fun explicitImportBoundsAndPrivacy() {
        val report = AnTrace.review(sequenceOf("private value", event.line(), event.line(), event.line()+" secret=123"), true)
        assertEquals(1, report.events.size); assertEquals(2, report.rejected); assertTrue(report.incomplete)
        assertFalse(report.report().contains("private value")); assertFalse(report.report().contains("secret=123"))
        assertTrue(AnTrace.review(generateSequence { "ignored" }.take(AnTrace.MAX_LINES + 1)).incomplete)
        val terminal = AnTrace.Event(100, 12, 16, AnTrace.MAX_EVENTS+1, 0, Stage.LIMIT, Outcome.UNKNOWN)
        assertTrue(AnTrace.review(sequenceOf(terminal.line())).incomplete)
        assertNull(AnTrace.parse(terminal.copy(seq=1).line()))
        assertTrue(AnTrace.review(sequenceOf(event.copy(seq=2).line())).incomplete)
        assertFalse(AnTrace.review(sequenceOf(event.line())).incomplete)
        assertTrue(AnTrace.review(emptySequence()).incomplete)
        assertFalse(AnTrace.review(sequenceOf(event.copy(seq=2).line(), event.line())).incomplete)
    }
    @Test fun inputShapesNeverRetainText() {
        assertEquals(Input.MARKUP, AnTrace.input(true, "<b>fixture</b>"))
        assertEquals(Input.DISABLED, AnTrace.input(false, "<b>fixture</b>"))
        assertEquals(Input.PLAIN, AnTrace.input(true, "fixture"))
        assertEquals(Input.OVERSIZE, AnTrace.input(true, "x".repeat(AnTrace.MAX_TEXT+1)))
        assertEquals(Input.UNKNOWN, AnTrace.input(true, null))
    }
    @Test fun budgetSaturatesWithoutWrapOrDuplicate() {
        val budget = AnTrace.Budget(512)
        val values = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val workers = List(8) { Thread { repeat(200) { budget.next()?.let(values::add) } } }
        workers.forEach { it.start() }; workers.forEach { it.join() }
        assertEquals((1..512).toList(), values.sorted())
        assertTrue(budget.exhausted()); assertNull(budget.next())
    }
}
