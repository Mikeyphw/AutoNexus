package io.github.mikeyphw.autonexus.termuxtasker

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * TT-F0: pinned, read-only plugin-process observations.
 * The hooks NEVER call setResult/setThrowable or change Intent/Bundle/arguments.
 * Absence of a hook event is not proof that Tasker failed to dispatch an action.
 */
object ReadOnlyTraceHooks {
    private val processInstanceMs = SystemClock.elapsedRealtime()
    private val armed = AtomicBoolean(false)
    private val installed = AtomicBoolean(false)
    private val count = AtomicInteger(0)
    private val linkedCount = AtomicInteger(0)
    private val sequence = AtomicLong(0)
    private const val START = "an_tt_start"
    private const val SEQUENCE = "an_tt_seq"
    private const val ATTACH_START = "an_tt_attach_start"
    private const val HOST_ID = "an_tt_host_id"

    fun arm(load: XC_LoadPackage.LoadPackageParam) {
        if (load.packageName != TraceProtocol.PLUGIN || !armed.compareAndSet(false, true)) return
        val process = when (load.processName) {
            TraceProtocol.PLUGIN -> TraceProtocol.Process.EDITOR
            "com.termux.tasker:background" -> TraceProtocol.Process.BACKGROUND
            else -> return
        }
        try {
            XposedHelpers.findAndHookMethod(
                Application::class.java, "attach", Context::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        param.setObjectExtra(ATTACH_START, SystemClock.elapsedRealtime())
                    }
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val attachEnd = SystemClock.elapsedRealtime()
                        val context = param.args.getOrNull(0) as? Context ?: return
                        if (!TrustedTarget.inspect(context).supported) {
                            emit(process, TraceProtocol.Phase.INCOMPATIBLE, TraceProtocol.Outcome.UNAVAILABLE)
                            return
                        }
                        if (!installed.compareAndSet(false, true)) return
                        val attachStart = param.getObjectExtra(ATTACH_START) as? Long
                        val attachDuration = attachStart?.let { attachEnd - it } ?: 0L
                        emit(process, TraceProtocol.Phase.ATTACHED, TraceProtocol.Outcome.OBSERVED, elapsed = attachDuration)
                        installPinnedHooks(load.classLoader, process)
                    }
                },
            )
        } catch (_: Throwable) {
            emit(process, TraceProtocol.Phase.HOOK_UNAVAILABLE, TraceProtocol.Outcome.UNAVAILABLE)
        }
    }

    private fun installPinnedHooks(loader: ClassLoader, process: TraceProtocol.Process) {
        if (process == TraceProtocol.Process.BACKGROUND) {
            safeInstall(process) {
                XposedHelpers.findAndHookMethod(
                    "com.termux.tasker.FireReceiver", loader,
                    "onReceive", Context::class.java, Intent::class.java,
                    trace(process, TraceProtocol.Phase.RECEIVER_ENTER, TraceProtocol.Phase.RECEIVER_RETURN) { param ->
                        if (param.hasThrowable()) TraceProtocol.exceptionKind(param.throwable)
                        else {
                            val receiver = param.thisObject as? BroadcastReceiver
                            if (receiver == null) TraceProtocol.Outcome.UNAVAILABLE
                            else try {
                                TraceProtocol.classifyOrderedResult(receiver.isOrderedBroadcast, receiver.resultCode)
                            } catch (_: RuntimeException) { TraceProtocol.Outcome.UNAVAILABLE }
                        }
                    },
                )
            }
            safeInstall(process) {
                XposedHelpers.findAndHookMethod(
                    "com.termux.tasker.utils.PluginUtils", loader,
                    "sendExecuteIntentToExecuteService", Context::class.java,
                    BroadcastReceiver::class.java, Intent::class.java, Intent::class.java,
                    Boolean::class.javaPrimitiveType,
                    trace(process, TraceProtocol.Phase.DISPATCH_ENTER, TraceProtocol.Phase.DISPATCH_RETURN),
                )
            }
        } else {
            safeInstall(process) {
                XposedHelpers.findAndHookMethod(
                    "com.termux.tasker.PluginResultsService", loader,
                    "onHandleIntent", Intent::class.java,
                    trace(process, TraceProtocol.Phase.RESULT_SERVICE_ENTER, TraceProtocol.Phase.RESULT_SERVICE_RETURN),
                )
            }
            safeInstall(process) {
                XposedHelpers.findAndHookMethod(
                    "com.termux.tasker.utils.PluginUtils", loader,
                    "sendPendingResultToPluginHostApp", Context::class.java, Intent::class.java,
                    trace(process, TraceProtocol.Phase.RESULT_HELPER_ENTER, TraceProtocol.Phase.RESULT_HELPER_RETURN),
                )
            }
            safeInstall(process) {
                XposedHelpers.findAndHookMethod(
                    "com.termux.tasker.utils.TaskerPlugin\$Setting", loader,
                    "signalFinish", Context::class.java, Intent::class.java, Int::class.javaPrimitiveType,
                    Bundle::class.java,
                    trace(process, TraceProtocol.Phase.CALLBACK_ENTER, TraceProtocol.Phase.CALLBACK_RETURN) { param ->
                        if (param.hasThrowable()) TraceProtocol.exceptionKind(param.throwable)
                        else if (param.result == true) TraceProtocol.Outcome.CALLBACK_SENT_LOCAL
                        else TraceProtocol.Outcome.CALLBACK_FALSE
                    },
                )
            }
            // The enhanced editor is isolated to the already signer/version-gated
            // normal plugin process. Its failure never blocks the stock editor.
            safeInstall(process) { EnhancedEditorHooks.install(loader) }
        }
    }

    private fun safeInstall(process: TraceProtocol.Process, operation: () -> Unit) {
        try {
            operation()
        } catch (_: Throwable) {
            emit(process, TraceProtocol.Phase.HOOK_UNAVAILABLE, TraceProtocol.Outcome.UNAVAILABLE)
        }
    }

    private fun trace(
        process: TraceProtocol.Process,
        before: TraceProtocol.Phase,
        after: TraceProtocol.Phase,
        result: (XC_MethodHook.MethodHookParam) -> TraceProtocol.Outcome = {
            TraceProtocol.exceptionKind(if (it.hasThrowable()) it.throwable else null)
        },
    ): XC_MethodHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            val number = sequence.incrementAndGet()
            param.setObjectExtra(START, SystemClock.elapsedRealtime())
            param.setObjectExtra(SEQUENCE, number)
            val hostId = when (before) {
                TraceProtocol.Phase.RECEIVER_ENTER, TraceProtocol.Phase.CALLBACK_ENTER ->
                    ExistingHostId.fromFire(param.args.getOrNull(1) as? Intent)
                TraceProtocol.Phase.DISPATCH_ENTER -> ExistingHostId.fromFire(param.args.getOrNull(2) as? Intent)
                TraceProtocol.Phase.RESULT_SERVICE_ENTER -> ExistingHostId.fromResult(param.args.getOrNull(0) as? Intent)
                TraceProtocol.Phase.RESULT_HELPER_ENTER -> ExistingHostId.fromResult(param.args.getOrNull(1) as? Intent)
                else -> null
            }
            param.setObjectExtra(HOST_ID, hostId)
            emit(process, before, TraceProtocol.Outcome.OBSERVED, number, hostId = hostId)
            // The pinned signalFinish argument is the original outgoing variables Bundle.
            if (before == TraceProtocol.Phase.CALLBACK_ENTER && hostId != null) {
                val variables = param.args.getOrNull(3) as? Bundle
                @Suppress("DEPRECATION") val lengths = ResultLengthObservation.inspect { key -> variables?.get(key) }
                if (lengths != null && linkedCount.incrementAndGet() <= TraceProtocol.MAX_EVENTS_PER_PROCESS) try {
                    XposedBridge.log(TraceProtocol.event(process, TraceProtocol.Phase.RESULT_LENGTHS,
                        TraceProtocol.Outcome.OBSERVED, number, 0, TraceProtocol.Clock(android.os.Process.myPid(),
                            SystemClock.elapsedRealtime(), System.currentTimeMillis(), processInstanceMs), hostId, lengths = lengths))
                } catch (_: Throwable) { }
            }
        }

        override fun afterHookedMethod(param: MethodHookParam) {
            val number = (param.getObjectExtra(SEQUENCE) as? Long) ?: 0L
            val start = (param.getObjectExtra(START) as? Long) ?: SystemClock.elapsedRealtime()
            emit(process, after, result(param), number, SystemClock.elapsedRealtime() - start,
                param.getObjectExtra(HOST_ID) as? Int)
        }
    }

    private fun emit(process: TraceProtocol.Process, phase: TraceProtocol.Phase,
                     outcome: TraceProtocol.Outcome, id: Long = 0, elapsed: Long = 0, hostId: Int? = null) {
        if (count.incrementAndGet() > TraceProtocol.MAX_EVENTS_PER_PROCESS) return
        val clock = TraceProtocol.Clock(android.os.Process.myPid(), SystemClock.elapsedRealtime(),
            System.currentTimeMillis(), processInstanceMs)
        try {
            XposedBridge.log(TraceProtocol.event(process, phase, outcome, id, elapsed, clock))
            // Preserve original v1 collector compatibility; linked v2 is separately bounded.
            if (hostId != null && linkedCount.incrementAndGet() <= TraceProtocol.MAX_EVENTS_PER_PROCESS)
                XposedBridge.log(TraceProtocol.event(process, phase, outcome, id, elapsed, clock, hostId))
        } catch (_: Throwable) { }
    }
}
