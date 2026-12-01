package io.github.mikeyphw.autonexus.autonotification

/** Fixed method/annotation roster of the attested AutoNotification 4.3.14 APK.
 * Android paths are code-reviewed source families, not claims that a fallback branch ran.
 * The dynamic witness is the selected wrapper, its exact Android source object, and the
 * native getter result through its actual serialization/assignment boundary. */
internal object AnQueryFields {
    data class Spec(val getter: String, val variable: String, val androidSource: String, val multiple: Boolean = false, val json: Boolean = false)
    val specs = listOf(
        Spec("getAppName", "anapp", "PackageManager application label (cached)", false, false),
        Spec("getCancelledOrCreated", "anstatus", "Native lifecycle state", false, false),
        Spec("getChannelId", "ancategoryid", "Notification.channelId", false, false),
        Spec("getChannelImportance", "ancategoryimportance", "NotificationChannel.importance", false, false),
        Spec("getChannelName", "ancategoryname", "NotificationChannel.name", false, false),
        Spec("getChannelSound", "ancategorysound", "NotificationChannel.sound", false, false),
        Spec("getExtraInfo", "anextrainfo", "Notification.extras: native extra-info key", false, false),
        Spec("getExtrasJson", "anextras", "Notification.extras: native filtered JSON container", false, true),
        Spec("getHasMediaSessionString", "anhasmediasession", "Native media-session detection", false, false),
        Spec("getNotificationBackgroundImage", "anbackgroundimage", "Notification.extras: android.backgroundImageUri", false, false),
        Spec("getNotificationButton1Action", "anbutton1action", "Notification.actions[0].actionIntent (native registry/cache)", false, false),
        Spec("getNotificationButton1Icon", "anbutton1icon", "Notification.actions[0].icon (derived/cache)", false, false),
        Spec("getNotificationButton1Text", "anbutton1text", "Notification.actions[0].title", false, false),
        Spec("getNotificationButton2Action", "anbutton2action", "Notification.actions[1].actionIntent (native registry/cache)", false, false),
        Spec("getNotificationButton2Icon", "anbutton2icon", "Notification.actions[1].icon (derived/cache)", false, false),
        Spec("getNotificationButton2Text", "anbutton2text", "Notification.actions[1].title", false, false),
        Spec("getNotificationButton3Action", "anbutton3action", "Notification.actions[2].actionIntent (native registry/cache)", false, false),
        Spec("getNotificationButton3Icon", "anbutton3icon", "Notification.actions[2].icon (derived/cache)", false, false),
        Spec("getNotificationButton3Text", "anbutton3text", "Notification.actions[2].title", false, false),
        Spec("getNotificationButton4Action", "anbutton4action", "Notification.actions[3].actionIntent (native registry/cache)", false, false),
        Spec("getNotificationButton4Icon", "anbutton4icon", "Notification.actions[3].icon (derived/cache)", false, false),
        Spec("getNotificationButton4Text", "anbutton4text", "Notification.actions[3].title", false, false),
        Spec("getNotificationButton5Action", "anbutton5action", "Notification.actions[4].actionIntent (native registry/cache)", false, false),
        Spec("getNotificationButton5Icon", "anbutton5icon", "Notification.actions[4].icon (derived/cache)", false, false),
        Spec("getNotificationButton5Text", "anbutton5text", "Notification.actions[4].title", false, false),
        Spec("getNotificationColor", "ancolor", "Notification.color", false, false),
        Spec("getNotificationContentAction", "antouchaction", "Notification.contentIntent / fullScreenIntent (native action registry/cache)", false, false),
        Spec("getNotificationConversation", "anconversation", "Native conversation extraction", false, false),
        Spec("getNotificationDismissAction", "andismissaction", "Notification.deleteIntent (native action registry/cache)", false, false),
        Spec("getNotificationGroup", "angroup", "StatusBarNotification.group (compatibility helper)", false, false),
        Spec("getNotificationINFO_TEXT", "aninfotext", "Notification.extras: android.infoText", false, false),
        Spec("getNotificationIcon", "anstatusbaricon", "Notification.icon (resource/derived/cache)", false, false),
        Spec("getNotificationIdString", "anid", "StatusBarNotification.id", false, false),
        Spec("getNotificationKey", "ankey", "StatusBarNotification.key", false, false),
        Spec("getNotificationLARGE_ICON", "anicon", "Notification.extras: android.largeIcon / expanded / small icon fallback (derived/cache)", false, false),
        Spec("getNotificationLARGE_ICON_BIG", "anbigicon", "Notification.extras: android.largeIcon.big (derived/cache)", false, false),
        Spec("getNotificationMediaButtonNames", "anmediabutton_names", "Native media-session actions (cached)", true, false),
        Spec("getNotificationMediaButtonsActions", "anmediabutton_actions", "Native media-session actions (cached)", true, false),
        Spec("getNotificationNumber", "annumber", "Notification.number", false, false),
        Spec("getNotificationPEOPLE", "anpeople", "Native people extraction", false, false),
        Spec("getNotificationPICTURE", "anpicture", "Notification.extras: android.picture (derived image/cache)", false, false),
        Spec("getNotificationPROGRESS", "anprogress", "Notification.extras: android.progress", false, false),
        Spec("getNotificationPROGRESS_INDETERMINATE", "anprogressindeterminate", "Notification.extras: android.progressIndeterminate", false, false),
        Spec("getNotificationPROGRESS_MAX", "anprogressmax", "Notification.extras: android.progressMax", false, false),
        Spec("getNotificationPackageName", "anpackage", "StatusBarNotification.packageName", false, false),
        Spec("getNotificationPriority", "anpriority", "Notification.priority", false, false),
        Spec("getNotificationReply", "anreplyaction", "RemoteInput reply action (native registry/cache)", false, false),
        Spec("getNotificationSHOW_CHRONOMETER", "anshowchronometer", "Notification.extras: android.showChronometer", false, false),
        Spec("getNotificationSHOW_WHEN", "anwhen", "Notification.extras: android.showWhen", false, false),
        Spec("getNotificationSMALL_ICON", "anstatusbaricon", "Notification.extras: android.icon (derived/cache)", false, false),
        Spec("getNotificationSUB_TEXT", "ansubtext", "Notification.extras: android.subText", false, false),
        Spec("getNotificationSUMMARY_TEXT", "ansummarytext", "Notification.extras: android.summaryText", false, false),
        Spec("getNotificationSortKey", "ansortkey", "Notification.sortKey", false, false),
        Spec("getNotificationSummary", "ansummary", "Notification.flags/group summary", false, false),
        Spec("getNotificationTEXT", "antext", "Notification.extras: android.text / android.textLines fallback (cached)", false, false),
        Spec("getNotificationTEXT_BIG", "antextbig", "Notification.extras: android.bigText / text fallback", false, false),
        Spec("getNotificationTEXT_LINES", "antextlines", "Notification.extras: android.textLines (cached)", true, false),
        Spec("getNotificationTITLE", "antitle", "Notification.extras: android.title", false, false),
        Spec("getNotificationTITLE_BIG", "antitlebig", "Notification.extras: android.title.big / android.title fallback", false, false),
        Spec("getNotificationTag", "antag", "StatusBarNotification.tag", false, false),
        Spec("getNotificationText", "antext", "Legacy RemoteViews text / ticker fallback (cached)", false, false),
        Spec("getNotificationTickerText", "anticker", "Notification.tickerText", false, false),
        Spec("getNotificationTitle", "antitle", "Legacy RemoteViews title (cached)", false, false),
        Spec("getNotificationWHEN", "anwhentime", "Notification.when", false, false),
        Spec("getReasonCancelledString", "ancancelreason", "Native cancellation reason", false, false),
        Spec("getReasonCancelledText", "ancancelreasontext", "Native cancellation reason (derived label)", false, false),
        Spec("getReplyChoices", "anreplychoices", "RemoteInput choices (native helper)", true, false),
        Spec("getUserId", "anuserid", "StatusBarNotification.userId", false, false),
        Spec("isPersistent", "anpersistent", "StatusBarNotification.isOngoing", false, false),
    )
    val byGetter = specs.associateBy { it.getter }
}

