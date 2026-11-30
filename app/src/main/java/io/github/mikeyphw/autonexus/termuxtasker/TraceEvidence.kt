package io.github.mikeyphw.autonexus.termuxtasker

import io.github.mikeyphw.autonexus.diagnostics.BoundedTraceInput
import java.io.InputStream

/**
 * TT-F0: privacy-bounded, user-initiated analysis of an already exported LSPosed log.
 * It is not a Tasker host hook, an execution receipt, or proof of non-delivery.
 * No command, argv, stdin, stdout, stderr, secret or raw log line is retained.
 */
object TraceEvidence {
    const val MAX_IMPORT_BYTES = 512 * 1024
    const val MAX_INSPECTED_LINES = 12_000
    const val MAX_LINE_CHARS = 1024
    const val MAX_ACCEPTED_EVENTS = TraceProtocol.MAX_EVENTS_PER_PROCESS * 6
    private const val PREFIX = "AutoNexus TT_TRACE "
    private val record = Regex(
        """AutoNexus TT_TRACE schema=([12]) process=(EDITOR|BACKGROUND|HOST|TERMUX) phase=([A-Z_]+) outcome=([A-Z_]+) seq=([0-9]+) elapsedMs=([0-9]+) correlation=(PROCESS_LOCAL_ONLY|HOST_ID_OBSERVED)(?: pid=([0-9]+) uptimeMs=([0-9]+) epochMs=([0-9]+) instanceMs=([0-9]+))?(?: hostId=([0-9]+))?(?: originalTimeoutSec=([0-9]+) effectiveTimeoutSec=([0-9]+))?(?: stdoutChars=(-1|[0-9]+) stdoutOriginalChars=(-1|[0-9]+) stderrChars=(-1|[0-9]+) stderrOriginalChars=(-1|[0-9]+))?"""
    )

    data class TimedEvent(val process: TraceProtocol.Process, val phase: TraceProtocol.Phase,
                          val outcome: TraceProtocol.Outcome, val sequence: Long,
                          val durationMs: Long, val clock: TraceProtocol.Clock, val hostId: Int? = null,
                          val timeout: TraceProtocol.Timeout? = null, val lengths: ResultLengthObservation.Lengths? = null)

