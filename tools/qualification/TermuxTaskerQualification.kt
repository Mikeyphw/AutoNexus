import io.github.mikeyphw.autonexus.termuxtasker.*
import java.nio.file.Files
import java.io.File

fun main() {
    val p = TraceProtocol.Process.BACKGROUND
    val ph = TraceProtocol.Phase.RECEIVER_ENTER
    val o = TraceProtocol.Outcome.OBSERVED
    val clock = TraceProtocol.Clock(123, 2000, 1795920002000, 1000)
    val legacy = TraceProtocol.event(p, ph, o, 1, 0)
    val timed = TraceProtocol.event(p, ph, o, 2, 0, clock)
    val r = TraceEvidence.analyze(sequenceOf(legacy, timed))
    check(r.acceptedEvents == 2 && r.timedEvents.single().clock == clock)
    check(r.links().isEmpty())
    check(r.interpretation().contains("UNKNOWN"))
    val submit = TraceProtocol.event(TraceProtocol.Process.HOST, TraceProtocol.Phase.HOST_SUBMIT, o, 9, 0, clock, 7)
    val received = TraceProtocol.event(p, ph, o, 8, 0, clock.copy(pid=456, uptimeMs=2300, epochMs=1795920002300), 7)
    check(TraceEvidence.analyze(sequenceOf(submit,received)).links().single().submitToReceiverMs == 300L)
    check(TraceEvidence.analyze(sequenceOf(submit,submit.replace("seq=9", "seq=10"),received)).links().isEmpty())
    println("PASS timeline-local-identity-and-window")
    val malformed = sequenceOf(legacy, legacy+" secret=hidden", timed.replace("pid=123", "pid=99999999999"), "unrelated secret")
    val report = TraceEvidence.analyze(malformed)
    check(report.acceptedEvents == 1 && report.rejectedTraceLines == 2)
    check(!report.sanitizedReport().contains("secret"))
    check(TraceEvidence.analyze(generateSequence { legacy }.take(TraceEvidence.MAX_ACCEPTED_EVENTS+1)).truncated)
    check(TraceEvidence.analyze(generateSequence { "unrelated" }.take(TraceEvidence.MAX_INSPECTED_LINES+1)).truncated)
    check(TraceEvidence.analyze(sequenceOf(legacy),true).truncated)
    println("PASS legacy-privacy-malformed-and-bounded-import")
    val work=Files.createTempDirectory("an-qualification").toFile()
    try {
        val home=File(work,"home").apply { mkdir() }
        val prefix=File(work,"prefix").apply { mkdir() }
        val scripts=File(home,"scripts").apply { mkdir() }
        val script=File(scripts,"test.sh").apply { writeText("#!/system/bin/sh\nexit 0\n"); setExecutable(true) }
        File(scripts,"folder").mkdir()
        val outside=File(work,"outside").apply { writeText("private") }
        Files.createSymbolicLink(File(scripts,"escape").toPath(),outside.toPath())
        Files.createSymbolicLink(File(scripts,"alias").toPath(),script.toPath())
        check(EditorPathSuggestions.complete(scripts,"t",false,prefix,home)==listOf("test.sh"))
        check(EditorPathSuggestions.complete(scripts,"~/scripts/a",false,prefix,home)==listOf("~/scripts/alias"))
        check(EditorPathSuggestions.complete(scripts,"e",false,prefix,home).isEmpty())
        check(EditorPathSuggestions.complete(scripts,"%var",false,prefix,home).isEmpty())
        val listing=ScriptExplorer.browse(scripts,scripts)
        check(listing.available && listing.entries.any { it.label=="alias" } && listing.entries.none { it.label=="escape" })
        check(!ScriptExplorer.browse(scripts,work).available)
        val draft=EditorDraft("test.sh","",home.path,"","","",false,true)
        val inspection=EditorPreflight.inspect(draft,EditorPreflight.Roots(home,prefix,scripts))
        check(inspection.executable.state==EditorPreflight.State.EXECUTABLE)
        check(EditorPreflight.inspect(draft.copy(executable="escape"),EditorPreflight.Roots(home,prefix,scripts)).executable.state==EditorPreflight.State.OUTSIDE_SCOPE)
        check(EditorPreflight.inspect(draft.copy(executable="%cmd"),EditorPreflight.Roots(home,prefix,scripts)).executable.state==EditorPreflight.State.DEFERRED)
        val bridge=EditorDraftBridge(draft)
        val staged=draft.copy(arguments="edited")
        bridge.stage(staged); check(bridge.needsDiscardConfirmation(staged,draft)); bridge.returnToOriginal(draft)
        check(!bridge.enhanced && bridge.draft==draft)
        bridge.reopenEnhanced(draft.copy(stdin="new stock")); check(bridge.draft.stdin=="new stock")
    } finally { work.deleteRecursively() }
    println("PASS editor-path-alias-and-containment")
    check(TraceProtocol.isTrustedIdentity(TraceProtocol.PLUGIN,TraceProtocol.VERSION_NAME,TraceProtocol.VERSION_CODE,TraceProtocol.CERTIFICATE_SHA256))
    check(!TraceProtocol.isTrustedIdentity(TraceProtocol.PLUGIN,TraceProtocol.VERSION_NAME,TraceProtocol.VERSION_CODE,"bad"))
    for (locked in listOf(true,false)) for (seconds in listOf<Long?>(null,0,180,600)) for (service in listOf<Boolean?>(null,true,false))
        check(!BootReadinessPolicy.isExecutionConfirmed(BootReadinessPolicy.Evidence(!locked,seconds,service)))
    check(!ArgumentStudio.inspect("x") { null }.available)
    check(!ArgumentStudio.inspect("x".repeat(8193)) { error("must not tokenize") }.available)
    check(ArgumentStudio.inspect("x") { listOf("x") }.tokens==listOf("x"))
    check(ResultLengthObservation.inspect { null }==null)
    val length=ResultLengthObservation.inspect { if(it=="%stdout") "secret" else null }!!
    check(length.stdout==6L && !length.display().contains("secret"))
    check(!ResultLengthObservation.Lengths(-1,-1,-1,-1).valid())
    println("PASS no-replay-and-identity")
}
