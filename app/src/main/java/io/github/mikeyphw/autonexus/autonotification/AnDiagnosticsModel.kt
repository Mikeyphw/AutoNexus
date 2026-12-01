package io.github.mikeyphw.autonexus.autonotification

import java.util.ArrayDeque

/** Strict, bounded JSON *shape*, not a notification-content store. Only top-level native
 * descriptor labels may survive; arbitrary names, string/number values and escapes never
 * appear in the result. A malformed, duplicate, oversized or too-deep input is refused. */
internal object AnJsonPreview {
    const val MAX_CHARS = 32768
    const val MAX_NODES = 512
    const val MAX_DEPTH = 16
    enum class Kind { OBJECT, ARRAY, STRING, NUMBER, BOOLEAN, NULL }
    enum class Failure { TOO_LARGE, TOO_COMPLEX, MALFORMED }
    data class Node(val label: String, val kind: Kind, val children: List<Node> = emptyList())
    data class Result(val root: Node?, val failure: Failure?, val nodes: Int)
    private val labels = AnQueryFields.specs.map { it.variable }.toSet()
    private class Refusal(val reason: Failure) : RuntimeException()
    fun inspect(raw: String): Result {
        if (raw.length > MAX_CHARS) return Result(null, Failure.TOO_LARGE, 0)
        return try { Parser(raw).run() } catch (e: Refusal) { Result(null, e.reason, 0) }
    }
    fun boundLeaves(raw: String, source: Map<String,Any?>): List<AnNestedExtrasTrace.Leaf>? {
        if(raw.length>MAX_CHARS) return null
        return try { val p=Parser(raw,source);p.run();p.leaves.toList() } catch (_: Refusal) { null }
    }
    private class Parser(private val raw: String, private val source: Map<String,Any?>? = null) {
        val leaves = ArrayList<AnNestedExtrasTrace.Leaf>()
        private fun leaf(path: String, kind: Kind, actual: Any?, expected: Any?): Node {
            if(source!=null) {
                val confirmed=when(kind) {
                    Kind.STRING -> expected is String && expected==actual
                    Kind.BOOLEAN -> expected is Boolean && expected==actual
                    Kind.NUMBER -> expected is Number && actual is String && actual.length<=128 && try { java.math.BigDecimal(expected.toString()).compareTo(java.math.BigDecimal(actual))==0 } catch (_: NumberFormatException) { false }
                    else -> false
                }
                leaves.add(AnNestedExtrasTrace.Leaf(path,kind,confirmed))
            }
            return Node(path.substringAfterLast(" / "),kind)
        }
        private var i = 0
        private var nodes = 0
        private fun fail(): Nothing = throw Refusal(Failure.MALFORMED)
        private fun complex(): Nothing = throw Refusal(Failure.TOO_COMPLEX)
        private fun ws() { while (i < raw.length && raw[i] in " \t\r\n") i++ }
        private fun eat(c: Char): Boolean { ws(); if (i < raw.length && raw[i] == c) { i++; return true }; return false }
        private fun need(c: Char) { if (!eat(c)) fail() }
        private fun digit() = i < raw.length && raw[i] in '0'..'9'
        private fun keyword(k: String) { if (!raw.startsWith(k, i)) fail(); i += k.length }
        private fun hex(): Char {
            if (i + 4 > raw.length) fail()
            var v = 0
            repeat(4) { val c = raw[i++]; val n = when(c) { in '0'..'9' -> c-'0'; in 'a'..'f' -> c-'a'+10; in 'A'..'F' -> c-'A'+10; else -> fail() }; v = v*16+n }
            return v.toChar()
        }
        // Keys exist only on the parser stack for duplicate checking; never in public output.
        // Value strings are scanned without allocating decoded copies.
        private fun string(key: Boolean): String? {
            need('"'); val b = if (key) StringBuilder() else null
            var high = false
            while (i < raw.length) {
                val next = raw[i++]
                if (next == '"') { if (high) fail(); return b?.toString() }
                val c = if (next == '\\') {
                    if (i >= raw.length) fail()
                    when (val e = raw[i++]) { '"','\\','/' -> e; 'b' -> '\b'; 'f' -> '\u000c'; 'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; 'u' -> hex(); else -> fail() }
                } else { if (next < ' ') fail(); next }
                if (high && !c.isLowSurrogate()) fail()
                if (!high && c.isLowSurrogate()) fail()
                high = c.isHighSurrogate()
                b?.append(c)
            }
            fail()
        }
        private fun number() {
            if (i < raw.length && raw[i]=='-') i++
            if (!digit()) fail()
            if (raw[i]=='0') i++ else while (digit()) i++
            if (i < raw.length && raw[i]=='.') { i++; if (!digit()) fail(); while (digit()) i++ }
            if (i < raw.length && raw[i] in "eE") {
                i++; if (i < raw.length && raw[i] in "+-") i++
                if (!digit()) fail(); while (digit()) i++
            }
        }
        private fun node(label: String, depth: Int, record: Boolean, expected: Any? = null, path: String = label): Node {
            if (++nodes > MAX_NODES || depth > MAX_DEPTH) complex()
            ws(); if (i >= raw.length) fail()
            return when (raw[i]) {
                '{' -> {
                    i++; val children = ArrayList<Node>(); val seen = HashSet<String>()
                    if (!eat('}')) {
                        do {
                            val k = string(true) ?: fail(); if (!seen.add(k)) fail(); need(':')
                            val name = if (source==null && record && k in labels) k else "Member ${children.size+1}"
                            children.add(node(name,depth+1,false,(expected as? Map<*,*>)?.get(k),"$path / $name"))
                        } while (eat(',')); need('}')
                    }; Node(label,Kind.OBJECT,children.toList())
                }
                '[' -> {
                    i++; val children = ArrayList<Node>()
                    if (!eat(']')) {
                        do { children.add(node("Item ${children.size+1}",depth+1,depth==0,null,"$path / Item ${children.size+1}")) } while (eat(',')); need(']')
                    }; Node(label,Kind.ARRAY,children.toList())
                }
                '"' -> { val v=string(source!=null && expected is String); leaf(path,Kind.STRING,v,expected) }
                't' -> { keyword("true"); leaf(path,Kind.BOOLEAN,true,expected) }
                'f' -> { keyword("false"); leaf(path,Kind.BOOLEAN,false,expected) }
                'n' -> { keyword("null"); leaf(path,Kind.NULL,null,expected) }
                '-', in '0'..'9' -> { val start=i;number();leaf(path,Kind.NUMBER,if(source!=null && i-start<=128) raw.substring(start,i) else null,expected) }
                else -> fail()
            }
        }
        fun run(): Result { val root = node("JSON",0,true,source); ws(); if (i != raw.length) fail(); return Result(root,null,nodes) }
    }
}

/** One-shot capture for a user-selected disposable Query, using the exact native
 * TextNames output mapping as a random selector. No hidden configuration keys or native
 * Query launch. The selector is not a Tasker task identifier; deliberately copying it
 * to another Query defeats uniqueness, and a competing matching fire invalidates it. */
internal class AnQueryPreviewCapture(private val clock: () -> Long) {
    enum class State { IDLE, PREPARED, WAITING_SAVE, ARMED, RUNNING, READY, UNAVAILABLE, EXPIRED }
    class Ticket internal constructor(internal val owner: java.lang.ref.WeakReference<Any>? = null) {
        internal var fired = false
        internal var filling = false
    }
    data class Snapshot(val state: State, val shape: AnJsonPreview.Result?, val selector: String? = null)
    private var state = State.IDLE
    private var started = 0L
    private var selector: String? = null
    private var editor: java.lang.ref.WeakReference<Any>? = null
    private var ticket: Ticket? = null
    private var shape: AnJsonPreview.Result? = null
    private fun reset(next: State) { state=next; selector=null; ticket=null; shape=null; editor=null }
    private fun expire() {
        val now = clock()
        val limit = if(state==State.PREPARED || state==State.WAITING_SAVE) 15*60_000L else 60_000L
        if (state != State.IDLE && state != State.EXPIRED && (now < started || now-started >= limit)) reset(State.EXPIRED)
        else if((state==State.RUNNING && ticket?.owner?.get()==null) || (state==State.WAITING_SAVE && editor?.get()==null)) reset(State.UNAVAILABLE)
    }
    @Synchronized fun prepare(): String? {
        expire(); if (state == State.WAITING_SAVE || state == State.ARMED || state == State.RUNNING) return null
        started=clock(); if (started < 0) return null
        reset(State.PREPARED)
        return ("an_diag_"+java.util.UUID.randomUUID().toString().replace("-", "")).also { selector=it }
    }
    @Synchronized fun arm(owner: Any, configured: String?, jsonEnabled: Boolean): Boolean {
        expire(); if(state!=State.PREPARED || selector==null || configured!=selector || !jsonEnabled) return false
        editor=java.lang.ref.WeakReference(owner); state=State.WAITING_SAVE; return true
    }
    @Synchronized fun waitingFor(owner: Any?): Boolean { expire();return state==State.WAITING_SAVE && owner!=null && editor?.get()===owner }
    // Only the actual original successful result callback may arm the selected execution.
    @Synchronized fun saved(owner: Any?, configured: String?, jsonEnabled: Boolean, completed: Boolean): Boolean {
        if(!waitingFor(owner)) return false
        if(!completed || !jsonEnabled || configured!=selector) { reset(State.UNAVAILABLE);return false }
        started=clock(); if(started<0) { reset(State.UNAVAILABLE);return false }
        editor=null;state=State.ARMED;return true
    }
    @Synchronized fun observing(): Boolean { expire(); return state==State.ARMED || state==State.RUNNING }
    @Synchronized fun fire(owner: Any?, configured: String?, jsonEnabled: Boolean): Ticket? {
        expire(); if (state !in setOf(State.ARMED,State.RUNNING) || owner==null || selector==null || selector!=configured || !jsonEnabled) return null
        if(state==State.RUNNING) { reset(State.UNAVAILABLE); return null }
        return Ticket(java.lang.ref.WeakReference(owner)).also { ticket=it; state=State.RUNNING }
    }
    @Synchronized fun fireFinished(t: Ticket, owner: Any?, successful: Boolean) {
        expire(); if(state!=State.RUNNING || ticket!==t) return
        if(t.owner?.get() !== owner || !successful || t.fired) reset(State.UNAVAILABLE) else t.fired=true
    }
    @Synchronized fun begin(owner: Any?, configured: String?, jsonEnabled: Boolean, selectionBound: Boolean): Ticket? {
        expire(); val t=ticket ?: return null
        if(state!=State.RUNNING || owner==null || t.owner?.get() !== owner) return null
        if(!t.fired || t.filling || !selectionBound || !jsonEnabled || configured!=selector) { reset(State.UNAVAILABLE); return null }
        t.filling=true; return t
    }
    @Synchronized fun stillBound(t: Ticket, owner: Any?, configured: String?, jsonEnabled: Boolean): Boolean {
        expire(); return state==State.RUNNING && ticket===t && t.filling && t.owner?.get()===owner && owner!=null && selector!=null && configured==selector && jsonEnabled
    }
    @Synchronized fun complete(t: Ticket, confirmedJson: String?) {
        expire(); if (state != State.RUNNING || ticket !== t || !t.filling) return
        reset(State.UNAVAILABLE); shape=confirmedJson?.let(AnJsonPreview::inspect)
        if(shape!=null) state=State.READY
    }
    @Synchronized fun snapshot(): Snapshot { expire(); return Snapshot(state,shape,selector.takeIf { state==State.PREPARED || state==State.WAITING_SAVE || state==State.ARMED }) }
    @Synchronized fun clear() { reset(State.IDLE); started=0 }
}

/** Optional, volatile diagnostics timeline. Only closed event kinds and monotonic time
 * are retained. Disabled by default; reset/expiry purges observations, no IO in callbacks. */
internal class AnDiagnosticTimeline(private val clock: () -> Long) {
    enum class Kind { CONNECTED, DISCONNECTED, DESTROYED, CONNECTION_UNKNOWN, POSTED, REMOVED, TOAST, FILTER_ACCEPTED, FILTER_REJECTED, ACTION_RETURN, RULE_DECISION, QUERY_OUTPUT, TILE_EVENT, REBIND_REQUEST }
    data class Event(val kind: Kind, val elapsed: Long)
    data class Snapshot(val enabled: Boolean, val events: List<Event>, val evicted: Long)
    private val events = ArrayDeque<Event>()
    private var enabled = false
    private var dropped = 0L
    private var last = -1L
    private fun purge(now: Long) {
        if (now < 0 || now < last) { events.clear(); dropped=0; last=now; return }
        while (events.firstOrNull()?.let { now-it.elapsed >= 15*60_000L } == true) events.removeFirst()
        last=now
    }
    @Synchronized fun enable(value: Boolean) { if (value != enabled) { events.clear(); dropped=0; last=-1L }; enabled=value }
    @Synchronized fun clear() { events.clear(); dropped=0; last=-1L }
    @Synchronized fun record(kind: Kind) {
        if (!enabled) return
        val now=clock(); purge(now); if(now < 0) return
        if (events.size == 256) { events.removeFirst(); if(dropped < Long.MAX_VALUE) dropped++ }
        events.addLast(Event(kind,now))
    }
    @Synchronized fun snapshot(): Snapshot { purge(clock()); return Snapshot(enabled,events.toList(),dropped) }
    /** Closed, bounded export schema. No user strings, identifiers or raw callback arguments. */
    @Synchronized fun export(filter: Kind?): String? {
        purge(clock())
        if (!enabled) return null
        val selected = events.filter { filter == null || it.kind == filter }
        if (selected.isEmpty()) return null
        return buildString {
            append("schema=autonexus.an.timeline.v1\n")
            append("filter=").append(filter?.name ?: "ALL").append('\n')
            append("count=").append(selected.size).append('\n')
            append("capacity_evictions=").append(dropped).append('\n')
            append("elapsed_ms_since_boot,event_kind\n")
            selected.forEach { append(it.elapsed).append(',').append(it.kind.name).append('\n') }
        }.takeIf { it.length <= 16384 }
    }
}