/** No extra notification reads, replay, value comparisons, arbitrary-name export or global
 * framework hooks. Raw references exist only on the exact Query fill stack, with hard caps.
 * Reports contain fixed APK labels, selection ordinals and counts, never object identities. */
internal class AnQueryFieldTrace {
    enum class Route { MAP, JSON, JSON_OBJECT }
    enum class State { CONFIRMED, UNKNOWN, AMBIGUOUS }
    data class Row(val getter: String, val variable: String, val androidSource: String, val notification: Int,
                   val route: String, val element: Int?, val state: State, val assignments: Int, val nested: AnNestedExtrasTrace.Result? = null, val branch: AnQueryBranchTrace.Branch = AnQueryBranchTrace.Branch.UNKNOWN)
    data class Result(val rows: List<Row>, val truncated: Boolean, val unattributedMapEntries: Int?, val selectionBound: Boolean)
    companion object { const val LIMIT = 512; const val MAX_ARRAY = 128 }
    class Frame internal constructor(internal val parent: Frame?, internal val output: HashMap<*, *>?,
        internal val selection: AnQuerySelectionTrace.Consumption?, internal val sources: List<Any?>, internal val depth: Int) {
        internal var scope: Scope? = null
        internal val reads = ArrayList<Read>()
        internal val claims = HashMap<String, MutableList<Claim>>()
        internal val arrays = HashMap<AnQueryTrace.Route, ArrayWitness>()
        internal var mapCalls = 0; internal var jsonCalls = 0
        internal var jsonValue: String? = null; internal var jsonValid = false
        internal var truncated = false; internal var invalid = false
        internal var operations = 0
        internal val builders = ArrayList<Builder>()
        internal var build: Builder? = null
        internal var internalInvalid = false
    }
    class Scope internal constructor(internal val frame: Frame, internal val parent: Scope?, internal val route: Route,
        internal val valid: Boolean, internal val member: Int = -1) {
        internal val reads = ArrayList<Read>(); internal var pending: Read? = null
        internal var jsonObject: Any? = null; internal var children = 0; internal var invalid = false
    }
    class Read internal constructor(internal val spec: AnQueryFields.Spec, internal val member: Int, internal val route: String,
        internal val element: Int? = null, internal var value: Any? = null) {
        internal var converted: Any? = null; internal var joins = 0
        internal var nested: AnNestedExtrasTrace.Result? = null
        internal var branch = AnQueryBranchTrace.Branch.UNKNOWN
        internal var elements: List<Any?>? = null
        internal var state = State.UNKNOWN; internal var assignments = 0
        internal var jsonObject: Any? = null; internal var jsonKey: String? = null; internal var jsonStored: Any? = null
    }
    class Ticket internal constructor(internal val scope: Scope, internal val spec: AnQueryFields.Spec, internal val member: Int,
        internal val source: Any, internal val receiver: Any, internal val descriptor: Any)
    class Claim(internal val read: Read, internal val value: Any?, internal val proven: Boolean)
    class ArrayWitness(internal val spec: AnQueryFields.Spec, internal val member: Int, internal val value: Array<*>, internal val elements: List<Any?>)
    class Builder(internal val frame: Frame, internal val kind: AnQueryTrace.InternalBuilder, internal val list: ArrayList<*>, internal val start: Int) {
        internal val values = ArrayList<Pair<Int, Any?>>()
        internal var next = 0; internal var invalid = false; internal var finished = false
    }
    private val frames = ThreadLocal<Frame>()
    fun abort() { frames.get()?.invalid = true }
    fun reading() = frames.get()?.scope?.let { it.valid && it.route != Route.JSON } == true
    fun enter(output: Any?, exact: Boolean, selection: AnQuerySelectionTrace.Consumption?, source: (Any) -> Any?): Frame {
        val parent = frames.get(); val depth = (parent?.depth ?: 0) + 1
        val selected = selection.takeIf { exact && depth <= 8 && it?.result?.complete == true && output?.javaClass == HashMap::class.java }
        val map = if (selected != null) output as HashMap<*, *> else null
        val identities = selected?.members?.map(source).orEmpty()
        return Frame(parent,map,selected,identities,depth).also { frames.set(it) }
    }
    private fun budget(f: Frame): Boolean {
        if (f.operations >= LIMIT || f.reads.size >= LIMIT) { f.truncated = true; return false }
        f.operations++; return true
    }
    private fun member(f: Frame, receiver: Any?, source: Any?): Int {
        val i = f.selection?.members?.indexOfFirst { it === receiver } ?: -1
        return i.takeIf { it >= 0 && source != null && f.sources.getOrNull(it) === source } ?: -1
    }
    fun begin(route: Route, prefix: Any?, roster: Any?): Scope? {
        val f = frames.get() ?: return null
        val parent = f.scope
        val correct = f.output != null && parent == null && prefix == "an" && roster === f.selection?.stored
        val unique = if (!correct) false else when (route) { Route.MAP -> ++f.mapCalls == 1; Route.JSON -> ++f.jsonCalls == 1; else -> false }
        if (correct && !unique) f.invalid = true
        if (parent != null) parent.invalid = true
        return Scope(f,parent,route,correct && unique).also { f.scope = it }
    }
    fun beginObject(prefix: Any?, receiver: Any?, source: Any?): Scope? {
        val f = frames.get() ?: return null; val parent = f.scope
        val i = member(f,receiver,source)
        val valid = parent?.route == Route.JSON && parent.valid && prefix == "an" && i >= 0 && i == parent.children
        if (parent?.route == Route.JSON) { parent.children++; if (!valid) parent.invalid = true }
        return Scope(f,parent,Route.JSON_OBJECT,valid,i).also { f.scope = it }
    }
    fun readStart(descriptor: Any?, spec: AnQueryFields.Spec?, name: Any?, receiver: Any?, source: Any?, multiple: Boolean): Ticket? {
        val f = frames.get() ?: return null; val s = f.scope ?: return null
        if (!s.valid || s.route == Route.JSON || !budget(f)) return null
        val i = member(f,receiver,source)
        if (spec == null || name != spec.variable || spec.multiple != multiple || i < 0 || (s.route == Route.JSON_OBJECT && i != s.member) || descriptor == null || receiver == null || source == null) { s.invalid = true; return null }
        return Ticket(s,spec,i,source,receiver,descriptor)
    }
    fun readDone(t: Ticket, descriptor: Any?, spec: AnQueryFields.Spec?, name: Any?, receiver: Any?, source: Any?, value: Any?, returned: Boolean, nested: AnNestedExtrasTrace.Result? = null, branch: AnQueryBranchTrace.Branch = AnQueryBranchTrace.Branch.UNKNOWN) {
        val f = frames.get() ?: return; val s = t.scope
        if (f !== s.frame || f.scope !== s || !s.valid) return
        val correct = receiver === t.receiver && descriptor === t.descriptor && spec === t.spec && name == t.spec.variable && source === t.source && returned &&
            (if (t.spec.multiple) value?.javaClass == Array<String>::class.java else value is String)
        val row = Read(t.spec,t.member,s.route.name,value=value.takeIf { correct })
        if (correct && t.spec.getter == "getExtrasJson") row.nested = nested
        if (correct) row.branch = branch
        if (correct && t.spec.multiple && value is Array<*>) {
            if (value.size > MAX_ARRAY) { f.truncated = true; row.value = null }
            else row.elements = value.toList()
        }
        s.reads.add(row); f.reads.add(row)
        if (s.route == Route.JSON_OBJECT) {
            // Exact native loop calls one read followed by at most one assignment.
            if (s.pending != null) { s.pending!!.state = State.UNKNOWN; s.invalid = true }
            s.pending = row
        }
    }
    private fun unchangedRead(r: Read): Boolean {
        if (!r.spec.multiple) return true
        val a = r.value as? Array<*> ?: return false
        val e = r.elements ?: return false
        return a.size == e.size && a.indices.all { a[it] === e[it] }
    }
    fun joined(array: Any?, separator: Any?, result: Any?, returned: Boolean) {
        val f = frames.get() ?: return; val s = f.scope ?: return
        if (!s.valid || s.route != Route.MAP || separator != "=:=") return
        val r = s.reads.lastOrNull() ?: return
        if (!r.spec.multiple || r.value == null || r.value !== array || !budget(f)) return
        if (!unchangedRead(r)) { r.state = State.AMBIGUOUS; return }
        r.joins++
        // The first member's indexed and unindexed values use two independent join calls.
        if (!returned || result !is String || r.joins > (if (r.member == 0) 2 else 1)) { r.state = State.AMBIGUOUS; return }
        if (r.joins == 1) r.converted = result else r.jsonStored = result
    }
    fun parsed(input: Any?, result: Any?, returned: Boolean) {
        val f = frames.get() ?: return; val s = f.scope ?: return
        val r = s.pending ?: return
        if (!s.valid || s.route != Route.JSON_OBJECT || !r.spec.json || r.value == null || r.value !== input || !budget(f)) return
        if (returned && result != null) {
            if (r.converted != null) r.state = State.AMBIGUOUS else r.converted = result
        }
    }
    fun jsonAssigned(obj: Any?, name: Any?, value: Any?, stored: Any?, returned: Boolean) {
        val f = frames.get() ?: return; val s = f.scope ?: return
        if (!s.valid || s.route != Route.JSON_OBJECT || !budget(f)) return
        val r = s.pending.also { s.pending = null }
        // Even an unsupported or duplicate assignment can overwrite a prior observation.
        val duplicate = s.reads.filter { it !== r && it.jsonKey != null && it.jsonKey == name }
        duplicate.forEach { it.state = State.AMBIGUOUS; it.assignments = 0 }
        if (r == null) return
        if (s.jsonObject != null && s.jsonObject !== obj) s.invalid = true
        s.jsonObject = obj
        if (name != r.spec.variable || obj == null || value == null || stored !== value || !returned || r.state == State.AMBIGUOUS || !unchangedRead(r) ||
            (if (r.spec.json) r.converted !== value else r.value !== value)) return
        r.jsonObject = obj; r.jsonKey = r.spec.variable; r.jsonStored = value
        // A second write to the same field in a JSON object is ambiguous, even when identical.
        if (duplicate.isNotEmpty()) r.state = State.AMBIGUOUS
        else r.state = State.CONFIRMED
    }
    private fun claim(f: Frame, key: String, value: Any?, r: Read, proven: Boolean) {
        if (key.length > 256 || !budget(f)) return
        val list = f.claims.getOrPut(key) { ArrayList() }
        list.add(Claim(r,value,proven))
        if (list.size > 1) list.forEach { it.read.state = State.AMBIGUOUS }
    }
    fun end(s: Scope, result: Any?, returned: Boolean, jsonLookup: ((Any,String) -> Any?)? = null) {
        val f = frames.get() ?: return
        if (f !== s.frame || f.scope !== s) { f.invalid = true; f.scope = null; return }
        f.scope = s.parent
        if (!s.valid || !returned || s.invalid) { s.reads.forEach { it.state = State.UNKNOWN }; s.parent?.let { it.invalid = true }; return }
        when (s.route) {
            Route.MAP -> {
                if (result?.javaClass != HashMap::class.java) return
                val map = result as HashMap<*, *>
                for (r in s.reads) {
                    val v = if (r.spec.multiple) r.converted else r.value
                    val k = r.spec.variable + (r.member+1)
                    claim(f,k,v,r,v != null && unchangedRead(r) && map[k] === v)
                    if (r.member == 0) {
                        val alias = if (r.spec.multiple) r.jsonStored else r.value
                        claim(f,r.spec.variable,alias,r,alias != null && unchangedRead(r) && map[r.spec.variable] === alias)
                    }
                }
            }
            Route.JSON_OBJECT -> {
                if (result == null || (s.jsonObject != null && s.jsonObject !== result) || jsonLookup == null) { s.parent?.invalid = true; s.reads.forEach { it.state = State.UNKNOWN }; return }
                for (r in s.reads) if (r.state == State.CONFIRMED) {
                    if (r.jsonObject !== result || r.jsonKey == null || !unchangedRead(r) || jsonLookup(result,r.jsonKey!!) !== r.jsonStored) r.state = State.UNKNOWN
                    else r.assignments = 1
                }
            }
            Route.JSON -> {
                f.jsonValid = result is String && s.children == f.selection?.members?.size && !s.invalid
                f.jsonValue = result as? String
            }
        }
    }
    private val special = mapOf(
        AnQueryTrace.Route.TEXTS to AnQueryFields.Spec("Q","antexts","Compact RemoteViews text extraction",true),
        AnQueryTrace.Route.BIG_TEXTS to AnQueryFields.Spec("J","antextsbig","Expanded RemoteViews text extraction",true),
        AnQueryTrace.Route.IMAGES to AnQueryFields.Spec("N","animages","Compact RemoteViews image extraction",true),
        AnQueryTrace.Route.BIG_IMAGES to AnQueryFields.Spec("I","animagesbig","Expanded RemoteViews image extraction",true))
    fun extracted(route: AnQueryTrace.Route, receiver: Any?, source: Any?, result: Any?) {
        val f = frames.get() ?: return
        if (f.output == null || f.scope != null) return
        val spec = special[route] ?: return; val i = member(f,receiver,source)
        f.arrays.remove(route)
        if (i < 0 || result?.javaClass != Array<String>::class.java) return
        val a = result as Array<*>
        if (a.size > MAX_ARRAY) { f.truncated = true; return }
        f.arrays[route] = ArrayWitness(spec,i,a,a.toList())
    }
    private fun unchanged(w: ArrayWitness) = w.value.size == w.elements.size && w.elements.indices.all { w.value[it] === w.elements[it] }
    fun arrayWritten(output: Any?, name: Any?, input: Any?, separator: Any?, offset: Any?, returned: Boolean) {
        val f = frames.get() ?: return
        if (f.output == null || f.output !== output || f.scope != null || !returned || separator != null || offset != null) return
        val w = f.arrays.values.singleOrNull { it.spec.variable == name && it.value === input && unchanged(it) }
        if (w == null) {
            if (name is String && input is Array<*>) {
                if (input.size > MAX_ARRAY) f.truncated = true
                else for (i in input.indices) f.claims[name+(i+1)]?.forEach { it.read.state = State.AMBIGUOUS }
            }
            return
        }
        for ((i,v) in w.elements.withIndex()) {
            if (!budget(f)) break
            val r = Read(w.spec,w.member,"INDEXED_ARRAY",i+1); f.reads.add(r)
            val k = w.spec.variable+(i+1); claim(f,k,v,r,v != null && f.output[k] === v)
        }
    }
    fun customWritten(output: Any?, names: Any?, input: Any?, returned: Boolean) {
        val f = frames.get() ?: return
        if (f.output == null || f.output !== output || f.scope != null || !returned || names?.javaClass != ArrayList::class.java) return
        val candidates = f.arrays.values.filter { it.value === input && unchanged(it) }
        val keys = names as ArrayList<*>
        if (keys.size > MAX_ARRAY) { f.truncated = true; return }
        if (candidates.size != 1) {
            keys.filterIsInstance<String>().forEach { k -> f.claims[k]?.forEach { it.read.state = State.AMBIGUOUS } }
            return
        }
        val w = candidates.single()
        for ((i,key) in keys.take(w.elements.size).withIndex()) {
            if (!budget(f)) break
            val r = Read(w.spec,w.member,"CUSTOM_INDEX",i+1); f.reads.add(r)
            val v = w.elements[i]; if (key is String) claim(f,key,v,r,v != null && f.output[key] === v)
        }
        f.arrays.entries.removeAll { it.value === w }
    }
    fun beginBuilder(query: Any?, list: Any?, kind: AnQueryTrace.InternalBuilder?): Builder? {
        val f = frames.get() ?: return null
        if (f.output == null || f.scope != null || f.selection?.query !== query || list?.javaClass != ArrayList::class.java || kind == null) return null
        val a = list as ArrayList<*>
        if (f.build != null || f.builders.size != kind.ordinal || a.size > MAX_ARRAY || (f.builders.isNotEmpty() && f.builders.last().list !== a)) { f.internalInvalid = true; return null }
        return Builder(f,kind,a,a.size).also { f.build = it }
    }
    fun built(kind: AnQueryTrace.InternalBuilder, receiver: Any?, source: Any?, result: Any?, returned: Boolean) {
        val f = frames.get() ?: return; val b = f.build ?: return
        val i = member(f,receiver,source)
        if (b.kind != kind || i < 0 || i != b.next++ || !returned || result?.javaClass != ArrayList::class.java) { b.invalid = true; return }
        val list = result as ArrayList<*>
        if (list.size + b.values.size > MAX_ARRAY) { b.invalid = true; f.truncated = true; return }
        for (v in list) b.values.add(i to v)
    }
    fun endBuilder(b: Builder, returned: Boolean) {
        val f = frames.get() ?: return
        if (f !== b.frame || f.build !== b) { f.internalInvalid = true; return }
        f.build = null
        val list = b.list
        if (!returned || b.invalid || (b.next != 0 && b.next != f.selection?.members?.size) || list.size != b.start+b.values.size || b.values.indices.any { list[b.start+it] !== b.values[it].second }) f.internalInvalid = true
        b.finished = true; f.builders.add(b)
    }
    fun internalWritten(output: Any?, name: Any?, list: Any?, returned: Boolean) {
        val f = frames.get() ?: return
        if (f.output == null || output !== f.output || name != "aninternalactions" || !returned || f.internalInvalid || f.builders.size != 2 || f.builders.any { !it.finished || it.list !== list }) return
        val a = list as ArrayList<*>
        val all = f.builders.flatMap { b -> b.values.map { Triple(b.kind,it.first,it.second) } }
        if (a.size != all.size || all.indices.any { a[it] !== all[it].third }) return
        for ((i,t) in all.withIndex()) {
            if (!budget(f)) break
            val spec = AnQueryFields.Spec(if(t.first == AnQueryTrace.InternalBuilder.FIRST) "E" else "A","aninternalactions","Native RemoteViews internal-action extraction",true)
            val r = Read(spec,t.second,"INTERNAL_ACTION",i+1); f.reads.add(r)
            val k = "aninternalactions"+(i+1); val v=t.third; claim(f,k,v,r,v != null && f.output[k] === v)
        }
    }
    fun leave(f: Frame, completed: Boolean, selectionBound: Boolean, source: (Any) -> Any?): Result? = leaveWithPreview(f,completed,selectionBound,source,null)
    fun leaveWithPreview(f: Frame, completed: Boolean, selectionBound: Boolean, source: (Any) -> Any?, confirmedJson: ((String) -> Unit)?): Result? {
        if (frames.get() !== f) { frames.remove(); return null }
        if (f.parent == null) frames.remove() else frames.set(f.parent)
        val out = f.output ?: return null
        if (!completed || !selectionBound || f.invalid || f.scope != null || f.selection?.members?.indices?.any { source(f.selection.members[it]) !== f.sources[it] } != false) return null
        val confirmed = HashSet<String>()
        for ((k,claims) in f.claims) {
            val c = claims.singleOrNull() ?: continue
            if (!f.truncated && c.read.state != State.AMBIGUOUS && (c.read.route != Route.MAP.name || unchangedRead(c.read)) && c.value != null && c.proven && out[k] === c.value) { c.read.state = State.CONFIRMED; c.read.assignments++; confirmed.add(k) }
        }
        val json = !f.truncated && f.jsonValid && f.jsonValue != null && out["anjson"] === f.jsonValue && f.claims["anjson"].isNullOrEmpty()
        for (r in f.reads) if (r.route == Route.JSON_OBJECT.name && !json) { r.state = State.UNKNOWN; r.assignments = 0 }
        if (json) {
            confirmed.add("anjson")
            // Only the actual identity-confirmed serializer result, never a map reread.
            if (confirmedJson != null) f.jsonValue?.let(confirmedJson)
        }
        // Partial coverage is explicit; no arbitrary caller keys or values are retained in Result.
        val rows = f.reads.map { r -> Row(r.spec.getter,r.spec.variable,r.spec.androidSource,r.member+1,r.route,r.element,r.state,r.assignments,r.nested.takeIf { r.state == State.CONFIRMED }, r.branch.takeIf { r.state == State.CONFIRMED } ?: AnQueryBranchTrace.Branch.UNKNOWN) }
        return Result(rows,f.truncated,out.size-confirmed.size,true)
    }
}


