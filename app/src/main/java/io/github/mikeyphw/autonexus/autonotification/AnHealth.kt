package io.github.mikeyphw.autonexus.autonotification

/** Bounded process-local observations. No notification, reply, toast or action content is read. */
internal class AnHealth(private val clock: () -> Long) {
    val queryPreview = AnQueryPreviewCapture(clock)
    val timeline = AnDiagnosticTimeline(clock)
    private fun event(kind: AnDiagnosticTimeline.Kind) = timeline.record(kind)
    enum class Connection { UNKNOWN, CONNECTED, DISCONNECTED, DESTROYED }
    data class Tile(val listening: Boolean, val state: Int?, val clicks: Long, val observedAt: Long)
    data class Snapshot(val connection: Connection, val posted: Long, val removed: Long, val toasts: Long,
                        val matched: Long, val rejected: Long, val tiles: List<Tile?>, val query: QueryShape?, val interceptMatched: Long, val interceptRejected: Long, val filters: List<FilterCount>, val filterDetails: List<AnFilterTrace.Result>, val actionResults: List<ActionResultCount>, val actionObserverReady: Boolean, val queryProvenance: AnQueryTrace.Result?, val actionCorrelations: List<AnActionTrace.Result> = emptyList(), val ruleObservations: List<RuleObservation> = emptyList(), val ruleObserverReady: Boolean = false, val querySelection: AnQuerySelectionTrace.Result? = null, val queryFields: AnQueryFieldTrace.Result? = null)
    data class QueryShape(val fields: Int, val scalar: Int, val array: Int, val other: Int, val truncated: Boolean,
                          val known: List<KnownOutput> = emptyList())
    data class KnownOutput(val name: String, val entries: Int, val scalar: Int, val array: Int, val other: Int)
    // Literal names from exact Query DEX, not arbitrary user-created variable names.
    private val queryNames = listOf("anjson", "aninternalactions", "antexts", "antextsbig", "animages", "animagesbig")
    enum class FilterKind { INTERCEPT, ACTION, REPLY }
    data class FilterCount(val kind: FilterKind, val accepted: Long, val rejected: Long)
    private val filterDetails = arrayOfNulls<AnFilterTrace.Result>(FilterKind.entries.size)
    @Synchronized fun filterDetail(value: AnFilterTrace.Result) { filterDetails[value.kind.ordinal] = value }
    private val filterCounts = Array(FilterKind.entries.size) { LongArray(2) }
    @Synchronized fun filterGate(kind: FilterKind, accepted: Boolean) {
        val counts = filterCounts[kind.ordinal]; val index = if (accepted) 0 else 1
        counts[index] = increment(counts[index])
        event(if (accepted) AnDiagnosticTimeline.Kind.FILTER_ACCEPTED else AnDiagnosticTimeline.Kind.FILTER_REJECTED)
    }
    /** Original rule decisions, not distinct notifications or proof of cancellation/snooze completion. */
    enum class RuleBoundary(val label: String) { BLOCK("Original stored Block decision"), SNOOZE("Original Snooze candidate selection") }
    data class RuleObservation(val boundary: RuleBoundary, val accepted: Long, val rejected: Long, val unknown: Long)
    private val ruleCounts = Array(RuleBoundary.entries.size) { LongArray(3) }
    private var rulesReady = false
    @Synchronized fun ruleObserverReady() { rulesReady = true }
    @Synchronized fun ruleDecision(boundary: RuleBoundary, result: Boolean?) {
        val counts = ruleCounts[boundary.ordinal]
        val i = when (result) { true -> 0; false -> 1; null -> 2 }
        counts[i] = increment(counts[i])
        event(AnDiagnosticTimeline.Kind.RULE_DECISION)
    }
    /** Counts native invocation outcomes, not unique notifications or target-app completion. */
    enum class ActionBoundary(val label: String) {
        ACTION("Named action"), NAMED_REPLY("Named reply"), DIRECT_REPLY("Direct reply")
    }
    enum class ActionOutcome(val label: String) {
        SUCCESS("Native success"), FAILED("Native failure"), CANCELLED("Native cancellation"),
        NO_REMOTE_INPUT("Remote input unavailable"), UNRESOLVED_VARIABLE("Unresolved Tasker variable"), NO_REGISTERED_ACTION("No registered action or expired action"), EXCEPTION("Native exception"), UNKNOWN("Result unavailable")
    }
    data class ActionResultCount(val boundary: ActionBoundary, val outcome: ActionOutcome, val count: Long)
    private val actionCounts = Array(ActionBoundary.entries.size) { LongArray(ActionOutcome.entries.size) }
    private var actionReady = false
    private val actionCorrelations = arrayOfNulls<AnActionTrace.Result>(ActionBoundary.entries.size)
    @Synchronized fun actionCorrelation(value: AnActionTrace.Result) { actionCorrelations[value.boundary.ordinal] = value }
    @Synchronized fun actionObserverReady() { actionReady = true }
    @Synchronized fun actionResult(boundary: ActionBoundary, outcome: ActionOutcome) {
        val counts = actionCounts[boundary.ordinal]
        counts[outcome.ordinal] = increment(counts[outcome.ordinal])
        event(AnDiagnosticTimeline.Kind.ACTION_RETURN)
    }
    private var query: QueryShape? = null
    private var provenance: AnQueryTrace.Result? = null
    private var selection: AnQuerySelectionTrace.Result? = null
    private var fields: AnQueryFieldTrace.Result? = null
    private var interceptMatched = 0L; private var interceptRejected = 0L
    private var connection = Connection.UNKNOWN
    private var posted = 0L; private var removed = 0L; private var toasts = 0L
    private var matched = 0L; private var rejected = 0L
    private var rebindAt: Long? = null
    private var attempts = 0
    private val tiles = arrayOfNulls<Tile>(40)
    private fun increment(n: Long) = if (n == Long.MAX_VALUE) n else n + 1
    @Synchronized fun connection(value: Connection) { connection = value; event(when(value) {
        Connection.CONNECTED -> AnDiagnosticTimeline.Kind.CONNECTED; Connection.DISCONNECTED -> AnDiagnosticTimeline.Kind.DISCONNECTED
        Connection.DESTROYED -> AnDiagnosticTimeline.Kind.DESTROYED; Connection.UNKNOWN -> AnDiagnosticTimeline.Kind.CONNECTION_UNKNOWN }) }
    @Synchronized fun post() { posted = increment(posted); event(AnDiagnosticTimeline.Kind.POSTED) }
    @Synchronized fun remove() { removed = increment(removed); event(AnDiagnosticTimeline.Kind.REMOVED) }
    @Synchronized fun toast() { toasts = increment(toasts); event(AnDiagnosticTimeline.Kind.TOAST) }
    @Synchronized fun match(value: Boolean) { if (value) matched = increment(matched) else rejected = increment(rejected) }
    @Synchronized fun interceptMatch(value: Boolean) {
        if (value) interceptMatched = increment(interceptMatched) else interceptRejected = increment(interceptRejected)
    }
    /** Retain only fixed, APK-proven names and counts. Never retain caller keys or values. */
    @Synchronized fun queryShape(values: Map<*, *>, routes: AnQueryTrace.Result? = null, selected: AnQuerySelectionTrace.Result? = null, attributed: AnQueryFieldTrace.Result? = null) {
        if (values.javaClass != java.util.HashMap::class.java) return
        val counts = IntArray(3)
        val known = Array(queryNames.size) { IntArray(3) }
        for ((key, v) in values.entries.take(256)) {
            val type = when (v) {
                is String, is Number, is Boolean -> 0
                is Array<*>, is ArrayList<*> -> 1
                else -> 2
            }
            counts[type]++
            if (key !is String || key.length > 64) continue
            for ((index, name) in queryNames.withIndex()) {
                // Native addArrayVariable appends a one-based integer to the literal name.
                val suffix = if (key.startsWith(name)) key.substring(name.length) else continue
                if ((index == 0 && suffix.isEmpty()) || (index != 0 && suffix.isNotEmpty() &&
                        suffix.length <= 10 && suffix[0] in '1'..'9' && suffix.all { it in '0'..'9' } &&
                        suffix.toIntOrNull() != null)) {
                    known[index][type]++; break
                }
            }
        }
        event(AnDiagnosticTimeline.Kind.QUERY_OUTPUT)
        provenance = routes
        selection = selected
        fields = attributed
        query = QueryShape(values.size, counts[0], counts[1], counts[2], values.size > 256,
            known.mapIndexedNotNull { i, c -> c.sum().takeIf { it > 0 }?.let { KnownOutput(queryNames[i], it, c[0], c[1], c[2]) } })
    }
    @Synchronized fun tile(number: Int, listening: Boolean?, state: Int?, click: Boolean) {
        if (number !in 1..40) return
        val previous = tiles[number - 1]
        val active = listening ?: previous?.listening ?: false
        event(AnDiagnosticTimeline.Kind.TILE_EVENT)
        tiles[number - 1] = Tile(active, if (active) state?.takeIf { it in 0..2 } else null,
            if (click) increment(previous?.clicks ?: 0L) else previous?.clicks ?: 0L, clock())
    }
    @Synchronized fun snapshot() = Snapshot(connection, posted, removed, toasts, matched, rejected, tiles.toList(), query, interceptMatched, interceptRejected, FilterKind.entries.map { FilterCount(it, filterCounts[it.ordinal][0], filterCounts[it.ordinal][1]) }, filterDetails.filterNotNull(),
        ActionBoundary.entries.flatMap { boundary -> ActionOutcome.entries.mapNotNull { outcome ->
            actionCounts[boundary.ordinal][outcome.ordinal].takeIf { it != 0L }?.let { ActionResultCount(boundary, outcome, it) }
        } }, actionReady, provenance, actionCorrelations.filterNotNull(), RuleBoundary.entries.map { RuleObservation(it, ruleCounts[it.ordinal][0], ruleCounts[it.ordinal][1], ruleCounts[it.ordinal][2]) }, rulesReady, selection, fields)
    /** Only a deliberate user request with access granted and a confirmed disconnected state. */
    @Synchronized fun authorizeRebind(approved: Boolean, access: Boolean): Boolean {
        val now = clock()
        if (!approved || !access || connection != Connection.DISCONNECTED || attempts >= 2 || now < 0 ||
            rebindAt?.let { now < it || now - it < 60_000 } == true) return false
        attempts++; rebindAt = now; event(AnDiagnosticTimeline.Kind.REBIND_REQUEST)
        return true
    }
}

