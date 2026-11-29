package io.github.mikeyphw.autonexus.termuxtasker

import android.app.Application
import android.content.Context
import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal class ScopedRuntimeTrace(private val process: TraceProtocol.Process) {
    private val count = AtomicInteger(0)
    private val seq = AtomicLong(0)
    private val instance = SystemClock.elapsedRealtime()
    fun next(): Long = seq.incrementAndGet()
    fun event(phase: TraceProtocol.Phase, outcome: TraceProtocol.Outcome,
              sequence: Long = 0, elapsed: Long = 0, hostId: Int? = null, timeout: TraceProtocol.Timeout? = null, lengths: ResultLengthObservation.Lengths? = null) {
        if (count.incrementAndGet() > TraceProtocol.MAX_EVENTS_PER_PROCESS) return
        try {
            XposedBridge.log(TraceProtocol.event(process, phase, outcome, sequence, elapsed,
                TraceProtocol.Clock(android.os.Process.myPid(), SystemClock.elapsedRealtime(),
                    System.currentTimeMillis(), instance), hostId, timeout, lengths))
        } catch (_: Throwable) { /* A trace failure cannot change the target's behavior. */ }
    }
}

/** Install a complete reviewed hook set or leave every hook disabled. */
internal class ScopedHookSet {
    val active = AtomicBoolean(false)
    private val handles = ArrayList<XC_MethodHook.Unhook>()
    fun install(specs: List<Pair<Method, XC_MethodHook>>) {
        try {
            for ((method, callback) in specs) handles += XposedBridge.hookMethod(method, callback)
            active.set(true)
        } catch (failure: Throwable) {
            active.set(false)
            for (handle in handles.asReversed()) try { handle.unhook() } catch (_: Throwable) { }
            handles.clear()
            throw failure
        }
    }
}

/** Cold-start measurement is retained even while exact binary verification runs in a worker. */
internal fun armPinnedProcess(load: XC_LoadPackage.LoadPackageParam, target: PinnedTargets.Target,
                             armed: AtomicBoolean, trace: ScopedRuntimeTrace,
                             install: (Context, ClassLoader) -> Boolean) {
    if (load.packageName != target.pkg || load.processName != target.pkg ||
        !armed.compareAndSet(false, true)) return
    try {
        XposedHelpers.findAndHookMethod(Application::class.java, "attach", Context::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.setObjectExtra("an_attach", SystemClock.elapsedRealtime())
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable()) return
                    val context = param.args.getOrNull(0) as? Context ?: return
                    if (context.packageName != target.pkg) return
                    val duration = SystemClock.elapsedRealtime() -
                        ((param.getObjectExtra("an_attach") as? Long) ?: SystemClock.elapsedRealtime())
                    trace.event(TraceProtocol.Phase.ATTACHED, TraceProtocol.Outcome.OBSERVED, elapsed = duration)
                    // Never hash an APK or contact a provider on the application's boot/dispatch thread.
                    Thread({
                        try {
                            val start = SystemClock.elapsedRealtime()
                            trace.event(TraceProtocol.Phase.ATTESTATION_BEGIN, TraceProtocol.Outcome.OBSERVED)
                            if (!PinnedTargets.exact(context, target)) {
                                trace.event(TraceProtocol.Phase.INCOMPATIBLE, TraceProtocol.Outcome.UNAVAILABLE)
                            } else {
                                trace.event(TraceProtocol.Phase.ATTESTATION_END, TraceProtocol.Outcome.OBSERVED, elapsed = SystemClock.elapsedRealtime() - start)
                                if (install(context, load.classLoader))
                                    trace.event(TraceProtocol.Phase.HOOKS_READY, TraceProtocol.Outcome.OBSERVED)
                                else trace.event(TraceProtocol.Phase.HOOK_UNAVAILABLE, TraceProtocol.Outcome.UNAVAILABLE)
                            }
                        } catch (_: Throwable) {
                            trace.event(TraceProtocol.Phase.HOOK_UNAVAILABLE, TraceProtocol.Outcome.UNAVAILABLE)
                        }
                    }, "AutoNexus-attest").apply { isDaemon = true; start() }
                }
            })
    } catch (_: Throwable) {
        trace.event(TraceProtocol.Phase.HOOK_UNAVAILABLE, TraceProtocol.Outcome.UNAVAILABLE)
    }
}