/** Invocation-scoped witness for the exact native Bundle -> HashMap -> Gson path.
 * Does not enumerate Bundle independently or retain arbitrary keys/values after the getter.
 * Native mapping topology is checked by identity; primitive JSON leaves additionally
 * require strict path/value equivalence. Unsupported transformed objects remain unknown. */
internal class AnNestedExtrasTrace {
    data class Leaf(val path: String, val kind: AnJsonPreview.Kind, val confirmed: Boolean)
    data class Result(val leaves: List<Leaf>, val excludedRootEntries: Int)
    class Conversion internal constructor(internal val bundle: Any) {
        internal val reads = linkedMapOf<String,Any?>()
        internal val children = HashMap<String,Node>()
    }
    class Node internal constructor(internal val map: Map<*,*>, internal val entries: Map<String,Any?>, internal val children: Map<String,Node>)
    private class Capture(val ticket: AnQueryFieldTrace.Ticket, val parent: Capture?) {
        var root: Any? = null; var node: Node? = null; var invalid = false; var operations = 0
        val stack = ArrayList<Conversion>(); var encoded: String? = null; var result: Result? = null; var encoding = false; var encodingKeys: Set<Any?>? = null
    }
    private val active = ThreadLocal<Capture>()
    fun start(t: AnQueryFieldTrace.Ticket) {
        val parent=active.get()
        if(parent!=null) parent.invalid=true
        active.set(Capture(t,parent).also { if(t.spec.getter!="getExtrasJson") it.invalid=true })
    }
    fun abort() { active.get()?.invalid=true }
    private fun budget(c: Capture): Boolean { if(++c.operations>1024) c.invalid=true; return !c.invalid }
    fun root(receiver: Any?, bundle: Any?, returned: Boolean) {
        val c=active.get() ?: return
        if(c.invalid || receiver!==c.ticket.receiver) return
        if(!returned || bundle==null || c.root!=null || c.stack.isNotEmpty()) { c.invalid=true; return }
        c.root=bundle
    }
    fun begin(bundle: Any?): Conversion? {
        val c=active.get() ?: return null
        if(c.invalid || bundle==null) return null
        val parent=c.stack.lastOrNull()
        if(parent==null && (bundle!==c.root || c.node!=null)) { c.invalid=true;return null }
        if(parent!=null && parent.reads.entries.count { it.value===bundle && it.key !in parent.children }!=1) { c.invalid=true;return null }
        if(c.stack.size>=16 || c.stack.any { it.bundle===bundle } || !budget(c)) { c.invalid=true;return null }
        return Conversion(bundle).also { c.stack.add(it) }
    }
    fun read(bundle: Any?, key: Any?, value: Any?, returned: Boolean) {
        val c=active.get() ?: return; val f=c.stack.lastOrNull() ?: return
        if(bundle!==f.bundle || c.invalid) return
        if(!returned || key !is String || key.length>512 || key in f.reads || !budget(c)) { c.invalid=true;return }
        f.reads[key]=value
    }
    fun end(f: Conversion, value: Any?, returned: Boolean) {
        val c=active.get() ?: return
        if(c.stack.lastOrNull()!==f) { c.invalid=true;return };c.stack.removeAt(c.stack.lastIndex)
        if(c.invalid || !returned || value?.javaClass!=HashMap::class.java) { c.invalid=true;return }
        val map=value as Map<*,*>; val entries=linkedMapOf<String,Any?>();val children=linkedMapOf<String,Node>()
        if(map.size>512) { c.invalid=true;return }
        for((k,v) in map) {
            if(k !is String || k !in f.reads || v==null || !budget(c)) { c.invalid=true;return }
            val child=f.children[k]
            if((child?.map ?: f.reads[k])!==v) { c.invalid=true;return }
            entries[k]=v; if(child!=null) children[k]=child
        }
        val n=Node(map,entries,children);val parent=c.stack.lastOrNull()
        if(parent==null) c.node=n else {
            val key=parent.reads.entries.singleOrNull { it.value===f.bundle && it.key !in parent.children }?.key
            if(key==null) c.invalid=true else parent.children[key]=n
        }
    }
    // The native root exclusion loop may remove keys, not add or replace anything.
    private fun project(c: Capture,n: Node,root:Boolean): Map<String,Any?>? {
        if(!budget(c) || n.map.size>n.entries.size || (!root && n.map.size!=n.entries.size)) return null
        val out=linkedMapOf<String,Any?>()
        for((k,v) in n.map) {
            if(k !is String || n.entries[k]!==v || v==null || !budget(c)) return null
            val child=n.children[k]
            out[k]=if(child!=null) project(c,child,false) ?: return null else when(v) {
                is String -> v.takeIf { it.length<=AnJsonPreview.MAX_CHARS } ?: Unknown
                is Boolean,is Byte,is Short,is Int,is Long,is Float,is Double -> v
                else -> Unknown
            }
        }
        return out
    }
    internal object Unknown
    fun encodeBegin(value: Any?): Boolean {
        val c=active.get() ?: return false; val n=c.node ?: return false
        if(c.invalid || value!==n.map || c.stack.isNotEmpty() || c.encoding || c.encoded!=null) { c.invalid=true;return false }
        if(project(c,n,true)==null) { c.invalid=true;return false };c.encodingKeys=n.map.keys.toSet();c.encoding=true;return true
    }
    fun encodeEnd(value: Any?, result: Any?, returned: Boolean) {
        val c=active.get() ?: return;val n=c.node ?: return
        if(c.invalid || !c.encoding || c.encodingKeys!=n.map.keys || value!==n.map || !returned || result !is String) { c.invalid=true;return }
        c.encoding=false
        val source=project(c,n,true) ?: run { c.invalid=true;return }
        val leaves=AnJsonPreview.boundLeaves(result,source) ?: run { c.invalid=true;return }
        c.result=Result(leaves,n.entries.size-source.size);c.encoded=result
    }
    fun finish(t: AnQueryFieldTrace.Ticket, value: Any?, returned: Boolean): Result? {
        val c=active.get() ?: return null
        if(c.ticket!==t) { c.invalid=true;return null }
        if(c.parent==null) active.remove() else active.set(c.parent)
        return c.result.takeIf { !c.invalid && returned && c.stack.isEmpty() && !c.encoding && c.encoded!=null && c.encoded===value }
    }
}

