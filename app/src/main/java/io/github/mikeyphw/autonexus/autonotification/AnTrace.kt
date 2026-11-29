package io.github.mikeyphw.autonexus.autonotification

import java.util.concurrent.atomic.AtomicInteger

/** Closed, process-local evidence. No notification text, IDs, keys, values or exception messages. */
object AnTrace {
    const val PREFIX = "AutoNexus AN_TRACE "
    const val MAX_EVENTS = 512
    const val MAX_LINES = 12000
    const val MAX_BYTES = 512 * 1024
    const val MAX_TEXT = 4096
    const val MAX_LINE = 1024
    enum class Stage { READY, INCOMPATIBLE, UNAVAILABLE, LIMIT, HTML, BUILDER_INPUT, BUILD, POST, LISTENER_CONNECTED,
        LISTENER_DISCONNECTED, LISTENER_POSTED, LISTENER_REMOVED, EDITOR_SERIALIZE, EDITOR_RESULT,
        SHADE_READY, SHADE_UNAVAILABLE, SYSTEM_RECEIVED, SHADE_BEFORE, SHADE_AFTER, SHADE_SKIPPED }
    enum class Outcome { OBSERVED, RETURNED, THREW, UNKNOWN }
    enum class Field { NONE, HTML, TITLE, TEXT, BIG_TITLE, BIG_TEXT, SUBTEXT, INFO }
    enum class Shape { NONE, ABSENT, EMPTY, PLAIN, SPANNED, OVERSIZE, UNKNOWN }
    enum class Input { NONE, DISABLED, PLAIN, MARKUP, OVERSIZE, UNKNOWN }
    // Bit set: StyleSpan, UnderlineSpan, StrikethroughSpan, ForegroundColorSpan,
    // BackgroundColorSpan, RelativeSizeSpan, AbsoluteSizeSpan, TypefaceSpan, URLSpan.
    const val STYLE_MASK = 511
    data class Event(val pid: Int, val instance: Long, val uptime: Long, val seq: Int,
                     val group: Int, val stage: Stage, val outcome: Outcome,
                     val field: Field = Field.NONE, val shape: Shape = Shape.NONE,
                     val mask: Int = 0, val input: Input = Input.NONE) {
        fun valid(): Boolean {
            if (pid <= 0 || instance < 0 || uptime < instance || seq !in 1..MAX_EVENTS+1 ||
                group !in 0..MAX_EVENTS*2 || mask !in 0..STYLE_MASK ||
                (shape != Shape.SPANNED && mask != 0) || (stage == Stage.LIMIT) != (seq == MAX_EVENTS+1)) return false
            if (when (stage) {
                Stage.READY, Stage.BUILDER_INPUT, Stage.SHADE_READY, Stage.SYSTEM_RECEIVED, Stage.SHADE_BEFORE -> outcome != Outcome.OBSERVED
                Stage.INCOMPATIBLE, Stage.UNAVAILABLE, Stage.SHADE_UNAVAILABLE, Stage.SHADE_SKIPPED, Stage.LIMIT -> outcome != Outcome.UNKNOWN
                Stage.POST -> outcome == Outcome.UNKNOWN
                else -> outcome !in setOf(Outcome.RETURNED, Outcome.THREW)
            }) return false
            return when (stage) {
                Stage.HTML -> group > 0 && field == Field.HTML && input != Input.NONE && shape != Shape.NONE
                Stage.BUILDER_INPUT, Stage.BUILD, Stage.POST, Stage.SYSTEM_RECEIVED, Stage.SHADE_BEFORE, Stage.SHADE_AFTER, Stage.SHADE_SKIPPED -> group > 0 && field !in setOf(Field.NONE, Field.HTML) &&
                    input == Input.NONE && shape != Shape.NONE
                else -> group == 0 && field == Field.NONE && input == Input.NONE && shape == Shape.NONE && mask == 0
            }
        }
        fun line(): String = "${PREFIX}schema=1 pid=$pid instance=$instance uptime=$uptime seq=$seq group=$group " +
            "stage=${stage.name} outcome=${outcome.name} field=${field.name} shape=${shape.name} mask=$mask input=${input.name}"
    }
    private val pattern = Regex("""AutoNexus AN_TRACE schema=1 pid=([0-9]{1,10}) instance=([0-9]{1,19}) uptime=([0-9]{1,19}) seq=([0-9]{1,4}) group=([0-9]{1,4}) stage=([A-Z_]+) outcome=([A-Z_]+) field=([A-Z_]+) shape=([A-Z_]+) mask=([0-9]{1,3}) input=([A-Z_]+)""")
    fun parse(line: String): Event? {
        if (line.length > MAX_LINE) return null
        val start = line.indexOf(PREFIX)
        if (start < 0) return null
        val g = pattern.matchEntire(line.substring(start))?.groupValues ?: return null
        return try { Event(g[1].toInt(), g[2].toLong(), g[3].toLong(), g[4].toInt(), g[5].toInt(),
            Stage.valueOf(g[6]), Outcome.valueOf(g[7]), Field.valueOf(g[8]), Shape.valueOf(g[9]),
            g[10].toInt(), Input.valueOf(g[11])).takeIf { it.valid() } } catch (_: IllegalArgumentException) { null }
    }
    data class Review(val events: List<Event>, val rejected: Int, val incomplete: Boolean, val duplicates: Int = 0) {
        fun report(): String = buildString {
            appendLine("AutoNexus AN redacted evidence; accepted=${events.size} rejected=$rejected duplicates=$duplicates incomplete=$incomplete")
            events.forEach { appendLine(it.line()) }
            appendLine("Group IDs are local to a synchronous build/post call and process instance. No conversion-to-field mapping is inferred.")
            appendLine("Listener posted/removed callbacks are sampled (64 per process); absence is not proof of failed delivery.")
            appendLine("Rendered shade, delivery, original editor bundle equality and styling-loss causation require independent device observation.")
        }
    }
    fun review(lines: Sequence<String>, clipped: Boolean = false, allowExactDuplicates: Boolean = false): Review {
        val events = ArrayList<Event>()
        var rejected = 0
        var inspected = 0
        var incomplete = clipped
        val seen = HashMap<Triple<Int, Long, Int>, Event>()
        var duplicates = 0
        for (line in lines) {
            if (++inspected > MAX_LINES) { incomplete = true; break }
            if (!line.contains(PREFIX)) continue
            val e = parse(line)
            if (e == null) { rejected++; continue }
            val key = Triple(e.pid, e.instance, e.seq)
            val prior = seen[key]
            if (prior != null) {
                if (allowExactDuplicates && prior == e) duplicates++ else rejected++
                continue
            }
            if (events.size >= MAX_EVENTS * 4) { incomplete = true; break }
            seen[key] = e
            if (e.stage == Stage.LIMIT) incomplete = true
            events += e
        }
        if (rejected > 0 || events.isEmpty() || events.groupBy { it.pid to it.instance }.values.any { rows ->
                rows.map { it.seq }.sorted() != (1..rows.size).toList()
            }) incomplete = true
        return Review(events.toList(), rejected, incomplete, duplicates)
    }
    class Budget(private val maximum: Int) {
        private val count = AtomicInteger(0)
        fun exhausted(): Boolean = count.get() >= maximum
        fun next(): Int? {
            while (true) {
                val before = count.get()
                if (before >= maximum) return null
                if (count.compareAndSet(before, before + 1)) return before + 1
            }
        }
    }
    fun input(enabled: Boolean, text: String?): Input = when {
        !enabled -> Input.DISABLED
        text == null -> Input.UNKNOWN
        text.length > MAX_TEXT -> Input.OVERSIZE
        '<' in text && '>' in text -> Input.MARKUP
        else -> Input.PLAIN
    }
}