/** One bounded invocation-local trace, never a replay or an independent matcher. The only
 * references to target objects are transient identity witnesses while d0 is on the stack.
 * Only bounded invocation-local operands required by the exact native branches are inspected.
 * No raw values, identifiers, or target objects are retained in published diagnostics. */
internal class AnFilterTrace {
    enum class Criterion(val label: String) {
        PACKAGE("Package"), APP("App name"), TEXT("Text"), CATEGORY("Channel/category name"), TITLE("Title"), APP_LIST("Application-list alternative"), UNCLASSIFIED("Unclassified comparison")
    }
    enum class Gate(val label: String) {
        CONTEXT("Notification context / persistent-state condition"), ID("Notification ID"),
        MEDIA("Media session required"), IGNORE_GROUP("Ignore group summary"), GROUP("Group summary required"),
        IMPORTANCE("Channel importance"), REPLY("Reply action required"), APP_LIST("Application list"), PRIORITY("Notification priority")
    }
    enum class Outcome { PASSED, FAILED, NOT_REQUIRED, UNKNOWN }
    data class GateResult(val gate: Gate, val outcome: Outcome)
    data class Count(val criterion: Criterion, val accepted: Int, val rejected: Int)
    data class Result(val kind: AnHealth.FilterKind, val accepted: Boolean, val comparisons: List<Count>, val truncated: Boolean,
                      val eventType: Boolean? = null, val ambiguousEventType: Boolean = false,
                      val gates: List<GateResult> = emptyList(), val ambiguousGates: Boolean = false) {
        // Exact d0 ANDs the event-type gate and each of these five marked f0 returns.
        // Unclassified calls include OR alternatives and must never be attributed as a cause.
        val decisiveCriteria: List<Criterion> get() = if (!accepted && !truncated && !inconsistent)
            comparisons.filter { it.criterion != Criterion.UNCLASSIFIED && it.criterion != Criterion.APP_LIST && it.rejected == 1 && it.accepted == 0 }.map { it.criterion } else emptyList()
        val eventTypeRejected: Boolean get() = !accepted && !truncated && !inconsistent && eventType == false
        val decisiveGates: List<Gate> get() = if (!accepted && !truncated && !inconsistent)
            gates.filter { it.outcome == Outcome.FAILED }.map { it.gate } else emptyList()
        val inconsistent: Boolean get() = ambiguousEventType || ambiguousGates ||
            comparisons.any { it.criterion != Criterion.UNCLASSIFIED && it.criterion != Criterion.APP_LIST && it.accepted + it.rejected > 1 } ||
            (accepted && (eventType == false || gates.any { it.outcome == Outcome.FAILED } ||
                comparisons.any { it.criterion != Criterion.UNCLASSIFIED && it.criterion != Criterion.APP_LIST && it.rejected > 0 }))
    }
    class Frame internal constructor(internal val previous: Frame?, internal val notification: Any?, internal val filter: Any?,
                                     internal val kind: AnHealth.FilterKind?, internal val depth: Int, internal val context: Any?) {
        internal val gates = arrayOfNulls<Outcome>(Gate.entries.size)
        internal var pending: Gate? = null
        internal var lastGate = -1
        internal var ambiguousGates = false
        internal var idReads = 0
        internal var idSource: String? = null
        internal var number: Int? = null
        internal var importance: ArrayList<*>? = null
        internal var importanceValues: List<Int>? = null
        internal var importanceSource: String? = null
        internal var importanceSourceSeen = false
        internal var listSize = 0
        internal var apps: ArrayList<*>? = null
        internal var appWitness: List<Any?>? = null
        internal var listSeen = 0
        internal var marker: Criterion? = null
        internal var eventType: Boolean? = null
        internal var eventTypeSeen = false
        internal var ambiguousEventType = false
        internal val counts = Array(Criterion.entries.size) { IntArray(2) }
        internal var seen = 0
        internal var truncated = false
        internal var ticket: Ticket? = null
    }
    class Ticket internal constructor(internal val frame: Frame, internal val criterion: Criterion)
    private val active = ThreadLocal<Frame>()
    /** A nested unknown/overflow invocation shadows its caller; it cannot pollute a parent's trace. */
    fun enter(notification: Any?, filter: Any?, kind: AnHealth.FilterKind?, context: Any? = null): Frame {
        val parent = active.get()
        val depth = (parent?.depth ?: 0) + 1
        val admitted = kind.takeIf { depth <= 8 && notification != null && filter != null }
        val frame = Frame(parent, notification.takeIf { admitted != null }, filter.takeIf { admitted != null }, admitted, depth, context.takeIf { admitted != null })
        active.set(frame)
        return frame
    }
    fun eventType(filter: Any?, notification: Any?, result: Boolean?) {
        val f = active.get() ?: return
        if (f.kind == null || f.filter !== filter || f.notification !== notification) return
        if (f.eventTypeSeen || result == null) f.ambiguousEventType = true
        f.eventTypeSeen = true
        f.eventType = result
    }
    private fun start(f: Frame, gate: Gate): Boolean {
        if (gate.ordinal <= f.lastGate || f.gates.any { it == Outcome.FAILED } || f.eventType == false) {
            f.ambiguousGates = true; return false
        }
        f.pending = gate; f.lastGate = gate.ordinal
        f.gates[gate.ordinal] = Outcome.UNKNOWN
        f.number = null
        return true
    }
    private fun finish(f: Frame, gate: Gate, outcome: Outcome) {
        if (f.pending != gate) { f.ambiguousGates = true; return }
        f.gates[gate.ordinal] = outcome; f.pending = null
        f.number = null; f.idSource = null; f.importanceSource = null
    }
    private fun outcome(value: Boolean) = if (value) Outcome.PASSED else Outcome.FAILED
    private fun forFilter(filter: Any?) = active.get()?.takeIf { it.kind != null && it.filter === filter && it.ticket == null }
    private fun forNotification(notification: Any?) = active.get()?.takeIf { it.kind != null && it.notification === notification && it.ticket == null }
    fun context(notification: Any?, context: Any?, value: Boolean?) {
        val f = forNotification(notification) ?: return
        if (context == null || f.context !== context || !start(f, Gate.CONTEXT)) return
        finish(f, Gate.CONTEXT, value?.let(::outcome) ?: Outcome.UNKNOWN)
    }
    /** Getter return operands are used only while the exact d0 invocation is active. */
    fun config(filter: Any?, gate: Gate, value: Any?) {
        val f = forFilter(filter) ?: return
        // d0 reads getPriority even after a false aggregate, but never reads S() then.
        if (gate == Gate.PRIORITY && (f.eventType == false || f.gates.any { it == Outcome.FAILED } ||
                Criterion.entries.any { it != Criterion.APP_LIST && it != Criterion.UNCLASSIFIED && f.counts[it.ordinal][1] > 0 })) return
        if (gate == Gate.ID && f.pending == gate && f.idReads in 1..2) {
            f.idReads++
            if (value !is String) { f.ambiguousGates = true; return }
            if (f.idReads == 2) f.idSource = value
            return
        }
        if (!start(f, gate)) return
        when (gate) {
            Gate.ID -> {
                f.idReads = 1
                if (value == null) finish(f, gate, Outcome.NOT_REQUIRED)
                else if (value !is String) finish(f, gate, Outcome.UNKNOWN)
            }
            Gate.PRIORITY -> if (value == null) finish(f, gate, Outcome.NOT_REQUIRED)
                else if (value is Int) f.number = value else finish(f, gate, Outcome.UNKNOWN)
            Gate.IMPORTANCE, Gate.APP_LIST -> {
                if (gate == Gate.APP_LIST && value == null) { finish(f, gate, Outcome.NOT_REQUIRED); return }
                val list = value as? ArrayList<*>
                if (list == null || list.javaClass != ArrayList::class.java || list.size > 64) {
                    finish(f, gate, Outcome.UNKNOWN); return
                }
                if (list.isEmpty()) { finish(f, gate, Outcome.NOT_REQUIRED); return }
                if (gate == Gate.IMPORTANCE) {
                    val values = list.map { it as? Int ?: run { finish(f, gate, Outcome.UNKNOWN); return } }
                    f.importance = list; f.importanceValues = values
                } else {
                    f.apps = list; f.listSize = list.size; f.appWitness = list.toList()
                }
            }
            Gate.MEDIA, Gate.IGNORE_GROUP, Gate.GROUP, Gate.REPLY -> when (value) {
                false -> finish(f, gate, Outcome.NOT_REQUIRED)
                true -> Unit
                else -> finish(f, gate, Outcome.UNKNOWN)
            }
            else -> finish(f, gate, Outcome.UNKNOWN)
        }
    }
    fun nativeValue(notification: Any?, getter: String, value: Any?) {
        val f = forNotification(notification) ?: return
        val gate = f.pending ?: return
        when (getter) {
            "M" -> if (gate == Gate.ID && f.idReads == 1 && value is Int && f.number == null) f.number = value
            "S" -> if (gate == Gate.PRIORITY && value is Int && f.number != null) finish(f, gate, outcome(value == f.number))
            "t" -> if (gate == Gate.MEDIA && value is Boolean) finish(f, gate, outcome(value))
            "a0" -> if (gate in setOf(Gate.IGNORE_GROUP, Gate.GROUP) && value is Boolean) finish(f, gate, outcome(if (gate == Gate.IGNORE_GROUP) !value else value))
            "W" -> if (gate == Gate.REPLY) finish(f, gate, outcome(value != null))
            "getChannelImportance" -> if (gate == Gate.IMPORTANCE && !f.importanceSourceSeen && (value == null || value is String)) {
                f.importanceSourceSeen = true; f.importanceSource = value as? String
            }
        }
    }
    /** Observe the actual native integer-conversion return, never call the converter again. */
    fun parsed(source: Any?, fallback: Any?, value: Any?) {
        val f = active.get()?.takeIf { it.kind != null && it.ticket == null } ?: return
        when (f.pending) {
            Gate.ID -> if (f.idReads == 3 && f.idSource != null && source === f.idSource && fallback is Int && value is Int && f.number != null)
                finish(f, Gate.ID, outcome(value == f.number))
            Gate.IMPORTANCE -> if (f.importanceSourceSeen && source === f.importanceSource && fallback == null && (value == null || value is Int)) {
                val values = f.importanceValues ?: return
                val unchanged = f.importance?.let { it.javaClass == ArrayList::class.java && it.size == values.size && it.indices.all { i -> it[i] is Int && it[i] == values[i] } } == true
                finish(f, Gate.IMPORTANCE, if (unchanged) outcome(value is Int && value in values) else Outcome.UNKNOWN)
            }
            else -> Unit
        }
    }
    fun replyApi(requiredApi: Any?, value: Boolean?) {
        val f = active.get()?.takeIf { it.kind != null && it.pending == Gate.REPLY && it.ticket == null } ?: return
        // The exact d0 branch checks API 21 before calling W. A false native return rejects.
        if (requiredApi == 21 && value == false) finish(f, Gate.REPLY, Outcome.FAILED)
    }
    fun mark(filter: Any?, criterion: Criterion) {
        val f = active.get() ?: return
        if (f.kind != null && f.filter === filter && f.ticket == null) {
            if (f.pending == Gate.APP_LIST) { f.pending = null; f.ambiguousGates = true }
            if (f.gates.any { it == Outcome.FAILED } || f.eventType == false || f.marker != null ||
                Criterion.entries.any { it != Criterion.APP_LIST && it != Criterion.UNCLASSIFIED && f.counts[it.ordinal][1] > 0 }) f.ambiguousGates = true
            f.marker = criterion
        }
    }
    fun beginComparison(notification: Any?): Ticket? {
        val f = active.get() ?: return null
        if (f.kind == null || f.notification !== notification || f.ticket != null) return null
        val criterion = f.marker ?: if (f.pending == Gate.APP_LIST && f.apps != null) Criterion.APP_LIST else Criterion.UNCLASSIFIED
        f.marker = null
        return Ticket(f, criterion).also { f.ticket = it }
    }
    fun finishComparison(ticket: Ticket, result: Boolean?) {
        val f = ticket.frame
        if (active.get() !== f || f.ticket !== ticket) return
        f.ticket = null
        if (result == null) { f.truncated = true; return }
        if (f.seen >= 64) { f.truncated = true; return }
        f.seen++
        f.counts[ticket.criterion.ordinal][if (result) 0 else 1]++
        if (ticket.criterion == Criterion.APP_LIST) {
            f.listSeen++
            val witness = f.appWitness
            val unchanged = witness != null && f.apps?.let { list ->
                list.size == f.listSize && witness.size == list.size && list.indices.all { list[it] === witness[it] }
            } == true
            if (!unchanged || f.listSeen > f.listSize) finish(f, Gate.APP_LIST, Outcome.UNKNOWN)
            else if (result) finish(f, Gate.APP_LIST, Outcome.PASSED)
            else if (f.listSeen == f.listSize) finish(f, Gate.APP_LIST, Outcome.FAILED)
        }
    }
    fun leave(frame: Frame, result: Boolean?): Result? {
        // Unexpected hook ordering must not leave a stale capture active.
        if (active.get() !== frame) { active.remove(); return null }
        if (frame.previous == null) active.remove() else active.set(frame.previous)
        val kind = frame.kind ?: return null
        if (result == null || frame.ticket != null) return null
        return Result(kind, result, Criterion.entries.mapNotNull { criterion ->
            val count = frame.counts[criterion.ordinal]
            if (count.sum() == 0) null else Count(criterion, count[0], count[1])
        }, frame.truncated, frame.eventType, frame.ambiguousEventType,
            Gate.entries.mapNotNull { gate -> frame.gates[gate.ordinal]?.let { GateResult(gate, it) } }, frame.ambiguousGates)
    }
}