/** Native branch evidence only while the selected descriptor is being evaluated. The
 * known getter's return must survive the descriptor and its serializer unchanged.
 * Cache observations never attribute the original population of a pre-existing cache. */
internal class AnQueryBranchTrace {
    enum class Branch { UNKNOWN, CACHE_ORIGIN_UNKNOWN, DIRECT_EXTRA, EXTRA_ARRAY_IDENTITY,
        VIEW_TEXT_IDENTITY, BIG_TEXT_ARRAY_SLOT, TEXT_ARRAY_SLOT, TICKER_FALLBACK, TITLE_FALLBACK, LINES_JOIN }
    private class Capture(val ticket: AnQueryFieldTrace.Ticket, val parent: Capture?) {
        var invalid = false; var main: Call? = null; var result: Any? = null; var branch = Branch.UNKNOWN
        var calls = 0; var operations = 0; var mainSeen = false
    }
    class Call internal constructor(internal val getter: String, internal val before: Any?) {
        internal var bundle: Any? = null; internal var extra: Any? = null; internal var read = false
        internal var viewRoot: Any? = null; internal var view: Any? = null; internal var text: Any? = null
        internal var big: Any? = null; internal var small: Any? = null
        internal var ticker: Any? = null; internal var title: Any? = null; internal var lines: Any? = null; internal var joined: Any? = null
        internal var invalid = false
    }
    private val active = ThreadLocal<Capture>()
    fun start(t: AnQueryFieldTrace.Ticket) {
        val p = active.get(); p?.invalid = true
        active.set(Capture(t,p))
    }
    fun abort() { active.get()?.invalid = true }
    private fun live(): Capture? = active.get()?.takeIf { !it.invalid }
    fun accepts(receiver: Any?, getter: String): Boolean = live()?.let { c ->
        receiver === c.ticket.receiver && (getter == c.ticket.spec.getter || when(c.ticket.spec.getter) {
            "getNotificationTITLE_BIG" -> getter == "getNotificationTITLE"
            "getNotificationTEXT" -> getter == "getNotificationTEXT_LINES"
            "getNotificationText" -> getter == "getNotificationTickerText"
            else -> false
        })
    } == true
    fun begin(receiver: Any?, getter: String, before: Any?): Call? {
        val c = live() ?: return null
        if (!accepts(receiver,getter)) return null
        if (++c.calls > 16) { c.invalid=true; return null }
        if (getter != c.ticket.spec.getter) return Call(getter,before).takeIf { c.main != null }
        if(c.mainSeen) { c.invalid=true; return null }
        c.mainSeen=true
        return Call(getter,before).also { c.main=it }
    }
    private fun current(): Call? {
        val c=live() ?: return null
        if(++c.operations > 64) { c.invalid=true;return null }
        return c.main
    }
    fun root(receiver: Any?, result: Any?, ok: Boolean) {
        val c=live() ?: return; if(receiver !== c.ticket.receiver) return
        val g=current() ?: return
        if(ok && result!=null && !g.read) g.bundle=result
    }
    fun extra(receiver: Any?, key: Any?, result: Any?, ok: Boolean) {
        val g=current() ?: return
        val expected=when(g.getter) { "getNotificationTEXT"->"android.text";"getNotificationTEXT_LINES"->"android.textLines";"getNotificationTITLE_BIG"->"android.title.big";else->return }
        if(receiver!==g.bundle || key!=expected) return
        if(!ok || g.read) { g.invalid=true;return };g.read=true;g.extra=result
    }
    fun viewRoot(receiver: Any?, value: Any?, ok: Boolean) {
        val c=live() ?: return; if(receiver!==c.ticket.receiver) return
        val g=current() ?: return
        if(g.getter in setOf("getNotificationText","getNotificationTitle") && ok) g.viewRoot=value
    }
    fun viewFound(receiver: Any?, id: Any?, value: Any?, ok: Boolean) {
        val g=current() ?: return
        val expected=when(g.getter) {"getNotificationText"->0x01020046;"getNotificationTitle"->0x01020016;else->return}
        if(ok && receiver!=null && receiver===g.viewRoot && id==expected) {
            if(g.view!=null && g.view!==value) g.invalid=true
            g.view=value
        }
    }
    fun viewText(receiver: Any?, value: Any?, ok: Boolean) {
        val g=current() ?: return
        if(ok && receiver!=null && receiver===g.view && value is String) {
            if(g.text!=null && g.text!==value) g.invalid=true
            g.text=value
        }
    }
    fun extracted(receiver: Any?, route: String, value: Any?, ok: Boolean) {
        val c=live() ?: return; if(receiver!==c.ticket.receiver || !ok) return
        val g=current() ?: return
        if(g.getter!="getNotificationText" || value !is Array<*>) return
        val item=value.getOrNull(3) as? String ?: return
        when(route) {
            "J" -> { if(g.big!=null && g.big!==item) g.invalid=true; g.big=item }
            "Q" -> { if(g.small!=null && g.small!==item) g.invalid=true; g.small=item }
        }
    }
    fun joined(input: Any?, separator: Any?, result: Any?, ok: Boolean) {
        val g=current() ?: return
        if(g.getter=="getNotificationTEXT" && input!=null && input===g.lines && separator=="\n" && ok && result is String) {
            if(g.joined!=null && g.joined!==result) g.invalid=true
            g.joined=result
        }
    }
    fun end(call: Call, receiver: Any?, after: Any?, value: Any?, ok: Boolean) {
        val c=live() ?: return
        if(receiver!==c.ticket.receiver || !ok) { c.invalid=true;return }
        val g=c.main ?: return
        if(call!==g) {
            when(call.getter) {
                "getNotificationTITLE" -> { if(g.title!=null && g.title!==value) g.invalid=true;g.title=value }
                "getNotificationTEXT_LINES" -> { if(g.lines!=null && g.lines!==value) g.invalid=true;g.lines=value }
                "getNotificationTickerText" -> { if(g.ticker!=null && g.ticker!==value) g.invalid=true;g.ticker=value }
            }
            return
        }
        c.main=null;c.result=value
        if(value==null || call.invalid) return
        if(call.before!=null && call.before===value && after===value && !call.read && call.viewRoot==null && call.lines==null && call.ticker==null && call.big==null && call.small==null && call.title==null && call.text==null) {
            c.branch=Branch.CACHE_ORIGIN_UNKNOWN;return
        }
        if(call.before!=null) return
        val witnesses=mutableListOf<Branch>()
        if(call.read && call.extra is String && call.extra===value) witnesses.add(Branch.DIRECT_EXTRA)
        if(call.getter=="getNotificationTEXT_LINES" && call.read) {
            val input=call.extra as? Array<*>;val output=value as? Array<*>
            if(input!=null && output!=null && input.size<=128 && input.size==output.size && input.indices.all { input[it] is String && input[it]===output[it] }) witnesses.add(Branch.EXTRA_ARRAY_IDENTITY)
        }
        if(call.text===value && call.view!=null) witnesses.add(Branch.VIEW_TEXT_IDENTITY)
        if(call.big===value) witnesses.add(Branch.BIG_TEXT_ARRAY_SLOT)
        if(call.small===value) witnesses.add(Branch.TEXT_ARRAY_SLOT)
        if(call.ticker===value) witnesses.add(Branch.TICKER_FALLBACK)
        if(call.read && call.extra==null && call.title===value) witnesses.add(Branch.TITLE_FALLBACK)
        if(call.read && call.extra==null && call.joined===value) witnesses.add(Branch.LINES_JOIN)
        c.branch=witnesses.singleOrNull() ?: Branch.UNKNOWN
    }
    fun finish(t: AnQueryFieldTrace.Ticket, value: Any?, ok: Boolean): Branch {
        val c=active.get() ?: return Branch.UNKNOWN
        if(c.ticket!==t) { active.remove();return Branch.UNKNOWN }
        if(c.parent==null) active.remove() else active.set(c.parent)
        return c.branch.takeIf { !c.invalid && ok && c.main==null && value!=null && c.result===value } ?: Branch.UNKNOWN
    }
}
