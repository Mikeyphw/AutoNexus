package io.github.mikeyphw.autonexus.termuxtasker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.concurrent.atomic.AtomicBoolean
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Phase
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Outcome

/** Tasker 6.7.9/5455 only. No execution, permission, result, or retry changes. */
object TaskerHostHooks {
    private val armed = AtomicBoolean(false)
    private val trace = ScopedRuntimeTrace(TraceProtocol.Process.HOST)
    private val hooks = ScopedHookSet()
    private const val PREFIX = "net.dinglisch.android.taskerm."
    private const val FINISH = "net.dinglisch.android.tasker.ACTION_PLUGIN_FINISHED"
    private val dispatch = ThreadLocal<Dispatch>()
    private val callback = ThreadLocal<Callback>()
    private val expiry = ThreadLocal<Request>()
    private data class Policy(val cached: HostTimeoutTransaction.Cached?, val reason: Outcome)
    @Volatile private var policy = Policy(null, Outcome.CACHE_UNINITIALIZED)
    @Volatile private var pluginTrusted = false
    private data class Request(val id: Int, val seq: Long, val created: Long,
                               var expired: Boolean = false, var ambiguous: Boolean = false)
    private data class Dispatch(val service: Any, val request: Request, val entered: Long,
                                var intent: Intent? = null, var submitted: Boolean = false)
    private data class Callback(val request: Request, var handled: Boolean = false)
    private data class ChangedHint(val intent: Intent, val old: Bundle, val plan: HostTimeoutTransaction.Plan)
    private val ledger = LinkedHashMap<Int, Request>()
    private const val MAX_REQUESTS = 256
    private const val MAX_AGE = 7_200_000L

    @Synchronized private fun remember(r: Request): Boolean {
        val old = ledger[r.id]
        if (old != null && SystemClock.elapsedRealtime() - old.created <= MAX_AGE) {
            old.ambiguous = true
            r.ambiguous = true
            return false
        }
        ledger[r.id] = r
        while (ledger.size > MAX_REQUESTS) ledger.remove(ledger.keys.first())
        return true
    }
    @Synchronized private fun find(id: Int?): Request? = id?.let { ledger[it] }?.takeIf {
        !it.ambiguous && SystemClock.elapsedRealtime() - it.created in 0..MAX_AGE
    }
    @Synchronized private fun forget(r: Request) { if (ledger[r.id] === r) ledger.remove(r.id) }
    private fun emit(r: Request, p: Phase, o: Outcome, duration: Long = 0) =
        trace.event(p, o, r.seq, duration, r.id)
    private fun now() = SystemClock.elapsedRealtime()
    fun arm(load: XC_LoadPackage.LoadPackageParam) = armPinnedProcess(load, PinnedTargets.TASKER, armed, trace, ::install)

    private fun readSettings(context: Context): Thread =
        Thread({
            fun publish(value: Policy) {
                val previous = policy.reason
                policy = value
                // Transitions only: no periodic trace flood, settings values or provider exception text.
                if (previous != value.reason) trace.event(Phase.HOST_SETTINGS, value.reason)
            }
            while (now() < BootTimeoutPolicy.MAX_BOOT_WINDOW_SECONDS * 1000L) {
                val start = now()
                val observation = try {
                    val provider = context.packageManager.resolveContentProvider(BootTimeoutSettings.AUTHORITY, 0)
                    when {
                        provider == null -> Policy(null, Outcome.PROVIDER_MISSING)
                        provider.packageName != BootTimeoutSettings.MODULE || !provider.exported -> Policy(null, Outcome.PROVIDER_REJECTED)
                        else -> {
                            val value = BootTimeoutSettings.decode(context.contentResolver.call(Uri.parse("content://${BootTimeoutSettings.AUTHORITY}"),
                                BootTimeoutSettings.METHOD, null, null))
                            val end = now()
                            if (value == null) Policy(null, Outcome.MALFORMED_POLICY)
                            else if (end - start !in 0..HostTimeoutTransaction.SETTINGS_MAX_AGE_MS) Policy(null, Outcome.READ_TOO_SLOW)
                            else Policy(HostTimeoutTransaction.Cached(value, end), if (value.enabled) Outcome.POLICY_READY else Outcome.POLICY_DISABLED)
                        }
                    }
                } catch (_: Exception) { Policy(null, Outcome.PROVIDER_ERROR) }
                publish(observation)
                // A single worker only; no overlapping Binder reads. A stalled call expires the lease.
                try { Thread.sleep(1000) } catch (_: InterruptedException) { break }
            }
            publish(Policy(null, Outcome.POLICY_WINDOW_EXPIRED))
        }, "AutoNexus-boot-settings").apply { isDaemon = true; start() }