    data class Snapshot(
        val inspectedLines: Int,
        val acceptedEvents: Int,
        val rejectedTraceLines: Int,
        val truncated: Boolean,
        val phaseCounts: Map<TraceProtocol.Phase, Int>,
        val outcomeCounts: Map<TraceProtocol.Outcome, Int>,
        val backgroundEvents: Int,
        val editorEvents: Int,
        val timedEvents: List<TimedEvent> = emptyList(),
        val hostEvents: Int = 0,
        val termuxEvents: Int = 0,
        val duplicates: Int = 0,
    ) {
        private fun seen(phase: TraceProtocol.Phase) = (phaseCounts[phase] ?: 0) != 0

        data class Link(val hostId: Int, val submitToReceiverMs: Long?, val timeoutObserved: Boolean,
                        val callbackHandlerObserved: Boolean, val lateCallbackObserved: Boolean)

        /** Only uniquely observed host execution IDs in a compatible clock window are paired. */
        fun links(): List<Link> {
            val host = timedEvents.filter { it.process == TraceProtocol.Process.HOST && it.hostId != null }
            val submits = host.filter { it.phase == TraceProtocol.Phase.HOST_SUBMIT }
                .distinctBy { Triple(it.clock.pid, it.clock.instanceMs, it.sequence) }
            return submits.mapNotNull { sent ->
                val id = sent.hostId ?: return@mapNotNull null
                fun sameBoot(e: TimedEvent): Boolean {
                    val a = e.clock.epochMs - e.clock.uptimeMs
                    val b = sent.clock.epochMs - sent.clock.uptimeMs
                    // Avoid overflow on malformed timestamps; normal epoch is later than boot uptime.
                    return a >= 0 && b >= 0 && kotlin.math.abs(a - b) <= 2000L
                }
                if (submits.count { it.hostId == id && sameBoot(it) } != 1) return@mapNotNull null
                val candidates = timedEvents.filter { it.hostId == id && sameBoot(it) &&
                    it.clock.uptimeMs - sent.clock.uptimeMs in 0..7_200_000L }
                val receivers = candidates.filter { it.phase == TraceProtocol.Phase.RECEIVER_ENTER &&
                    it.process == TraceProtocol.Process.BACKGROUND }
                    .distinctBy { Triple(it.clock.pid, it.clock.instanceMs, it.sequence) }
                val sameHost = candidates.filter { it.process == TraceProtocol.Process.HOST &&
                    it.clock.pid == sent.clock.pid && it.clock.instanceMs == sent.clock.instanceMs &&
                    it.sequence == sent.sequence }
                Link(id, receivers.singleOrNull()?.let { it.clock.uptimeMs - sent.clock.uptimeMs },
                    sameHost.any { it.phase == TraceProtocol.Phase.HOST_TIMEOUT },
                    sameHost.any { it.phase == TraceProtocol.Phase.HOST_RESULT_RETURN &&
                        it.outcome in setOf(TraceProtocol.Outcome.RESULT_OK, TraceProtocol.Outcome.RESULT_FAILED,
                            TraceProtocol.Outcome.RESULT_OTHER, TraceProtocol.Outcome.RESULT_PENDING) },
                    sameHost.any { it.outcome == TraceProtocol.Outcome.LATE_CALLBACK })
            }
        }

        /** Missing records can indicate missing or incomplete logs; never infer the script did not run. */
        fun interpretation(): String = when {
            truncated -> "Evidence incomplete (bounded import). No execution or host-delivery conclusion."
            acceptedEvents == 0 -> "No valid TT_TRACE events in this file. Verify LSPosed scope, identity and log export."
            !seen(TraceProtocol.Phase.RECEIVER_ENTER) ->
                "No receiver invocation observed in supplied trace. Missing events do not prove Tasker failed to dispatch."
            !seen(TraceProtocol.Phase.DISPATCH_ENTER) ->
                "Receiver observed, dispatch helper not observed. Command execution remains UNKNOWN."
            !seen(TraceProtocol.Phase.RESULT_SERVICE_ENTER) ->
                "Receiver/dispatch stage observed, result service not observed. Execution and callback remain UNKNOWN."
            !seen(TraceProtocol.Phase.CALLBACK_RETURN) ->
                "Result stage observed; local callback completion not observed. Tasker acceptance remains UNKNOWN."
            else -> "Local callback return observed. Tasker host acceptance remains UNKNOWN without linked host evidence."
        }

        /** Only closed enum counts and fixed text; never contains original file content. */
        fun sanitizedReport(): String = buildString {
            appendLine("AutoNexus Termux:Tasker TT-F0 redacted evidence report v1")
            appendLine("SOURCE=user-selected export; host acceptance=UNKNOWN; correlation=PROCESS_LOCAL_ONLY")
            appendLine("inspectedLines=$inspectedLines acceptedEvents=$acceptedEvents rejectedTraceLines=$rejectedTraceLines duplicates=$duplicates truncated=$truncated")
            appendLine("backgroundEvents=$backgroundEvents editorEvents=$editorEvents hostEvents=$hostEvents termuxEvents=$termuxEvents timedEvents=${timedEvents.size}")
            for (event in timedEvents) {
                appendLine("timing process=${event.process.name} phase=${event.phase.name} outcome=${event.outcome.name} " +
                    "seq=${event.sequence} durationMs=${event.durationMs} pid=${event.clock.pid} " +
                    "uptimeMs=${event.clock.uptimeMs} epochMs=${event.clock.epochMs} instanceMs=${event.clock.instanceMs}" +
                    (event.hostId?.let { " hostId=$it" } ?: "") +
                    (event.timeout?.let { " originalTimeoutSec=${it.originalSeconds} effectiveTimeoutSec=${it.effectiveSeconds}" } ?: "") +
                    (event.lengths?.let { " stdoutChars=${it.stdout} stdoutOriginalChars=${it.stdoutOriginal} stderrChars=${it.stderr} stderrOriginalChars=${it.stderrOriginal}" } ?: ""))
            }
            for (phase in TraceProtocol.Phase.entries) {
                val count = phaseCounts[phase] ?: 0
                if (count > 0) appendLine("phase.${phase.name}=$count")
            }
            for (outcome in TraceProtocol.Outcome.entries) {
                val count = outcomeCounts[outcome] ?: 0
                if (count > 0) appendLine("outcome.${outcome.name}=$count")
            }
            for (link in links()) appendLine("link hostId=${link.hostId} submitToReceiverMs=${link.submitToReceiverMs ?: "UNKNOWN"} " +
                "timeoutObserved=${link.timeoutObserved} handlerReturned=${link.callbackHandlerObserved} lateCallbackObserved=${link.lateCallbackObserved}")
            appendLine("LINK LIMIT: existing host ID plus clock proximity; duplicate IDs, missing logs or clock changes can prevent correlation. Termux service sequence is process-local.")
            appendLine("interpretation=${interpretation()}")
            appendLine("NOT PROOF OF: Tasker host acceptance, Termux execution, callback identity, reboot reliability")
        }
    }

