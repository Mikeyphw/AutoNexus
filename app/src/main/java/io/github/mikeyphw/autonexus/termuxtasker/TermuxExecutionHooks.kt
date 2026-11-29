package io.github.mikeyphw.autonexus.termuxtasker

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.concurrent.atomic.AtomicBoolean
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Phase
import io.github.mikeyphw.autonexus.termuxtasker.TraceProtocol.Outcome

/** Observe only result-bearing executions attributed by Android to the verified plugin UID. */
object TermuxExecutionHooks {
    private val armed = AtomicBoolean(false)
    private val trace = ScopedRuntimeTrace(TraceProtocol.Process.TERMUX)
    private val hooks = ScopedHookSet()
    private const val ACTION = "com.termux.service_execute"
    private const val SERVICE = "com.termux.app.TermuxService"
    private data class Record(val seq: Long, val started: Long)
    private val records = LinkedHashMap<PendingIntent, Record>()
    private fun now() = SystemClock.elapsedRealtime()
    @Synchronized private fun record(pi: PendingIntent): Record {
        val existing = records[pi]
        if (existing != null && now() - existing.started in 0..7_200_000L) return existing
        val r = Record(trace.next(), now())
        records[pi] = r
        while (records.size > 256) records.remove(records.keys.first())
        return r
    }
    @Synchronized private fun finish(pi: PendingIntent) { records.remove(pi) }
    fun arm(load: XC_LoadPackage.LoadPackageParam) = armPinnedProcess(load, PinnedTargets.TERMUX, armed, trace, ::install)
    @Suppress("DEPRECATION")
    private fun install(context: Context, loader: ClassLoader): Boolean {
        if (!PinnedTargets.exact(context, PinnedTargets.PLUGIN)) {
            trace.event(Phase.INCOMPATIBLE, Outcome.UNAVAILABLE); return false
        }
        val pluginUid = PinnedTargets.uid(context, PinnedTargets.PLUGIN) ?: return false
        val service = Class.forName(SERVICE, false, loader)
        val command = Class.forName("com.termux.shared.shell.command.ExecutionCommand", false, loader)
        val config = Class.forName("com.termux.shared.shell.command.result.ResultConfig", false, loader)
        val utility = Class.forName("com.termux.shared.termux.plugins.TermuxPluginUtils", false, loader)
        val configField = command.getDeclaredField("resultConfig").apply { isAccessible = true; check(type == config) }
        val pendingField = config.getDeclaredField("resultPendingIntent").apply { isAccessible = true; check(type == PendingIntent::class.java) }
        fun trusted(pi: PendingIntent?): PendingIntent? = try {
            pi?.takeIf { it.creatorPackage == TraceProtocol.PLUGIN && it.creatorUid == pluginUid }
        } catch (_: Exception) { null }
        fun fromIntent(p: XC_MethodHook.MethodHookParam): PendingIntent? = try {
            val intent = p.args.getOrNull(0) as? Intent
            if (intent?.action != ACTION || intent.component?.packageName != PinnedTargets.TERMUX.pkg ||
                intent.component?.className != SERVICE) null
            else trusted(intent.getParcelableExtra("pendingIntent") as? PendingIntent)
        } catch (_: Exception) { null }
        fun fromCommand(p: XC_MethodHook.MethodHookParam): PendingIntent? = try {
            val obj = p.args.getOrNull(2)
            trusted(pendingField.get(configField.get(obj)) as? PendingIntent)
        } catch (_: Exception) { null }
        fun observe(before: Phase, after: Phase, terminal: Boolean = false,
                    source: (XC_MethodHook.MethodHookParam) -> PendingIntent?): XC_MethodHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (!hooks.active.get()) return
                val pi = source(p) ?: return
                val r = record(pi)
                p.setObjectExtra("an_pi", pi); p.setObjectExtra("an_record", r); p.setObjectExtra("an_start", now())
                trace.event(before, Outcome.OBSERVED, r.seq)
            }
            override fun afterHookedMethod(p: MethodHookParam) {
                val r = p.getObjectExtra("an_record") as? Record ?: return
                val start = p.getObjectExtra("an_start") as? Long ?: now()
                trace.event(after, TraceProtocol.exceptionKind(if (p.hasThrowable()) p.throwable else null),
                    r.seq, if (terminal) now() - r.started else now() - start)
                if (terminal) (p.getObjectExtra("an_pi") as? PendingIntent)?.let(::finish)
            }
        }
        val i = Int::class.javaPrimitiveType!!
        val start = service.getDeclaredMethod("onStartCommand", Intent::class.java, i, i).apply { check(returnType == i) }
        val execute = service.getDeclaredMethod("actionServiceExecute", Intent::class.java).apply { check(returnType == Void.TYPE) }
        val result = utility.getDeclaredMethod("processPluginExecutionCommandResult", Context::class.java,
            String::class.java, command).apply { check(returnType == Void.TYPE) }
        hooks.install(listOf(
            start to observe(Phase.TERMUX_START_ENTER, Phase.TERMUX_START_RETURN, source = ::fromIntent),
            execute to observe(Phase.TERMUX_EXEC_ENTER, Phase.TERMUX_EXEC_RETURN, source = ::fromIntent),
            result to observe(Phase.TERMUX_RESULT_ENTER, Phase.TERMUX_RESULT_RETURN, true, ::fromCommand)
        ))
        return hooks.active.get()
    }
}