/** Bounded route metadata from the original serializer. Output map identity is a transient
 * witness, not a captured payload. No array elements, JSON strings or custom names retained. */
internal class AnQueryTrace {
    enum class InternalBuilder { FIRST, SECOND }
    enum class Route(val variable: String, val description: String) {
        INTERNAL_ACTIONS("aninternalactions", "Native internal-action array"),
        TEXTS("antexts", "Native compact text array"), BIG_TEXTS("antextsbig", "Native expanded text array"),
        IMAGES("animages", "Native compact image array"), BIG_IMAGES("animagesbig", "Native expanded image array"),
        JSON("anjson", "Native JSON encoder")
    }
    data class Observation(val route: Route, val successfulCalls: Int, val inputElements: Long?, val unavailable: Int,
                           val sourceMatchedCalls: Int = 0, val outputIdentityConfirmed: Boolean = false, val selectedSourceCalls: Int = 0, val customMappingCalls: Int = 0)
    data class Result(val routes: List<Observation>, val truncated: Boolean, val jsonSelectionBound: Boolean = false,
                      val internalActionListBound: Boolean = false, val internalBuildCalls: Int = 0, val customUnknownCalls: Int = 0)
    class Frame internal constructor(internal val parent: Frame?, internal val output: java.util.HashMap<*, *>?, internal val depth: Int,
                                     internal val query: Any?, internal val selection: AnQuerySelectionTrace.Consumption?) {
        internal val successful = IntArray(Route.entries.size)
        internal val unavailable = IntArray(Route.entries.size)
        internal val elements = LongArray(Route.entries.size)
        // Only transient exact object identities; never inspect array elements or JSON text.
        internal val sources = arrayOfNulls<Any>(Route.entries.size)
        internal val sourceMatches = IntArray(Route.entries.size)
        internal val selectedSources = BooleanArray(Route.entries.size)
        internal val selectedMatches = IntArray(Route.entries.size)
        internal val latestSources = arrayOfNulls<Any>(Route.entries.size)
        internal val customCalls = IntArray(Route.entries.size)
        internal var customUnknown = 0
        internal var internalList: Any? = null
        internal var internalAmbiguous = false
        internal var internalBuildCalls = 0
        internal var internalListCalls = 0
        internal var internalBound = false
        internal var jsonSelectionBound = false
        internal var jsonResult: String? = null
        internal var jsonAmbiguous = false
        internal var calls = 0
        internal var truncated = false
    }
    private val active = ThreadLocal<Frame>()
    fun enter(output: Any?, exact: Boolean, query: Any? = null, selection: AnQuerySelectionTrace.Consumption? = null): Frame {
        val parent = active.get(); val depth = (parent?.depth ?: 0) + 1
        val map = if (exact && depth <= 8 && output?.javaClass == java.util.HashMap::class.java) output as java.util.HashMap<*, *> else null
        return Frame(parent, map, depth, query.takeIf { map != null }, selection.takeIf { map != null }).also { active.set(it) }
    }
    private fun record(f: Frame, route: Route, available: Boolean, elements: Int? = null) {
        if (f.calls >= 64) { f.truncated = true; return }
        f.calls++
        val index = route.ordinal
        if (available) { f.successful[index]++; if (elements != null) f.elements[index] += elements.toLong() }
        else f.unavailable[index]++
    }
    fun source(route: Route, value: Any?, receiver: Any? = null) {
        val f = active.get() ?: return
        if (f.output == null || route == Route.JSON || route == Route.INTERNAL_ACTIONS) return
        val i = route.ordinal
        f.sources[i] = value.takeIf { it?.javaClass == Array<String>::class.java }
        f.latestSources[i] = f.sources[i]
        f.selectedSources[i] = receiver != null && f.selection?.members?.any { it === receiver } == true
    }
    fun array(output: Any?, name: Any?, input: Any?, returned: Boolean) {
        val f = active.get() ?: return
        if (f.output == null || f.output !== output || name !is String || name.length > 32) return
        val route = Route.entries.firstOrNull { it != Route.JSON && it.variable == name } ?: return
        val size = if (input?.javaClass == Array<String>::class.java) (input as Array<*>).size else null
        if (f.calls < 64 && returned && size != null && f.sources[route.ordinal] === input) {
            f.sourceMatches[route.ordinal]++
            if (f.selectedSources[route.ordinal]) f.selectedMatches[route.ordinal]++
        }
        f.sources[route.ordinal] = null
        record(f, route, returned && size != null, size)
    }
    fun internalBuild(receiver: Any?, list: Any?, callback: InternalBuilder?, returned: Boolean) {
        val f = active.get() ?: return
        if (f.output == null || f.query == null || receiver !== f.query) return
        if (callback?.ordinal != f.internalBuildCalls || f.internalBuildCalls >= 2 || f.internalListCalls != 0 ||
            !returned || list?.javaClass != ArrayList::class.java || f.internalList != null && f.internalList !== list) f.internalAmbiguous = true
        else { f.internalBuildCalls++; f.internalList = list }
    }
    fun internalList(output: Any?, name: Any?, list: Any?, returned: Boolean) {
        val f = active.get() ?: return
        if (f.output == null || f.output !== output || name != Route.INTERNAL_ACTIONS.variable) return
        if (f.internalListCalls < 2) f.internalListCalls++
        f.internalBound = f.internalListCalls == 1 && !f.internalAmbiguous && f.internalBuildCalls == 2 && returned && f.internalList != null && f.internalList === list
    }
    fun custom(receiver: Any?, output: Any?, names: Any?, array: Any?, returned: Boolean) {
        val f = active.get() ?: return
        if (f.output == null || f.output !== output || f.query == null || f.query !== receiver) return
        if (f.calls >= 64) { f.truncated = true; return }
        f.calls++
        val candidates = Route.entries.filter { it != Route.JSON && it != Route.INTERNAL_ACTIONS && array != null && f.latestSources[it.ordinal] === array }
        if (returned && names?.javaClass == ArrayList::class.java && candidates.size == 1) f.customCalls[candidates.single().ordinal]++
        else f.customUnknown++
        for (r in candidates) f.latestSources[r.ordinal] = null
    }
    fun json(prefix: Any?, returnedString: Boolean, resultIdentity: String? = null, source: Any? = null) {
        val f = active.get() ?: return
        if (f.output != null && prefix is String && prefix == "an") {
            if (f.calls >= 64 || f.successful[Route.JSON.ordinal] != 0 || f.unavailable[Route.JSON.ordinal] != 0) f.jsonAmbiguous = true
            f.jsonResult = resultIdentity.takeIf { returnedString && !f.jsonAmbiguous }
            f.jsonSelectionBound = returnedString && !f.jsonAmbiguous && source != null && f.selection?.stored === source
            record(f, Route.JSON, returnedString)
        }
    }
    fun leave(frame: Frame, completed: Boolean): Result? {
        if (active.get() !== frame) { active.remove(); return null }
        if (frame.parent == null) active.remove() else active.set(frame.parent)
        if (!completed || frame.output == null) return null
        return Result(Route.entries.mapNotNull { route ->
            val i = route.ordinal
            if (frame.successful[i] + frame.unavailable[i] + frame.customCalls[i] == 0) null else Observation(route, frame.successful[i],
                frame.elements[i].takeIf { route != Route.JSON }, frame.unavailable[i], frame.sourceMatches[i],
                route == Route.JSON && !frame.truncated && !frame.jsonAmbiguous && frame.jsonResult != null && frame.output["anjson"] === frame.jsonResult,
                frame.selectedMatches[i], frame.customCalls[i])
        }, frame.truncated, !frame.truncated && frame.jsonSelectionBound && frame.jsonResult != null && frame.output["anjson"] === frame.jsonResult,
            !frame.truncated && !frame.internalAmbiguous && frame.internalBound && frame.successful[Route.INTERNAL_ACTIONS.ordinal] == 1, frame.internalBuildCalls, frame.customUnknown)
    }
}