    /** Accept only the collector's closed TSV format, never arbitrary columns or payloads. */
    private fun collectorRecord(line: String): String? {
        val f = line.split('\t')
        if (f.size !in setOf(10, 22) || f[0] !in setOf("LOGCAT", "LSPOSED_FILE")) return null
        val validStamp = when (f[1]) {
            "EPOCH" -> f[0] == "LOGCAT" && f[2].matches(Regex("[0-9]{1,16}\\.[0-9]{1,9}"))
            "LOCAL_UNBOUND" -> f[0] == "LSPOSED_FILE" && f[2].matches(Regex("(?:[0-9]{4}-)?[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}\\.[0-9]{3}"))
            "UNBOUND" -> f[2] == "unknown"
            else -> false
        }
        if (!validStamp || (f[3] != "unknown" && f[3].toIntOrNull()?.let { it > 0 } != true)) return null
        val schema = if (f.size == 10) "1" else f[10]
        if (schema !in setOf("1", "2")) return null
        fun present(from: Int, to: Int) = f.subList(from, to).none { it == "unknown" }
        fun absent(from: Int, to: Int) = f.subList(from, to).all { it == "unknown" }
        val raw = buildString {
            append("${PREFIX}schema=$schema process=${f[4]} phase=${f[5]} outcome=${f[6]} seq=${f[7]} elapsedMs=${f[8]} correlation=${f[9]}")
            if (f.size == 22) {
                if (present(11, 15)) append(" pid=${f[11]} uptimeMs=${f[12]} epochMs=${f[13]} instanceMs=${f[14]}")
                else if (!absent(11, 15)) return null
                if (f[15] != "unknown") append(" hostId=${f[15]}")
                if (present(16, 18)) append(" originalTimeoutSec=${f[16]} effectiveTimeoutSec=${f[17]}")
                else if (!absent(16, 18)) return null
                if (present(18, 22)) append(" stdoutChars=${f[18]} stdoutOriginalChars=${f[19]} stderrChars=${f[20]} stderrOriginalChars=${f[21]}")
                else if (!absent(18, 22)) return null
            }
        }
        return raw.takeIf { record.matches(it) }
    }

    internal fun canonicalCandidate(line: String): String? {
        val collector = line.startsWith("LOGCAT\t") || line.startsWith("LSPOSED_FILE\t")
        val start = line.indexOf(PREFIX)
        if (!collector && start < 0) return null
        if (line.length > MAX_LINE_CHARS) return PREFIX
        val raw = if (collector) collectorRecord(line) else line.substring(start)
        return raw?.takeIf { record.matches(it) } ?: PREFIX
    }

