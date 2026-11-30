import io.github.mikeyphw.autonexus.termuxtasker.*
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Phase
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Outcome
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Clock

fun main() {
    val tx = HostTimeoutTransaction
    val on = BootTimeoutPolicy.Settings(true)
    val c = HostTimeoutTransaction.Cached(on, 100000)
    var cases = 0
    fun expect(value: Boolean) { check(value) { "case ${cases+1}" }; cases++ }
    fun plan(cache: HostTimeoutTransaction.Cached? = c, now: Long = 101000L,
             id: Int = 7, key: String? = "Plugin7", sec: Int = 10, hint: Int? = 10000,
             target: Boolean = true, frame: Boolean = true, waiting: Boolean = false) =
        tx.evaluate(cache, now, id, key, sec, hint, target, frame, waiting).plan
    expect(plan()?.effectiveSeconds == 70)
    expect(plan()?.effectiveHintMs == 70000)
    expect(plan()?.originalHintMs == 10000)
    expect(plan(cache=null) == null)
    expect(plan(cache=c.copy(settings=on.copy(enabled=false))) == null)
    expect(plan(now=99999) == null)
    expect(plan(now=105001) == null)
    expect(plan(now=105000)?.effectiveSeconds == 70)
    expect(plan(cache=c.copy(measuredMs=-1)) == null)
    expect(plan(id=-1) == null)
    expect(plan(id=Int.MAX_VALUE, key="Plugin${Int.MAX_VALUE}") == null)
    expect(plan(key="Plugin8") == null)
    expect(plan(target=false) == null)
    expect(plan(frame=false) == null)
    expect(plan(waiting=true) == null)
    expect(plan(sec=0, hint=0) == null)
    expect(plan(sec=-1, hint=-1000) == null)
    expect(plan(sec=3600, hint=3600000) == null)
    expect(plan(sec=Int.MAX_VALUE, hint=10000) == null)
    expect(plan(sec=3540, hint=3540000) == null)
    expect(plan(sec=3539, hint=3539000)?.effectiveSeconds == 3599)
    expect(plan(hint=null) == null)
    expect(plan(hint=70000) == null)
    expect(plan(cache=c.copy(measuredMs=299999), now=300000) == null)
    expect(plan(cache=c.copy(settings=on.copy(extraSeconds=0))) == null)
    expect(plan(cache=c.copy(settings=on.copy(extraSeconds=601))) == null)
    expect(plan(cache=c.copy(settings=on.copy(bootWindowSeconds=1801))) == null)
    fun why(cache:HostTimeoutTransaction.Cached?, now:Long=101000L, hint:Int?=10000, unavailable:Outcome=Outcome.CACHE_UNINITIALIZED)=
        tx.evaluate(cache,now,7,"Plugin7",10,hint,true,true,false,unavailable).reason
    expect(why(null)==Outcome.CACHE_UNINITIALIZED)
    expect(why(null,unavailable=Outcome.PROVIDER_ERROR)==Outcome.PROVIDER_ERROR)
    expect(why(c,105001)==Outcome.CACHE_STALE)
    expect(why(c.copy(settings=on.copy(enabled=false)))==Outcome.POLICY_DISABLED)
    expect(why(c,hint=null)==Outcome.HINT_MISMATCH)
    expect(why(c.copy(measuredMs=299999),300000)==Outcome.POLICY_WINDOW_EXPIRED)
    expect(why(c)==Outcome.EXTENDED)
    println("PASS paired timeout boundary: $cases cases")
    val boot = 1795920000000L
    fun evt(process: TraceProtocol.Process, phase: Phase, result: Outcome, t: Long, seq: Long=7L,
            id: Int?=7, pid: Int=123, offset: Long=boot) = TraceProtocol.event(process,phase,result,seq,0,Clock(pid,t,t+offset,1000),id)
    val sent = evt(TraceProtocol.Process.HOST, Phase.HOST_SUBMIT, Outcome.OBSERVED,100000)
    val receive = evt(TraceProtocol.Process.BACKGROUND,Phase.RECEIVER_ENTER,Outcome.OBSERVED,125000,pid=456)
    val timeout = evt(TraceProtocol.Process.HOST,Phase.HOST_TIMEOUT,Outcome.DEADLINE_EXPIRED,110000)
    val late = evt(TraceProtocol.Process.HOST,Phase.HOST_CALLBACK_RETURN,Outcome.LATE_CALLBACK,127000)
    val good = TraceEvidence.analyze(sequenceOf(sent,receive,timeout,late))
    val link = good.links().single()
    expect(link.submitToReceiverMs == 25000L && link.timeoutObserved && link.lateCallbackObserved && !link.callbackHandlerObserved)
    expect(TraceEvidence.analyze(sequenceOf(sent,receive,receive,timeout,late)).links().single().submitToReceiverMs == 25000L)
    expect(TraceEvidence.analyze(sequenceOf(sent,receive,evt(TraceProtocol.Process.HOST,Phase.HOST_SUBMIT,Outcome.OBSERVED,100100,seq=8))).links().isEmpty())
    expect(TraceEvidence.analyze(sequenceOf(sent,receive,evt(TraceProtocol.Process.BACKGROUND,Phase.RECEIVER_ENTER,Outcome.OBSERVED,125100,seq=8,pid=456))).links().single().submitToReceiverMs == null)
    expect(TraceEvidence.analyze(sequenceOf(sent,evt(TraceProtocol.Process.BACKGROUND,Phase.RECEIVER_ENTER,Outcome.OBSERVED,125000,pid=456,offset=boot+2001))).links().single().submitToReceiverMs == null)
    expect(TraceEvidence.analyze(sequenceOf(sent,receive,evt(TraceProtocol.Process.HOST,Phase.HOST_RESULT_RETURN,Outcome.RESULT_OK,127000))).links().single().callbackHandlerObserved)
    expect(TraceEvidence.analyze(sequenceOf(sent+" secret=abc",receive.replace("hostId=7","hostId=2147483647"))).rejectedTraceLines == 2)
    expect(TraceEvidence.analyze(sequenceOf(sent.replace("schema=2","schema=1"))).acceptedEvents == 0)
    expect(!good.sanitizedReport().contains("secret="))
    val deadline = TraceProtocol.event(TraceProtocol.Process.HOST,Phase.HOST_DEADLINE,Outcome.EXTENDED,7,0,Clock(123,100000,boot+100000,1000),7,TraceProtocol.Timeout(10,70))
    val deadlines = TraceEvidence.analyze(sequenceOf(deadline,deadline.replace("effectiveTimeoutSec=70","effectiveTimeoutSec=3600"),deadline.replace("process=HOST","process=EDITOR")))
    expect(deadlines.acceptedEvents==1 && deadlines.rejectedTraceLines==2)
    expect(deadlines.timedEvents.single().timeout==TraceProtocol.Timeout(10,70))
    expect(deadlines.sanitizedReport().contains("originalTimeoutSec=10 effectiveTimeoutSec=70"))
    val tsv = listOf("LOGCAT", "EPOCH", "1795920100.000", "123", "HOST", "HOST_DEADLINE", "EXTENDED", "7", "0", "HOST_ID_OBSERVED", "2", "123", "100000", (boot+100000).toString(), "1000", "7", "10", "70", "unknown", "unknown", "unknown", "unknown").joinToString("\t")
    val tsvReport = TraceEvidence.analyze(sequenceOf(tsv, tsv+"\tsecret", tsv.replace("\t70\t", "\t3600\t"),
        tsv.replace("\t100000\t", "\tunknown\t"), tsv.replace("\t70\t", "\tunknown\t"),
        tsv.replace("HOST_ID_OBSERVED", "PROCESS_LOCAL_ONLY"),
        tsv.replace("\t7\t10\t70\t", "\tunknown\t10\t70\t")))
    expect(tsvReport.acceptedEvents == 1 && tsvReport.rejectedTraceLines == 6)
    expect(tsvReport.timedEvents.single().hostId == 7 && tsvReport.hostEvents == 1)
    expect(tsvReport.timedEvents.single().timeout == TraceProtocol.Timeout(10,70))
    expect(TraceEvidence.analyze(sequenceOf("LSPOSED_FILE\tUNBOUND\tunknown\tunknown\tBACKGROUND\tRECEIVER_ENTER\tOBSERVED\t1\t0\tPROCESS_LOCAL_ONLY")).acceptedEvents == 1)
    expect(!tsvReport.sanitizedReport().contains("secret"))
    println("PASS total $cases paired-policy and correlation cases")
}