    private fun install(context: Context, loader: ClassLoader): Boolean {
        // Resolve the actual package before changing a timeout; the peer must match the same APK audited here.
        pluginTrusted = PinnedTargets.exact(context, PinnedTargets.PLUGIN)
        val service = Class.forName(PREFIX + "ExecuteService", false, loader)
        val action = Class.forName(PREFIX + "c", false, loader)
        val task = Class.forName(PREFIX + "ln", false, loader)
        val hint = Class.forName(PREFIX + "oo\$c", false, loader)
        val i = Int::class.javaPrimitiveType!!
        val getId = task.getDeclaredMethod("N0").apply { isAccessible = true; check(returnType == i) }
        val waits = service.getDeclaredField("R").apply { isAccessible = true; check(Set::class.java.isAssignableFrom(type)) }
        val deadlines = service.getDeclaredField("T").apply { isAccessible = true; check(Map::class.java.isAssignableFrom(type)) }
        fun id(obj: Any?): Int? = try { (getId.invoke(obj) as? Int)?.takeIf { it >= 0 && it != Int.MAX_VALUE } } catch (_: Exception) { null }
        fun waiting(obj: Any, key: String): Boolean? = try {
            val set = waits.get(obj) as Set<*>; synchronized(set) { set.contains(key) }
        } catch (_: Exception) { null }
        fun deadline(obj: Any, key: String): Long? = try {
            val map = deadlines.get(obj) as Map<*, *>; synchronized(map) { map[key] as? Long }
        } catch (_: Exception) { null }
        fun method(name: String, result: Class<*>, vararg types: Class<*>) =
            service.getDeclaredMethod(name, *types).apply { check(returnType == result) }
        val e4 = method("e4", i, action, task, Bundle::class.java)
        val e0 = method("E0", Void.TYPE, String::class.java, i)
        val v7 = method("V7", Boolean::class.javaPrimitiveType!!, String::class.java)
        val y6 = method("Y6", Void.TYPE, String::class.java)
        val m5 = method("m5", Void.TYPE, Intent::class.java)
        val l5 = method("l5", Void.TYPE, i, Bundle::class.java, task)
        val hintMethod = hint.getDeclaredMethod("c", Intent::class.java, i).apply { check(returnType == Void.TYPE) }
        val send = ContextWrapper::class.java.getDeclaredMethod("sendOrderedBroadcast", Intent::class.java,
            String::class.java, BroadcastReceiver::class.java, Handler::class.java, i, String::class.java, Bundle::class.java)
        val specs = listOf(
            e4 to object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get()) return
                    p.setObjectExtra("an_prev", dispatch.get())
                    val id = id(p.args.getOrNull(1))
                    if (id == null) dispatch.remove() else dispatch.set(Dispatch(p.thisObject, Request(id, trace.next(), now()), now()))
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get()) return
                    val frame = dispatch.get()
                    if (frame != null && frame.service === p.thisObject && !frame.submitted) forget(frame.request)
                    val previous = p.getObjectExtra("an_prev") as? Dispatch
                    if (previous == null) dispatch.remove() else dispatch.set(previous)
                }
            },
            hintMethod to object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get() || p.hasThrowable() || !pluginTrusted) return
                    val f = dispatch.get() ?: return
                    val intent = p.args.getOrNull(0) as? Intent ?: return
                    if (!exactFire(intent) || f.intent != null) return
                    f.intent = intent
                    if (remember(f.request)) emit(f.request, Phase.HOST_REQUEST, Outcome.OBSERVED, now() - f.entered)
                }
            },
            e0 to object : XC_MethodHook(de.robv.android.xposed.callbacks.XCallback.PRIORITY_LOWEST) {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get()) return
                    val f = dispatch.get() ?: return
                    val intent = f.intent ?: return
                    val key = p.args.getOrNull(0) as? String ?: return
                    val seconds = p.args.getOrNull(1) as? Int ?: return
                    if (find(f.request.id) !== f.request || key != "Plugin${f.request.id}" || f.service !== p.thisObject) return
                    p.setObjectExtra("an_req", f.request)
                    p.setObjectExtra("an_original_sec", seconds)
                    try {
                        val old = intent.getBundleExtra(HostTimeoutTransaction.HINTS)
                        @Suppress("DEPRECATION") val value = old?.get(HostTimeoutTransaction.HINT_TIMEOUT) as? Int
                        val observed = policy
                        val decision = HostTimeoutTransaction.evaluate(observed.cached, now(), f.request.id, key, seconds, value,
                            exactFire(intent), true, waiting(p.thisObject, key) != false, observed.reason)
                        p.setObjectExtra("an_policy_reason", decision.reason)
                        val plan = decision.plan ?: return
                        // Do not act on a superseded policy or an unavailable hint.
                        if (old == null || policy !== observed || observed.cached?.fresh(now()) != true) {
                            p.setObjectExtra("an_policy_reason", Outcome.CACHE_STALE); return
                        }
                        val copy = Bundle(old).apply { putInt(HostTimeoutTransaction.HINT_TIMEOUT, plan.effectiveHintMs) }
                        // No new bundle key, no Tasker task persistence change. Both edits are in this synchronous frame.
                        p.setObjectExtra("an_changed", ChangedHint(intent, old, plan))
                        intent.putExtra(HostTimeoutTransaction.HINTS, copy)
                        p.args[1] = plan.effectiveSeconds
                    } catch (_: Exception) {
                        p.setObjectExtra("an_policy_reason", Outcome.POLICY_ERROR)
                        val changed = p.getObjectExtra("an_changed") as? ChangedHint
                        if (changed != null) {
                            try { changed.intent.putExtra(HostTimeoutTransaction.HINTS, changed.old) } catch (_: Exception) { }
                            p.args[1] = seconds
                            p.setObjectExtra("an_changed", null)
                        }
                    }
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    val req = p.getObjectExtra("an_req") as? Request ?: return
                    val key = "Plugin${req.id}"
                    val changed = p.getObjectExtra("an_changed") as? ChangedHint
                    val registered = !p.hasThrowable() && waiting(p.thisObject, key) == true && deadline(p.thisObject, key) != null
                    if (!registered && changed != null) try {
                        changed.intent.putExtra(HostTimeoutTransaction.HINTS, changed.old)
                    } catch (_: Exception) { }
                    val original = p.getObjectExtra("an_original_sec") as? Int
                    val effective = p.args.getOrNull(1) as? Int
                    val observed = if (registered && original != null && effective != null)
                        TraceProtocol.Timeout(original, effective).takeIf { it.valid() } else null
                    emit(req, Phase.HOST_POLICY, (p.getObjectExtra("an_policy_reason") as? Outcome) ?: Outcome.POLICY_ERROR)
                    trace.event(Phase.HOST_DEADLINE, if (!registered) Outcome.WAIT_NOT_REGISTERED
                        else if (changed != null && effective == changed.plan.effectiveSeconds) Outcome.EXTENDED
                        else if (changed == null) Outcome.UNCHANGED else Outcome.UNAVAILABLE,
                        req.seq, hostId = req.id, timeout = observed)
                }
            },
            send to object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get()) return
                    val f = dispatch.get() ?: return
                    if (f.service !== p.thisObject || f.intent !== p.args.getOrNull(0) || find(f.request.id) !== f.request) return
                    f.submitted = true
                    p.setObjectExtra("an_req", f.request)
                    p.setObjectExtra("an_start", now())
                    emit(f.request, Phase.HOST_SUBMIT, Outcome.OBSERVED)
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    val req = p.getObjectExtra("an_req") as? Request ?: return
                    emit(req, Phase.HOST_SUBMIT_RETURN, TraceProtocol.exceptionKind(if (p.hasThrowable()) p.throwable else null),
                        now() - ((p.getObjectExtra("an_start") as? Long) ?: now()))
                }
            },
            v7 to object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get()) return
                    p.setObjectExtra("an_prev", expiry.get())
                    val key = p.args.getOrNull(0) as? String
                    val req = find(key?.takeIf { it.startsWith("Plugin") }?.removePrefix("Plugin")?.toIntOrNull())
                    val end = key?.let { deadline(p.thisObject, it) }
                    if (req != null && key == "Plugin${req.id}" && end != null && end <= System.currentTimeMillis()) expiry.set(req)
                    else expiry.remove()
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get()) return
                    val old = p.getObjectExtra("an_prev") as? Request
                    if (old == null) expiry.remove() else expiry.set(old)
                }
            },
            y6 to object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get() || p.hasThrowable()) return
                    val req = expiry.get() ?: return
                    val key = "Plugin${req.id}"
                    if (p.args.getOrNull(0) == key && waiting(p.thisObject, key) == false) {
                        synchronized(TaskerHostHooks) { req.expired = true }
                        emit(req, Phase.HOST_TIMEOUT, Outcome.DEADLINE_EXPIRED)
                    }
                }
            },
            m5 to object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get()) return
                    p.setObjectExtra("an_prev", callback.get())
                    val intent = p.args.getOrNull(0) as? Intent
                    val req = find(callbackId(intent))
                    if (req == null) callback.remove() else {
                        callback.set(Callback(req)); emit(req, Phase.HOST_CALLBACK_ENTER, Outcome.OBSERVED)
                    }
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get()) return
                    val f = callback.get()
                    if (f != null) emit(f.request, Phase.HOST_CALLBACK_RETURN,
                        if (p.hasThrowable()) TraceProtocol.exceptionKind(p.throwable)
                        else if (f.handled) Outcome.RETURNED
                        else if (synchronized(TaskerHostHooks) { f.request.expired }) Outcome.LATE_CALLBACK
                        else Outcome.NO_MATCHING_HANDLER)
                    val old = p.getObjectExtra("an_prev") as? Callback
                    if (old == null) callback.remove() else callback.set(old)
                }
            },
            l5 to object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!hooks.active.get()) return
                    val f = callback.get() ?: return
                    if (id(p.args.getOrNull(2)) != f.request.id) return
                    f.handled = true
                    p.setObjectExtra("an_req", f.request)
                    emit(f.request, Phase.HOST_RESULT_ENTER, Outcome.OBSERVED)
                    val variables = p.args.getOrNull(1) as? Bundle
                    @Suppress("DEPRECATION") val lengths = ResultLengthObservation.inspect { key -> variables?.get(key) }
                    if (lengths != null) trace.event(Phase.RESULT_LENGTHS, Outcome.OBSERVED,
                        f.request.seq, hostId = f.request.id, lengths = lengths)
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    val req = p.getObjectExtra("an_req") as? Request ?: return
                    val code = p.args.getOrNull(0) as? Int
                    emit(req, Phase.HOST_RESULT_RETURN, if (p.hasThrowable()) TraceProtocol.exceptionKind(p.throwable)
                        else if (code != null) TraceProtocol.classifyOrderedResult(true, code) else Outcome.UNAVAILABLE)
                }
            }
        )
        val worker = readSettings(context)
        try {
            hooks.install(specs)
            if (!hooks.active.get()) worker.interrupt()
            return hooks.active.get()
        } catch (failure: Throwable) {
            worker.interrupt(); throw failure
        }
    }

    private fun exactFire(i: Intent): Boolean = i.action == HostTimeoutTransaction.FIRE_ACTION &&
        i.component?.packageName == TraceProtocol.PLUGIN && i.component?.className == HostTimeoutTransaction.FIRE_RECEIVER
    private fun callbackId(intent: Intent?): Int? = try {
        val uri = intent?.data
        if (intent?.action != FINISH || uri?.scheme != "actionid") null else
            uri.schemeSpecificPart?.takeIf { it.length <= 10 && it.all { c -> c in '0'..'9' } }?.toIntOrNull()
    } catch (_: Exception) { null }
}