    /** Runs only over a capped, in-memory, user-selected export, never device-wide logging. */
    fun analyze(lines: Sequence<String>, clippedByBytes: Boolean = false, allowExactDuplicates: Boolean = false): Snapshot {
        val phases = mutableMapOf<TraceProtocol.Phase, Int>()
        val outcomes = mutableMapOf<TraceProtocol.Outcome, Int>()
        val timed = mutableListOf<TimedEvent>()
        var inspected = 0
        var accepted = 0
        var rejected = 0
        var background = 0
        var editor = 0
        var host = 0
        var termux = 0
        var truncated = clippedByBytes
        val seen = HashSet<TimedEvent>()
        var duplicates = 0
        val iterator = lines.iterator()
        while (iterator.hasNext()) {
            if (inspected >= MAX_INSPECTED_LINES || accepted >= MAX_ACCEPTED_EVENTS) {
                truncated = true
                break
            }
            val line = iterator.next()
            inspected++
            if (line.length > MAX_LINE_CHARS) {
                if (line.contains(PREFIX) || line.startsWith("LOGCAT\t") || line.startsWith("LSPOSED_FILE\t")) rejected++
                continue
            }
            val collector = line.startsWith("LOGCAT\t") || line.startsWith("LSPOSED_FILE\t")
            val start = line.indexOf(PREFIX)
            if (!collector && start < 0) continue
            val raw = if (collector) collectorRecord(line) else line.substring(start)
            val match = raw?.let { record.matchEntire(it) }
            if (match == null) { rejected++; continue }
            val g = match.groupValues
            val schema = g[1]
            val processText = g[2]
            val phase = TraceProtocol.Phase.entries.firstOrNull { it.name == g[3] }
            val outcome = TraceProtocol.Outcome.entries.firstOrNull { it.name == g[4] }
            val sequence = g[5].toLongOrNull()
            val duration = g[6].toLongOrNull()
            val linked = g[7] == "HOST_ID_OBSERVED"
            val id = g[12].toIntOrNull()?.takeIf { it >= 0 && it != Int.MAX_VALUE }
            if (phase == null || outcome == null || sequence == null || duration == null ||
                (linked != (id != null)) || (g[12].isNotEmpty() && id == null) ||
                (schema == "1" && (linked || processText == "HOST" || processText == "TERMUX")) ||
                (schema == "2" && g[8].isEmpty()) || (processText == "TERMUX" && linked)) { rejected++; continue }
            if (when (phase) {
                    TraceProtocol.Phase.HOST_POLICY -> schema != "2" || processText != "HOST" || !linked || outcome !in TraceProtocol.policyOutcomes
                    TraceProtocol.Phase.HOST_SETTINGS -> schema != "2" || processText != "HOST" || linked || outcome !in TraceProtocol.settingsOutcomes
                    else -> outcome in ((TraceProtocol.policyOutcomes + TraceProtocol.settingsOutcomes) - TraceProtocol.Outcome.EXTENDED)
                }) { rejected++; continue }
            val timeout = if (g[13].isNotEmpty()) {
                val a = g[13].toIntOrNull(); val b = g[14].toIntOrNull()
                if (a == null || b == null || processText != "HOST" || phase != TraceProtocol.Phase.HOST_DEADLINE || !linked ||
                    !TraceProtocol.Timeout(a,b).valid()) { rejected++; continue }
                TraceProtocol.Timeout(a,b)
            } else null
            val lengths = if (g[15].isNotEmpty()) {
                val values = (15..18).map { g[it].toLongOrNull() }
                if (values.any { it == null } || schema != "2" || !linked || phase != TraceProtocol.Phase.RESULT_LENGTHS ||
                    processText !in setOf("EDITOR", "HOST")) { rejected++; continue }
                val observed = ResultLengthObservation.Lengths(values[0]!!, values[1]!!, values[2]!!, values[3]!!)
                if (!observed.valid()) { rejected++; continue }
                observed
            } else null
            if (phase == TraceProtocol.Phase.RESULT_LENGTHS && lengths == null) { rejected++; continue }
            if (g[8].isNotEmpty()) {
                val pid = g[8].toIntOrNull()
                val uptime = g[9].toLongOrNull()
                val epoch = g[10].toLongOrNull()
                val instance = g[11].toLongOrNull()
                if (pid == null || uptime == null || epoch == null || instance == null) { rejected++; continue }
                val clock = TraceProtocol.Clock(pid, uptime, epoch, instance)
                if (!clock.valid()) { rejected++; continue }
                val event = TimedEvent(TraceProtocol.Process.valueOf(processText), phase, outcome, sequence, duration, clock, id, timeout, lengths)
                if (allowExactDuplicates && !seen.add(event)) { duplicates++; continue }
                timed += event
            }
            when (processText) {
                "BACKGROUND" -> background++
                "EDITOR" -> editor++
                "HOST" -> host++
                "TERMUX" -> termux++
            }
            phases[phase] = (phases[phase] ?: 0) + 1
            outcomes[outcome] = (outcomes[outcome] ?: 0) + 1
            accepted++
        }
        return Snapshot(inspected, accepted, rejected, truncated, phases.toMap(), outcomes.toMap(),
            background, editor, timed.toList(), host, termux, duplicates)
    }
}

/** Same archive limits as AN, retaining only closed trace candidates; never extracts archives. */
object TtEvidenceInput {
    fun review(input: InputStream): TraceEvidence.Snapshot {
        val scan = BoundedTraceInput.scan(input, TraceEvidence.MAX_IMPORT_BYTES, TraceEvidence.MAX_INSPECTED_LINES,
            TraceEvidence.MAX_LINE_CHARS, TraceEvidence.MAX_INSPECTED_LINES,
            listOf("AutoNexus TT_TRACE ", "LOGCAT\t", "LSPOSED_FILE\t"), TraceEvidence::canonicalCandidate)
        val report = TraceEvidence.analyze(scan.records.asSequence(), scan.clipped, allowExactDuplicates = scan.zip)
        return report.copy(inspectedLines = scan.inspected, truncated = report.truncated || report.rejectedTraceLines > 0)
    }
}
