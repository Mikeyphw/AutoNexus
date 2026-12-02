package io.github.mikeyphw.autonexus.autoinput

import io.github.mikeyphw.autonexus.diagnostics.BoundedTraceInput
import java.io.InputStream

/** Metadata only: never log nodes, event types/key codes, gestures, action arguments or result payloads. */
internal object AiTrace {
    const val PREFIX = "AutoNexus AI_TRACE "
    const val MAX_EVENTS = 512
    const val MAX_LINES = 12000
    const val MAX_BYTES = 512 * 1024
    const val MAX_LINE = 512
    const val MAX_IMPORTED = 2048
    enum class Stage { ATTEST, SERVICE_HOOKS, ACTION_HOOKS, GESTURE_HOOKS, EDITOR_HOOKS, EDITOR_UI_HOOKS, BOOT_HOOKS,
        NATIVE_ABI, NATIVE_MAP, LIMIT, BOOT_RECEIVER, SERVICE_CREATE, SERVICE_CONNECTED, SERVICE_INTERRUPT,
        SERVICE_DESTROY, ACCESS_EVENT, FIRE_RECEIVER, QUERY_RECEIVER, ACTION_V2, LEGACY_ACTION, UI_QUERY,
        GESTURE_ACTION, GESTURE_COMPLETE_CALLBACK, GESTURE_CANCEL_CALLBACK, EDITOR_SERIALIZE,
        EDITOR_SAVE, EDITOR_CANCEL, EDITOR_FINISH }
    enum class Outcome { VERIFIED, REFUSED, READY, UNAVAILABLE, ABI_PRESENT, ABI_UNREVIEWED, MAPPED_NAME_ONLY,
        NOT_OBSERVED, BEGIN, RETURNED, THREW, LINK_ERROR, RESULT_SUCCESS, RESULT_FAILURE, RESULT_CANCELLED,
        RESULT_UNKNOWN, TRUE, FALSE, UNKNOWN }
    private val hookStages = setOf(Stage.SERVICE_HOOKS,Stage.ACTION_HOOKS,Stage.GESTURE_HOOKS,Stage.EDITOR_HOOKS,Stage.EDITOR_UI_HOOKS,Stage.BOOT_HOOKS)
    private val actionStages = setOf(Stage.ACTION_V2,Stage.LEGACY_ACTION,Stage.UI_QUERY,Stage.GESTURE_ACTION)
    private val boolStages = setOf(Stage.EDITOR_FINISH)
    private val metaStages = hookStages + setOf(Stage.ATTEST,Stage.NATIVE_ABI,Stage.NATIVE_MAP,Stage.LIMIT)
    data class Event(val pid:Int,val instance:Long,val uptime:Long,val seq:Int,val call:Int,val duration:Long,
                     val stage:Stage,val outcome:Outcome) {
        fun valid():Boolean {
            if(pid<=0 || instance<0 || uptime<instance || seq !in 1..MAX_EVENTS+1 || call !in 0..MAX_EVENTS ||
                duration<0 || duration>uptime-instance || (stage==Stage.LIMIT)!=(seq==MAX_EVENTS+1)) return false
            if(stage in metaStages) {
                if(call!=0 || duration!=0L) return false
                return when(stage) {
                    Stage.ATTEST -> outcome in setOf(Outcome.VERIFIED,Outcome.REFUSED,Outcome.UNAVAILABLE)
                    Stage.NATIVE_ABI -> outcome in setOf(Outcome.ABI_PRESENT,Outcome.ABI_UNREVIEWED,Outcome.UNAVAILABLE)
                    Stage.NATIVE_MAP -> outcome in setOf(Outcome.MAPPED_NAME_ONLY,Outcome.NOT_OBSERVED,Outcome.UNAVAILABLE)
                    Stage.LIMIT -> outcome==Outcome.UNKNOWN
                    else -> outcome in setOf(Outcome.READY,Outcome.UNAVAILABLE)
                }
            }
            if(call==0 || call>seq) return false
            if(outcome==Outcome.BEGIN) return duration==0L && call==seq
            if(call>=seq) return false
            if(outcome==Outcome.THREW || outcome==Outcome.LINK_ERROR) return true
            return when(stage) {
                in actionStages -> outcome in setOf(Outcome.RESULT_SUCCESS,Outcome.RESULT_FAILURE,Outcome.RESULT_CANCELLED,Outcome.RESULT_UNKNOWN)
                in boolStages -> outcome in setOf(Outcome.TRUE,Outcome.FALSE,Outcome.UNKNOWN)
                else -> outcome==Outcome.RETURNED
            }
        }
        fun line()="${PREFIX}schema=1 pid=$pid instance=$instance uptime=$uptime seq=$seq call=$call duration=$duration stage=${stage.name} outcome=${outcome.name}"
    }
    private val pattern=Regex("""AutoNexus AI_TRACE schema=1 pid=([0-9]{1,10}) instance=([0-9]{1,19}) uptime=([0-9]{1,19}) seq=([0-9]{1,4}) call=([0-9]{1,4}) duration=([0-9]{1,19}) stage=([A-Z0-9_]+) outcome=([A-Z_]+)""")
    fun parse(line:String):Event? {
        if(line.length>MAX_LINE) return null
        val start=line.indexOf(PREFIX);if(start<0) return null
        val g=pattern.matchEntire(line.substring(start))?.groupValues ?: return null
        return try { Event(g[1].toInt(),g[2].toLong(),g[3].toLong(),g[4].toInt(),g[5].toInt(),g[6].toLong(),Stage.valueOf(g[7]),Outcome.valueOf(g[8])).takeIf { it.valid() } }
        catch (_:IllegalArgumentException) { null }
    }
    data class Review(val events:List<Event>,val rejected:Int,val duplicates:Int,val conflicts:Int,val incomplete:Boolean,
                      val matchedCalls:Int,val unpairedCalls:Int) {
        fun report()=buildString {
            appendLine("AutoNexus AI-F0 redacted evidence: accepted=${events.size} rejected=$rejected duplicates=$duplicates conflicts=$conflicts incomplete=$incomplete")
            appendLine("Matched synchronous calls=$matchedCalls; unpaired=$unpairedCalls. No cross-thread/process or gesture-to-dispatch correlation inferred.")
            events.forEach { appendLine(it.line()) }
            appendLine("Native result flags, receiver returns and gesture callbacks are not UI postcondition or Tasker host acknowledgement. Missing records do not prove failure. Library map names do not attest successful JNI execution. Physical device and unchanged Tasker bundles remain separate checks.")
        }
    }
    fun review(input:InputStream):Review {
        var rejected=0
        val scan=BoundedTraceInput.scan(input,MAX_BYTES,MAX_LINES,MAX_LINE,MAX_IMPORTED,listOf(PREFIX)) { line ->
            parse(line)?.line() ?: run { rejected++;null }
        }
        val unique=LinkedHashMap<Triple<Int,Long,Int>,Event>();val conflictKeys=HashSet<Triple<Int,Long,Int>>();var duplicates=0
        for(line in scan.records) {
            val e=parse(line) ?: continue;val key=Triple(e.pid,e.instance,e.seq)
            if(key in conflictKeys) continue
            val previous=unique[key]
            if(previous==e) duplicates++ else if(previous!=null) { unique.remove(key);conflictKeys.add(key) } else unique[key]=e
        }
        val events=unique.values.sortedWith(compareBy<Event> { it.pid }.thenBy { it.instance }.thenBy { it.seq })
        var matched=0;var unpaired=0;var gap=false
        for(rows in events.groupBy { it.pid to it.instance }.values) {
            if(rows.first().seq!=1 || rows.zipWithNext().any { (a,b)->b.seq!=a.seq+1 || b.uptime<a.uptime }) gap=true
            for(group in rows.filter { it.call>0 }.groupBy { it.call }.values) {
                val a=group.first();val b=group.getOrNull(1)
                if(group.size==2 && a.outcome==Outcome.BEGIN && b!=null && b.outcome!=Outcome.BEGIN && a.stage==b.stage && b.duration==b.uptime-a.uptime) matched++ else unpaired++
            }
        }
        return Review(events,rejected,duplicates,conflictKeys.size,scan.clipped || rejected>0 || conflictKeys.isNotEmpty() || gap || unpaired>0 || events.isEmpty() || events.any { it.stage==Stage.LIMIT },matched,unpaired)
    }
}