/** Same-stack correlation, without retaining action IDs, reply text, or notification identities.
 * The native wrapper's result must be the same object returned by the proven helper. A
 * nested invocation shadows its parent. These observations do not prove PendingIntent
 * delivery or downstream completion. */
internal class AnActionTrace {
    enum class Route { REGISTRY, REPLY_HELPER }
    enum class Evidence { NOT_OBSERVED, RETURNED_SAME_RESULT, DIFFERENT_RESULT, EXCEPTION_OR_UNAVAILABLE, AMBIGUOUS }
    enum class Dispatch { NOT_OBSERVED, RETURNED, THREW, AMBIGUOUS, UNAVAILABLE }
    enum class Identity { UNKNOWN, SAME, DIFFERENT, AMBIGUOUS }
    enum class OriginSlot { BUTTON_1, BUTTON_2, BUTTON_3, BUTTON_4, BUTTON_5, CONTENT, DISMISS, REPLY, DIRECT_REPLY }
    data class Origin(val slot: OriginSlot?, val evidence: Identity)
    private class OriginEntry(val action: java.lang.ref.WeakReference<Any>, val source: java.lang.ref.WeakReference<Any>,
                              val slot: OriginSlot, val at: Long, var ambiguous: Boolean = false)
    private val origins = ArrayList<OriginEntry>()
    @Synchronized fun origin(action: Any?, source: Any?, slot: OriginSlot, now: Long) {
        if (action == null || source == null || now < 0) return
        origins.removeAll { it.action.get() == null || now < it.at || now - it.at > 600_000 }
        val previous = origins.firstOrNull { it.action.get() === action }
        if (previous != null) {
            if (previous.source.get() !== source || previous.slot != slot) previous.ambiguous = true
            return
        }
        if (origins.size >= 128) origins.removeAt(0)
        origins.add(OriginEntry(java.lang.ref.WeakReference(action),java.lang.ref.WeakReference(source),slot,now))
    }
    @Synchronized private fun lookupOrigin(action: Any?, now: Long): Origin {
        origins.removeAll { it.action.get() == null || now < it.at || now - it.at > 600_000 }
        val entry = origins.firstOrNull { it.action.get() === action } ?: return Origin(null, Identity.UNKNOWN)
        return if (entry.ambiguous) Origin(null,Identity.AMBIGUOUS) else if (entry.source.get() == null) Origin(null,Identity.UNKNOWN) else Origin(entry.slot,Identity.SAME)
    }
    data class Result(val boundary: AnHealth.ActionBoundary, val outcome: AnHealth.ActionOutcome,
                      val registry: Evidence, val reply: Evidence, val identifier: Identity = Identity.UNKNOWN,
                      val selectedAction: Evidence = Evidence.NOT_OBSERVED, val dispatch: Dispatch = Dispatch.NOT_OBSERVED,
                      val remoteInput: Identity = Identity.UNKNOWN, val directReply: Identity = Identity.UNKNOWN,
                      val registeredIdentifier: Identity = Identity.UNKNOWN, val origin: Origin = Origin(null,Identity.UNKNOWN),
                      val dispatchBound: Boolean = false)
    class Frame internal constructor(internal val parent: Frame?, internal val boundary: AnHealth.ActionBoundary?, internal val depth: Int,
                                     internal val identifier: String?, internal val notification: Any?) {
        internal val seen = IntArray(Route.entries.size)
        internal val open = BooleanArray(Route.entries.size)
        internal val results = arrayOfNulls<Any>(Route.entries.size)
        internal var idEvidence = Identity.UNKNOWN
        internal var matchedRegistryObject: Any? = null
        internal var matchedRegistryAmbiguous = false
        internal var registeredIdentifier = Identity.UNKNOWN
        internal var origin = Origin(null,Identity.UNKNOWN)
        internal var selectedCalls = 0
        internal var selectedReceiver: Any? = null
        internal var selectedResult: Any? = null
        internal var selectedOpen = false
        internal var directInputs = 0
        internal var directInput: Any? = null
        internal var directEvidence = Identity.UNKNOWN
        internal var replyInput: Any? = null
        internal var pending: Any? = null
        internal var pendingCalls = 0
        internal var actionSendOpen = false
        internal var actionSendCalls = 0
        internal var sendDepth = 0
        internal var sends = 0
        internal var dispatch = Dispatch.NOT_OBSERVED
        internal var preparedIntent: Any? = null
        internal var preparedAmbiguous = false
        internal var remoteInput = Identity.UNKNOWN
    }
    class Ticket internal constructor(internal val frame: Frame, internal val route: Route)
    class SendTicket internal constructor(internal val frame: Frame, internal val outer: Boolean)
    private val active = ThreadLocal<Frame>()
    fun enter(boundary: AnHealth.ActionBoundary?, identifier: Any? = null, notification: Any? = null, directOrigin: Boolean = false): Frame {
        val parent = active.get(); val depth = (parent?.depth ?: 0) + 1
        return Frame(parent, boundary.takeIf { depth <= 8 }, depth, (identifier as? String)?.takeIf { depth <= 8 && it.length <= 1024 }, notification.takeIf { depth <= 8 }).also {
            if (boundary == AnHealth.ActionBoundary.DIRECT_REPLY && directOrigin && depth <= 8) it.origin = Origin(OriginSlot.DIRECT_REPLY,Identity.SAME)
            active.set(it)
        }
    }
    private fun same(a: Any?, b: Any?): Identity = if (a == null || b == null) Identity.UNKNOWN else if (a === b) Identity.SAME else Identity.DIFFERENT
    fun begin(route: Route, identity: Any? = null): Ticket? {
        val f = active.get() ?: return null
        val kind = f.boundary ?: return null
        if (route == Route.REGISTRY && kind == AnHealth.ActionBoundary.DIRECT_REPLY ||
            route == Route.REPLY_HELPER && kind == AnHealth.ActionBoundary.ACTION) return null
        val i = route.ordinal
        if (f.seen[i] < 2) f.seen[i]++
        if (f.seen[i] != 1) { f.open[i] = false; return null }
        f.open[i] = true
        if (route == Route.REGISTRY) f.idEvidence = if (f.identifier == null || identity !is String) Identity.UNKNOWN
            else if (f.identifier == identity) Identity.SAME else Identity.DIFFERENT
        else {
            f.replyInput = identity
            if (kind == AnHealth.ActionBoundary.DIRECT_REPLY) f.directEvidence = if (f.directInputs > 1) Identity.AMBIGUOUS else same(f.directInput, identity)
        }
        return Ticket(f,route)
    }
    fun finish(ticket: Ticket, result: Any?) {
        val f = ticket.frame; val i = ticket.route.ordinal
        if (active.get() !== f || f.seen[i] != 1 || !f.open[i]) return
        f.open[i] = false
        f.results[i] = result
    }
    fun directInput(receiver: Any?, input: Any?) {
        val f = active.get() ?: return
        if (f.boundary != AnHealth.ActionBoundary.DIRECT_REPLY || f.notification == null || f.notification !== receiver || f.seen[Route.REPLY_HELPER.ordinal] != 0) return
        if (f.directInputs < 2) f.directInputs++
        f.directInput = input.takeIf { f.directInputs == 1 }
    }
    fun registeredIdentity(receiver: Any?, id: Any?) {
        val f = active.get() ?: return
        if (!f.open[Route.REGISTRY.ordinal] || f.selectedCalls != 0 || f.identifier == null || id !is String || id.length > 1024 || receiver == null || f.identifier != id) return
        if (f.matchedRegistryObject != null && f.matchedRegistryObject !== receiver) f.matchedRegistryAmbiguous = true
        f.matchedRegistryObject = receiver
    }
    fun selected(receiver: Any?, reply: Boolean, now: Long = 0): Frame? {
        val f = active.get() ?: return null
        if (!f.open[Route.REGISTRY.ordinal] || receiver == null || f.boundary != (if (reply) AnHealth.ActionBoundary.NAMED_REPLY else AnHealth.ActionBoundary.ACTION)) return null
        if (f.selectedCalls < 2) f.selectedCalls++
        if (f.selectedCalls != 1) { f.selectedOpen = false; return null }
        f.selectedReceiver = receiver; f.selectedOpen = true
        f.registeredIdentifier = if (f.matchedRegistryAmbiguous) Identity.AMBIGUOUS else same(f.matchedRegistryObject,receiver)
        f.origin = lookupOrigin(receiver,now)
        return f
    }
    fun selectedDone(f: Frame, result: Any?) {
        if (active.get() !== f || !f.selectedOpen || f.selectedCalls != 1) return
        f.selectedOpen = false; f.selectedResult = result
    }
    fun pending(receiver: Any?, token: Any?, reply: Boolean) {
        val f = active.get() ?: return
        val bound = if (reply) f.open[Route.REPLY_HELPER.ordinal] && f.replyInput != null && f.replyInput === receiver
            else f.boundary == AnHealth.ActionBoundary.ACTION && f.selectedOpen && f.selectedReceiver === receiver
        if (!bound) return
        if (f.pendingCalls < 2) f.pendingCalls++
        f.pending = token.takeIf { f.pendingCalls == 1 }
    }
    fun actionSend(token: Any?): Frame? {
        val f = active.get() ?: return null
        if (f.boundary != AnHealth.ActionBoundary.ACTION || !f.selectedOpen || f.pending == null || f.pending !== token) return null
        if (f.actionSendCalls < 2) f.actionSendCalls++
        f.actionSendOpen = f.actionSendCalls == 1
        return f.takeIf { it.actionSendOpen }
    }
    fun actionSendDone(frame: Frame) { if (active.get() === frame) frame.actionSendOpen = false }
    fun prepared(intent: Any?, returned: Boolean) {
        val f = active.get() ?: return
        if (!f.open[Route.REPLY_HELPER.ordinal]) return
        if (!returned || intent == null || f.preparedIntent != null && f.preparedIntent !== intent) f.preparedAmbiguous = true
        else f.preparedIntent = intent
    }
    fun send(token: Any?, fillIn: Any?): SendTicket? {
        val f = active.get() ?: return null
        if (f.pending == null || f.pending !== token || !(f.actionSendOpen || f.open[Route.REPLY_HELPER.ordinal])) return null
        val outer = f.sendDepth == 0
        f.sendDepth++
        if (outer) {
            if (f.sends < 2) f.sends++
            if (f.open[Route.REPLY_HELPER.ordinal]) f.remoteInput = if (f.preparedAmbiguous) Identity.AMBIGUOUS else same(f.preparedIntent, fillIn)
        }
        return SendTicket(f, outer)
    }
    fun sent(ticket: SendTicket, returned: Boolean) {
        val f = ticket.frame
        if (active.get() !== f || f.sendDepth <= 0) return
        f.sendDepth--
        if (ticket.outer) f.dispatch = if (returned) Dispatch.RETURNED else Dispatch.THREW
    }
    fun leave(frame: Frame, outcome: AnHealth.ActionOutcome, result: Any?): Result? {
        if (active.get() !== frame) { active.remove(); return null }
        if (frame.parent == null) active.remove() else active.set(frame.parent)
        val boundary = frame.boundary ?: return null
        fun evidence(route: Route): Evidence {
            val i = route.ordinal
            return when {
                frame.seen[i] == 0 -> Evidence.NOT_OBSERVED
                frame.seen[i] != 1 -> Evidence.AMBIGUOUS
                frame.open[i] || frame.results[i] == null || result == null -> Evidence.EXCEPTION_OR_UNAVAILABLE
                frame.results[i] === result -> Evidence.RETURNED_SAME_RESULT
                else -> Evidence.DIFFERENT_RESULT
            }
        }
        val selected = when {
            frame.selectedCalls == 0 -> Evidence.NOT_OBSERVED
            frame.selectedCalls != 1 -> Evidence.AMBIGUOUS
            frame.selectedOpen || frame.selectedResult == null || result == null -> Evidence.EXCEPTION_OR_UNAVAILABLE
            frame.selectedResult === result -> Evidence.RETURNED_SAME_RESULT
            else -> Evidence.DIFFERENT_RESULT
        }
        val ambiguous = frame.pendingCalls > 1 || frame.sends > 1 || frame.actionSendCalls > 1 || frame.selectedCalls > 1 || frame.seen.any { it > 1 }
        val dispatch = when {
            ambiguous -> Dispatch.AMBIGUOUS
            frame.sendDepth != 0 || frame.actionSendOpen -> Dispatch.UNAVAILABLE
            else -> frame.dispatch
        }
        val registry = evidence(Route.REGISTRY); val reply = evidence(Route.REPLY_HELPER)
        val namedBound = frame.idEvidence == Identity.SAME && frame.registeredIdentifier == Identity.SAME && selected == Evidence.RETURNED_SAME_RESULT && registry == Evidence.RETURNED_SAME_RESULT
        val chain = when (boundary) {
            AnHealth.ActionBoundary.ACTION -> namedBound
            AnHealth.ActionBoundary.NAMED_REPLY -> namedBound && reply == Evidence.RETURNED_SAME_RESULT
            AnHealth.ActionBoundary.DIRECT_REPLY -> frame.directEvidence == Identity.SAME && reply == Evidence.RETURNED_SAME_RESULT
        }
        return Result(boundary,outcome,registry,reply,
            if (frame.seen[Route.REGISTRY.ordinal] > 1) Identity.AMBIGUOUS else frame.idEvidence, selected, dispatch,
            if (ambiguous) Identity.AMBIGUOUS else frame.remoteInput, frame.directEvidence,
            frame.registeredIdentifier, frame.origin, !ambiguous && chain && dispatch in setOf(Dispatch.RETURNED, Dispatch.THREW))
    }
}

