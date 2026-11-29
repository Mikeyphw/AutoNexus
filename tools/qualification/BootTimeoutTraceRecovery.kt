import io.github.mikeyphw.autonexus.termuxtasker.*

fun main() {
    val p = BootTimeoutPolicy
    val on = BootTimeoutPolicy.Settings(enabled=true)
    fun decide(s: BootTimeoutPolicy.Settings=on, ms: Long=10000L, now: Long?=100000L,
               target: Boolean=true, finite: Boolean=true, max: Long=Int.MAX_VALUE.toLong()) =
        p.decide(s, ms, now, target, finite, max)
    check(decide().effectiveMs == 70000L)
    check(decide(ms=70000).effectiveMs == 130000L)
    check(decide(s=on.copy(enabled=false)).effectiveMs == 10000L)
    check(decide(s=on.copy(extraSeconds=-1)).reason == BootTimeoutPolicy.Reason.INVALID_SETTINGS)
    check(decide(s=on.copy(bootWindowSeconds=0)).reason == BootTimeoutPolicy.Reason.INVALID_SETTINGS)
    check(decide(now=300000).reason == BootTimeoutPolicy.Reason.OUTSIDE_BOOT_WINDOW)
    check(decide(now=299999).effectiveMs == 70000L)
    check(decide(now=null).reason == BootTimeoutPolicy.Reason.CLOCK_UNKNOWN)
    check(decide(now=-1).reason == BootTimeoutPolicy.Reason.CLOCK_UNKNOWN)
    check(decide(target=false).effectiveMs == 10000L)
    check(decide(finite=false).effectiveMs == 10000L)
    check(decide(ms=0).effectiveMs == 0L)
    check(decide(ms=-1).effectiveMs == -1L)
    check(decide(ms=Long.MAX_VALUE, max=Long.MAX_VALUE).reason == BootTimeoutPolicy.Reason.OVERFLOW)
    check(decide(ms=Int.MAX_VALUE.toLong()-1).reason == BootTimeoutPolicy.Reason.OVERFLOW)
    check(decide(s=on.copy(extraSeconds=0)).reason == BootTimeoutPolicy.Reason.ZERO_EXTRA)
    check(decide(s=on.copy(extraSeconds=120, bootWindowSeconds=900), now=600000).effectiveMs==130000L)
    println("PASS boot timeout arithmetic: 17 cases, no mutation or replay")
    val c = TraceProtocol.Clock(1234, 230000, 1795920000000, 220000)
    val old = TraceProtocol.event(TraceProtocol.Process.BACKGROUND, TraceProtocol.Phase.RECEIVER_ENTER,
        TraceProtocol.Outcome.OBSERVED, 42, 0)
    val modern = TraceProtocol.event(TraceProtocol.Process.BACKGROUND, TraceProtocol.Phase.RECEIVER_ENTER,
        TraceProtocol.Outcome.OBSERVED, 43, 0, c)
    check(modern.startsWith(old.replace("seq=42", "seq=43")))
    val report = TraceEvidence.analyze(sequenceOf(old, modern, modern.replace("pid=1234", "pid=999999999999"), modern+" secret=hidden", modern.replace("uptimeMs=230000", "uptimeMs=1")))
    check(report.acceptedEvents==2 && report.rejectedTraceLines==3)
    check(report.timedEvents.single().clock==c)
    check(report.timedEvents.single().sequence==43L)
    check(!report.sanitizedReport().contains("secret="))
    check(report.sanitizedReport().contains("host acceptance=UNKNOWN"))
    println("PASS legacy/timestamped trace parsing, malformed and privacy controls")
}
