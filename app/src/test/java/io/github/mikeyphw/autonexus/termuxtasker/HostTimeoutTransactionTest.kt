package io.github.mikeyphw.autonexus.termuxtasker

import org.junit.Assert.*
import org.junit.Test

class HostTimeoutTransactionTest {
    private val cache = HostTimeoutTransaction.Cached(BootTimeoutPolicy.Settings(true),100000)
    private fun plan(seconds: Int = 10, hint: Int? = seconds * 1000,
                     now: Long = 101000, target: Boolean = true, waiting: Boolean = false,
                     settings: HostTimeoutTransaction.Cached? = cache) =
        HostTimeoutTransaction.evaluate(settings, now, 7, "Plugin7", seconds, hint, target, true, waiting).plan
    @Test fun extendsOnlyPairedFiniteWait() {
        assertEquals(70,plan()!!.effectiveSeconds)
        assertEquals(70000,plan()!!.effectiveHintMs)
        assertNull(plan(3600)); assertNull(plan(0)); assertNull(plan(3540))
        assertEquals(3599,plan(3539)!!.effectiveSeconds)
        assertNull(plan(hint=70000));assertNull(plan(target=false));assertNull(plan(waiting=true))
    }
    @Test fun missingStaleOrDisabledSettingsRemainStock() {
        assertNull(plan(settings=null));assertNull(plan(now=105001));assertNull(plan(now=99999))
        assertNull(plan(settings=cache.copy(settings=BootTimeoutPolicy.Settings(false))))
        assertNull(plan(now=300000,settings=cache.copy(measuredMs=299999)))
    }
    @Test fun actualDeadlineTraceHasNumericPairOnly() {
        val line=TraceProtocol.event(TraceProtocol.Process.HOST,TraceProtocol.Phase.HOST_DEADLINE,
            TraceProtocol.Outcome.EXTENDED,1,0,TraceProtocol.Clock(5,100000,1795920100000,90000),7,TraceProtocol.Timeout(10,70))
        val parsed=TraceEvidence.analyze(sequenceOf(line,line.replace("effectiveTimeoutSec=70","effectiveTimeoutSec=3600")))
        assertEquals(1,parsed.acceptedEvents);assertEquals(1,parsed.rejectedTraceLines)
        assertEquals(TraceProtocol.Timeout(10,70),parsed.timedEvents.single().timeout)
    }
}