/** One-use selection witness. The original objects are weakly held between fire and fill;
 * identity, order and count must still agree. No notification contents or keys are read. */
internal class AnQuerySelectionTrace {
    enum class Criterion { APP_LIST, APP_NAME, PACKAGE, TITLE, TEXT, INDEXED_TEXT, REPLY, MEDIA, GROUP_CONTEXT }
    data class Result(val candidates: Int?, val selected: Int?, val excluded: Int?,
                      val filtering: Boolean?, val criteria: List<Criterion>, val groupRejected: Int?,
                      val boundToOutput: Boolean, val complete: Boolean)
    class Frame internal constructor(internal val parent: Frame?, internal val query: Any?, internal val depth: Int) {
        internal var calls = 0
        internal var selection: Selection? = null
    }
    class Selection internal constructor(internal val frame: Frame, internal val receiver: Any,
                                         internal val filtering: Boolean?, internal val criteria: List<Criterion>) {
        internal var copies = 0
        internal var input: List<Any>? = null
        internal var inputCount: Int? = null
        internal var output: Any? = null
        internal var outputCount: Int? = null
        internal var outputMembers: List<Any>? = null
        internal val groupFailures = java.util.IdentityHashMap<Any, Boolean>()
        internal var groupIncomplete = false
        internal var finished = false
    }
    private class Witness(val query: java.lang.ref.WeakReference<Any>, val output: java.lang.ref.WeakReference<Any>,
                          val members: List<java.lang.ref.WeakReference<Any>>?, val result: Result, val time: Long)
    private class Slot(val query: java.lang.ref.WeakReference<Any>, var active: Int = 0, var ambiguous: Boolean = false,
                       var witness: Witness? = null, var generation: Long = 0)
    private val stack = ThreadLocal<Frame>()
    private val slots = ArrayList<Slot>()
    private fun clean() { slots.removeAll { it.query.get() == null } }
    @Synchronized private fun start(query: Any): Boolean {
        clean()
        val slot = slots.firstOrNull { it.query.get() === query } ?: run {
            if (slots.size >= 16) {
                val i = slots.indexOfFirst { it.active == 0 }
                if (i < 0) return false
                slots.removeAt(i)
            }
            Slot(java.lang.ref.WeakReference(query)).also { slots.add(it) }
        }
        slot.witness = null
        slot.generation++
        if (slot.active != 0) slot.ambiguous = true
        slot.active++
        return true
    }
    fun enter(query: Any?): Frame {
        val parent = stack.get(); val depth = (parent?.depth ?: 0) + 1
        return Frame(parent, query?.takeIf { depth <= 8 && start(it) }, depth).also { stack.set(it) }
    }
    fun begin(receiver: Any?, query: Any?, filtering: Boolean?, criteria: List<Criterion>): Selection? {
        val frame = stack.get() ?: return null
        if (frame.query == null || frame.query !== query || receiver == null) return null
        if (frame.calls < 2) frame.calls++
        if (frame.calls != 1) return null
        return Selection(frame, receiver, filtering, criteria.distinct()).also { frame.selection = it }
    }
    // Only the exact reviewed native ArrayList subclass may reach these functions.
    private fun members(list: List<*>?, exactMember: (Any) -> Boolean): List<Any>? {
        if (list == null || list.size > 64) return null
        val n = list.size
        val result = ArrayList<Any>(n)
        val unique = java.util.IdentityHashMap<Any, Boolean>()
        for (i in 0 until n) {
            val item = list[i] ?: return null
            if (!exactMember(item) || unique.put(item, true) != null) return null
            result.add(item)
        }
        return result.takeIf { list.size == n }
    }
    fun copied(receiver: Any?, list: List<*>?, exactMember: (Any) -> Boolean) {
        val selection = stack.get()?.selection ?: return
        if (selection.finished || selection.receiver !== receiver) return
        if (selection.copies < 2) selection.copies++
        if (selection.copies != 1) { selection.input = null; selection.inputCount = null; return }
        selection.inputCount = list?.size
        selection.input = members(list, exactMember)
    }
    fun groupGate(query: Any?, candidate: Any?, result: Boolean?) {
        val f = stack.get() ?: return
        val s = f.selection ?: return
        if (s.finished || f.query !== query || candidate == null) return
        if (result == null || s.groupFailures.size >= 64) { s.groupIncomplete = true; return }
        if (result == false) s.groupFailures[candidate] = true
    }
    fun finish(s: Selection, output: List<*>?, exactMember: (Any) -> Boolean) {
        if (stack.get() !== s.frame || s.finished) return
        s.finished = true
        s.output = output
        s.outputCount = output?.size
        s.outputMembers = members(output, exactMember)
    }
    private fun same(a: List<Any>?, b: List<Any>?): Boolean = a != null && b != null &&
        a.size == b.size && a.indices.all { a[it] === b[it] }
    @Synchronized private fun finishSlot(query: Any, witness: Witness?) {
        val slot = slots.firstOrNull { it.query.get() === query } ?: return
        slot.active--
        if (slot.active == 0) {
            slot.witness = witness.takeUnless { slot.ambiguous }
            slot.ambiguous = false
        } else slot.witness = null
    }
    fun leave(frame: Frame, stored: List<*>?, completed: Boolean, now: Long, exactMember: (Any) -> Boolean) {
        if (stack.get() !== frame) {
            stack.remove(); frame.query?.let { finishSlot(it, null) }; return
        }
        if (frame.parent == null) stack.remove() else stack.set(frame.parent)
        val query = frame.query ?: return
        var witness: Witness? = null
        try {
            val s = frame.selection
            if (completed && frame.calls == 1 && s?.finished == true && stored != null && s.output === stored) {
                val input = s.input
                val output = s.outputMembers
                val complete = s.copies == 1 && input != null && output != null && same(output, members(stored, exactMember)) &&
                    output.all { item -> input.any { it === item } } && (s.filtering != false || same(input, output))
                val excluded = if (complete) input!!.size - output!!.size else null
                val groupRejected = if (complete && !s.groupIncomplete && s.groupFailures.isNotEmpty() &&
                    s.groupFailures.keys.all { item -> input!!.any { it === item } && output!!.none { it === item } }) s.groupFailures.size else null
                val result = Result(s.inputCount, s.outputCount, excluded, s.filtering, s.criteria, groupRejected, false, complete)
                witness = Witness(java.lang.ref.WeakReference(query), java.lang.ref.WeakReference(stored),
                    output?.map { java.lang.ref.WeakReference(it) }, result, now)
            }
        } finally { finishSlot(query, witness) }
    }
    class Consumption internal constructor(internal val stored: List<*>, internal val members: List<Any>, internal val result: Result, internal val query: Any, internal val generation: Long)
    /** Consume once, including on failure. Stale or modified lists must not be attributed. */
    @Synchronized fun consume(query: Any?, stored: List<*>?, now: Long, exactMember: (Any) -> Boolean): Consumption? {
        clean()
        val slot = slots.firstOrNull { it.query.get() === query } ?: return null
        val witness = slot.witness.also { slot.witness = null } ?: return null
        if (slot.active != 0 || now < witness.time || now - witness.time > 30_000 || stored == null || witness.output.get() !== stored) return null
        val old = witness.members?.map { it.get() ?: return null }
        if (!same(old, members(stored, exactMember))) return null
        return Consumption(stored, old ?: return null, witness.result, query ?: return null, slot.generation)
    }
    @Synchronized fun confirm(ticket: Consumption?, after: List<*>?, completed: Boolean, exactMember: (Any) -> Boolean): Result? =
        ticket?.result?.copy(boundToOutput = true)?.takeIf { completed && slots.any { it.query.get() === ticket.query && it.active == 0 && it.generation == ticket.generation } && ticket.stored === after && same(ticket.members, members(after, exactMember)) }
}
