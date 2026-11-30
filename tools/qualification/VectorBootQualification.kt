import io.github.mikeyphw.autonexus.termuxtasker.*
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Process
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Phase
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Outcome
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Clock
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Timeout
import java.io.*
import java.util.zip.*

fun main(args:Array<String>) {
    val result=File(args[0]).inputStream().use(TtEvidenceInput::review)
    println("TT_VECTOR_ACTUAL accepted=${result.acceptedEvents} duplicates=${result.duplicates} rejected=${result.rejectedTraceLines} incomplete=${result.truncated}")
    check(result.acceptedEvents==188 && result.duplicates==188 && result.rejectedTraceLines==0 && !result.truncated)
    check(result.timedEvents.any{it.phase==Phase.HOST_DEADLINE && it.hostId==12 && it.timeout==Timeout(10,10)})
    check(result.timedEvents.any{it.phase==Phase.HOST_CALLBACK_RETURN && it.hostId==12 && it.outcome==Outcome.LATE_CALLBACK})
    check(result.timedEvents.any{it.phase==Phase.HOST_DEADLINE && it.timeout==Timeout(10,70)})
    val clock=Clock(10,2000,1795920002000,1000)
    val settings=TraceProtocol.event(Process.HOST,Phase.HOST_SETTINGS,Outcome.POLICY_READY,0,0,clock)
    val policy=TraceProtocol.event(Process.HOST,Phase.HOST_POLICY,Outcome.CACHE_STALE,1,0,clock,12)
    fun review(s:String)=TtEvidenceInput.review(ByteArrayInputStream(s.toByteArray()))
    check(review("$settings\n$policy").acceptedEvents==2)
    check(review(policy.replace("process=HOST","process=EDITOR")).rejectedTraceLines==1)
    check(review(policy.replace("HOST_POLICY","HOST_SUBMIT")).rejectedTraceLines==1)
    check(review(settings.replace("POLICY_READY","EXTENDED")).rejectedTraceLines==1)
    check(review(policy+" secret=abc").sanitizedReport().contains("secret=abc").not())
    fun zip(vararg entries:Pair<String,String>)=ByteArrayOutputStream().also{out->ZipOutputStream(out).use{z->for((name,value)in entries){z.putNextEntry(ZipEntry(name));z.write(value.toByteArray());z.closeEntry()}}}.toByteArray()
    val archive=zip("log/verbose_test.log" to policy,"log/modules_test.log" to policy,"tombstones/private" to settings)
    val r=TtEvidenceInput.review(ByteArrayInputStream(archive));check(r.acceptedEvents==1 && r.duplicates==1)
    check(TtEvidenceInput.review(ByteArrayInputStream(archive.copyOf(24))).truncated)
    check(TtEvidenceInput.review(ByteArrayInputStream(zip("../log/modules_test.log" to policy))).truncated)
    println("TT_HF02_VECTOR_ARCHIVE_AND_POLICY_PASS")
}
