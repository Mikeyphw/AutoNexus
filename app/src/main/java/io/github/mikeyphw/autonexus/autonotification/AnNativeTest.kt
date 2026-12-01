package io.github.mikeyphw.autonexus.autonotification

import android.app.Notification
import android.os.SystemClock
import android.app.NotificationManager
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import java.util.UUID

/** Explicit, process-local fixture only. Never dispatches a Tasker action. Tagged cleanup is
 * restricted to a fresh invocation-owned namespace and an independently observed active post. */
internal object AnNativeTest {
    private const val TTL = 15 * 60_000L
    private const val LIMIT = 64
    enum class Kind { NOTIFY, TABLE }
    data class Fixture(val id: String, val title: String, val started: Long, val kind: Kind = Kind.NOTIFY, val isolate: Boolean = false) {
        val androidId get() = id.hashCode() // exact NotificationInfo.getIdInt(String) DEX
        val document get() = "${AnEditorModel.IMPORT_HEADER}\nnotificaitionid=$id\nconfig_notification_title=$title\nconfig_notification_text=Native Notify fixture. Dismiss manually if isolated cleanup is unavailable."
    }
    class Ticket internal constructor(internal val fixture: Fixture) { internal var done = false }
    data class Evidence(val fixture: Fixture, val attempts: Int = 0, val returned: Int = 0, val threw: Int = 0,
                        val unknown: Int = 0, val posted: Int = 0, val removed: Int = 0, val tableBuilds: Int = 0,
                        val tagged: Int = 0, val cleanupRequested: Int = 0, val cleanupRefused: Int = 0)
    @Volatile var available = false
        private set
    @Volatile var tableAvailable = false
        private set
    @Volatile var tagAvailable = false
        private set
    fun enableTag() { if (available) tagAvailable = true }
    private const val CLEANUP_DELAY = 90_000L
    private const val MAX_LEASES = 16
    // A frame shadows an outer K invocation even when the inner K is not a fixture.
    // No native builder field is changed, including during unrelated threads.
    internal class TagFrame(val owner: Any?, val previous: TagFrame?) {
        internal var lease: Lease? = null
        internal var getterSeen = false
        internal var ambiguous = false
    }
    internal class Lease(val fixture: Fixture, val tag: String, val manager: NotificationManager, notification: Notification) {
        val notification = java.lang.ref.WeakReference(notification)
        var assigned = false
        var returned = false
        var postTime: Long? = null
        var invalid = false
        var task: Runnable? = null
    }
    private val frames = ThreadLocal<TagFrame>()
    private val leases = linkedMapOf<String, Lease>()
    private val cleanupHandler by lazy { Handler(Looper.getMainLooper()) }
    fun enterPost(owner: Any?): TagFrame? {
        val previous = frames.get()
        if (previous == null && snapshot()?.fixture?.isolate != true) return null
        val frame = TagFrame(owner, previous); frames.set(frame); return frame
    }
    @Synchronized fun attachTag(frame: TagFrame, ticket: Ticket, manager: NotificationManager?, notification: Notification?, timeout: Any?) {
        if (!tagAvailable || frames.get() !== frame || frame.previous != null || !ticket.fixture.isolate ||
            snapshot()?.fixture !== ticket.fixture || manager == null || notification == null || timeout != null ||
            frame.lease != null || leases.size >= MAX_LEASES || leases.values.any { it.fixture === ticket.fixture }) return
        val tag = "io.github.mikeyphw.autonexus.fixture." + UUID.randomUUID()
        val unused = try { manager.activeNotifications.let { it.size <= 256 && it.none { item -> item.tag == tag } } } catch (_: Exception) { false }
        if (!unused) return
        val lease = Lease(ticket.fixture, tag, manager, notification)
        leases[tag] = lease; frame.lease = lease
    }
    @Synchronized fun tagFor(owner: Any?, original: Any?): String? {
        val frame = frames.get() ?: return null
        val lease = frame.lease ?: return null
        if (frame.owner !== owner) return null
        if (frame.getterSeen) { frame.ambiguous = true; lease.invalid = true; return null }
        frame.getterSeen = true
        if (original != null || snapshot()?.fixture !== lease.fixture) return null
        val e = evidence ?: return null
        lease.assigned = true
        evidence = e.copy(tagged = (e.tagged + 1).coerceAtMost(LIMIT))
        return lease.tag
    }
    private fun activePost(lease: Lease): StatusBarNotification? = try {
        lease.manager.activeNotifications.takeIf { it.size <= 256 }?.singleOrNull {
            it.packageName == AnIdentity.target.pkg && it.tag == lease.tag && it.id == lease.fixture.androidId
        }?.takeIf { exactTitle(it.notification, lease.fixture) }
    } catch (_: Exception) { null }
    private fun observePost(lease: Lease, sbn: StatusBarNotification, removed: Boolean) {
        if (!lease.assigned || lease.invalid) return
        // An unexpected title, lifecycle replacement or removal cannot confer a cleanup lease.
        if (!exactTitle(sbn.notification, lease.fixture) || sbn.postTime <= 0L || removed ||
            (lease.postTime != null && lease.postTime != sbn.postTime)) { lease.invalid = true; return }
        lease.postTime = sbn.postTime
    }
    /** Never call cancel(id). The nonce is never reused, and replacement of the witnessed post
     * (including a changed postTime) refuses cleanup. A missing witness leaves manual dismissal. */
    @Synchronized internal fun cleanup(lease: Lease): Boolean {
        if (snapshot()?.fixture !== lease.fixture || leases[lease.tag] !== lease) return false
        leases.remove(lease.tag)
        lease.task = null
        val postTime = lease.postTime
        val current = if (lease.returned && !lease.invalid && postTime != null) activePost(lease) else null
        val accepted = if (current == null || current.postTime != postTime) false else try {
            lease.manager.cancel(lease.tag, lease.fixture.androidId); true
        } catch (_: Exception) { false }
        recordCleanup(lease, accepted)
        return accepted
    }
    private fun recordCleanup(lease: Lease, requested: Boolean) {
        val e = snapshot() ?: return
        if (e.fixture !== lease.fixture) return
        evidence = if (requested) e.copy(cleanupRequested = (e.cleanupRequested + 1).coerceAtMost(LIMIT))
            else e.copy(cleanupRefused = (e.cleanupRefused + 1).coerceAtMost(LIMIT))
    }
    @Synchronized fun leavePost(frame: TagFrame, result: Any?, failed: Boolean) {
        if (frames.get() !== frame) return
        if (frame.previous == null) frames.remove() else frames.set(frame.previous)
        val lease = frame.lease ?: return
        if (leases[lease.tag] !== lease) return
        if (failed || frame.ambiguous || !lease.assigned || result == null || result !== lease.notification.get() || lease.invalid) {
            leases.remove(lease.tag); if(lease.assigned) recordCleanup(lease, false); return
        }
        lease.returned = true
        // Android may publish the active record asynchronously. An immediate inventory hit or
        // the original listener's exact tagged callback can establish the initial post witness.
        activePost(lease)?.let { observePost(lease, it, false) }
        val task = Runnable { cleanup(lease) }
        lease.task = task
        val scheduled = try { cleanupHandler.postDelayed(task, CLEANUP_DELAY) }
            catch (_: Exception) { false }
        if (!scheduled) { lease.task = null; leases.remove(lease.tag); recordCleanup(lease, false) }
    }
    private var evidence: Evidence? = null
    private var tableResult: java.lang.ref.WeakReference<Any>? = null
    private var stagingOwner: java.lang.ref.WeakReference<AnDraftSession>? = null
    /** Only the original disposable editor may stage this synthetic fixture. */
    @Synchronized fun canStage(fixture: Fixture, owner: AnDraftSession): Boolean =
        snapshot()?.fixture === fixture && stagingOwner?.get() === owner
    fun enable() { available = true }
    fun enableTable() { if(available) tableAvailable = true }
    /** Only an exact native Table builder return carrying this fixture's synthetic ID. */
    @Synchronized fun tableBuilt(owner: Any, nativeId: Any?) {
        val e=snapshot() ?: return
        if(e.fixture.kind != Kind.TABLE || nativeId != e.fixture.id || e.tableBuilds >= LIMIT) return
        tableResult=java.lang.ref.WeakReference(owner)
        evidence=e.copy(tableBuilds=e.tableBuilds+1)
    }
    @Synchronized fun snapshot(): Evidence? {
        val e = evidence ?: return null
        val now = SystemClock.elapsedRealtime()
        if (now < e.fixture.started || now - e.fixture.started > TTL) { stop(); return null }
        return e
    }
    @Synchronized fun arm(activeIds: Set<Int>, kind: Kind = Kind.NOTIFY, isolate: Boolean = false, owner: AnDraftSession? = null): Fixture? {
        if (!available || (kind == Kind.TABLE && !tableAvailable) || snapshot() != null || activeIds.size > 256) return null
        repeat(8) {
            val token = UUID.randomUUID().toString()
            val f = Fixture("autonexus-test-$token", "AutoNexus test ${token.take(12)}", SystemClock.elapsedRealtime(),kind,isolate && tagAvailable)
            if (f.androidId !in activeIds) { tableResult=null; stagingOwner=owner?.let { java.lang.ref.WeakReference(it) }; evidence = Evidence(f); return f }
        }
        return null
    }
    @Synchronized fun stop() {
        val fixture = evidence?.fixture
        if (fixture != null) {
            val owned = leases.values.filter { it.fixture === fixture }
            for (lease in owned) {
                leases.remove(lease.tag)
                lease.task?.let { try { cleanupHandler.removeCallbacks(it) } catch (_: Exception) { } }
                lease.task = null
            }
        }
        evidence = null; tableResult=null; stagingOwner=null
    }
    @Synchronized fun candidate(androidId: Int): Fixture? = snapshot()?.fixture?.takeIf { it.androidId == androidId }
    private fun exactTitle(notification: Notification?, fixture: Fixture): Boolean = try {
        val title = notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)
        title != null && title.length == fixture.title.length && fixture.title.contentEquals(title)
    } catch (_: Exception) { false }
    @Synchronized fun begin(f: Fixture, nativeId: Any?, notification: Notification?, skipPost: Any?, owner: Any? = null): Ticket? {
        val e = snapshot() ?: return null
        if (e.fixture !== f || e.attempts >= LIMIT || skipPost != false || nativeId !is String || nativeId != f.id || !exactTitle(notification,f)) return null
        if(f.kind == Kind.TABLE) {
            if(owner == null || tableResult?.get() !== owner) return null
            // Consume exactly one builder witness; a repeated posting needs a new builder.
            tableResult=null
        }
        evidence = e.copy(attempts = e.attempts + 1)
        return Ticket(f)
    }
    @Synchronized fun finish(ticket: Ticket, threw: Boolean, returned: Boolean) {
        val e = snapshot() ?: return
        if (ticket.done || e.fixture !== ticket.fixture || e.returned + e.threw + e.unknown >= e.attempts) return
        ticket.done = true
        evidence = when { threw -> e.copy(threw = e.threw + 1); returned -> e.copy(returned = e.returned + 1); else -> e.copy(unknown = e.unknown + 1) }
    }
    /** Only after an observed original post attempt, only our synthetic ID/title. No other payload read. */
    @Synchronized fun listener(sbn: StatusBarNotification?, removed: Boolean) {
        if (leases.isNotEmpty() && sbn != null && sbn.packageName == AnIdentity.target.pkg) {
            val lease = sbn.tag?.let(leases::get)
            if (lease != null && sbn.id == lease.fixture.androidId) observePost(lease, sbn, removed)
        }
        val e = snapshot() ?: return
        if (e.attempts == 0 || sbn == null || sbn.packageName != AnIdentity.target.pkg || sbn.id != e.fixture.androidId || !exactTitle(sbn.notification, e.fixture)) return
        evidence = if (removed) e.copy(removed = (e.removed + 1).coerceAtMost(LIMIT)) else e.copy(posted = (e.posted + 1).coerceAtMost(LIMIT))
    }
}
