package io.github.mikeyphw.autonexus.autonotification

import android.app.Application
import android.app.Notification
import android.content.Context
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.service.notification.NotificationListenerService
import android.text.Spanned
import android.text.style.*
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets
import io.github.mikeyphw.autonexus.termuxtasker.ScopedHookSet
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Stage
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Outcome
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Field
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Shape
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Input
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Event
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Budget

/** The original notification and editor remain authoritative. No hook writes args/results or invokes target actions. */
object AnHooks {
    private val target = AnIdentity.target
    private val armed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val hooks = ScopedHookSet()
    private val events = Budget(AnTrace.MAX_EVENTS + 1)
    private val listenerEvents = Budget(64)
    private val groups = Budget(AnTrace.MAX_EVENTS * 2)
    private val instance = SystemClock.elapsedRealtime()
    private val current = ThreadLocal<Int>()
    private val fields = listOf(Field.TITLE to Notification.EXTRA_TITLE, Field.TEXT to Notification.EXTRA_TEXT,
        Field.BIG_TITLE to Notification.EXTRA_TITLE_BIG, Field.BIG_TEXT to Notification.EXTRA_BIG_TEXT,
        Field.SUBTEXT to Notification.EXTRA_SUB_TEXT, Field.INFO to Notification.EXTRA_INFO_TEXT)
    private val types = listOf(StyleSpan::class.java, UnderlineSpan::class.java, StrikethroughSpan::class.java,
        ForegroundColorSpan::class.java, BackgroundColorSpan::class.java, RelativeSizeSpan::class.java,
        AbsoluteSizeSpan::class.java, TypefaceSpan::class.java, URLSpan::class.java)
    private val editorClasses = setOf("Block", "CancelNotification", "Channels", "ConditionTasker", "ConditionTaskerEvent",
        "HideNotificationIcons", "InterceptToastEvent", "MediaInfo", "NotificationInterceptActions", "NotificationInterceptReply",
        "NotificationInterceptTasker", "NotificationInterceptTaskerEvent", "NotificationQuery", "NotificationTable", "Notify",
        "NotifyButtons", "NotifyPublicVersionNotification", "ReplaceGmailNotifications", "Snooze", "Tile")
        .map { "com.joaomgcd.autonotification.activity.ActivityConfig$it" }.toSet()
    private const val EXTRA_GROUP = "autonexus.an.group"
    private const val EXTRA_PREVIOUS = "autonexus.an.previous"
    private const val EXTRA_INPUT = "autonexus.an.input"

    fun arm(load: XC_LoadPackage.LoadPackageParam) {
        // Only the reviewed normal application process, not other app or framework processes.
        if (load.packageName != target.pkg || load.processName != target.pkg || !armed.compareAndSet(false, true)) return
        try {
            XposedHelpers.findAndHookMethod(Application::class.java, "attach", Context::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.hasThrowable()) return
                        val context = param.args.getOrNull(0) as? Context ?: return
                        if (context.packageName != target.pkg || !started.compareAndSet(false, true)) return
                        try {
                            Thread({
                                try {
                                    if (!PinnedTargets.exact(context, target)) emit(Stage.INCOMPATIBLE, Outcome.UNKNOWN)
                                    else { install(load.classLoader); emit(Stage.READY, Outcome.OBSERVED) }
                                } catch (_: Throwable) { emit(Stage.UNAVAILABLE, Outcome.UNKNOWN) }
                            }, "AutoNexus-AN-attest").apply { isDaemon = true; start() }
                        } catch (_: Throwable) { emit(Stage.UNAVAILABLE, Outcome.UNKNOWN) }
                    }
                })
        } catch (_: Throwable) { emit(Stage.UNAVAILABLE, Outcome.UNKNOWN) }
    }

    private fun emit(stage: Stage, outcome: Outcome, group: Int = 0, field: Field = Field.NONE,
                     shape: Shape = Shape.NONE, mask: Int = 0, input: Input = Input.NONE) {
        try {
            val seq = events.next() ?: return
            val pid = android.os.Process.myPid()
            val uptime = SystemClock.elapsedRealtime()
            val e = if (seq == AnTrace.MAX_EVENTS + 1) Event(pid, instance, uptime, seq, 0, Stage.LIMIT, Outcome.UNKNOWN)
                else Event(pid, instance, uptime, seq, group, stage, outcome, field, shape, mask, input)
            if (e.valid()) XposedBridge.log(e.line())
        } catch (_: Throwable) { /* A diagnostic failure cannot affect target execution. */ }
    }
    private fun shape(value: CharSequence?): Pair<Shape, Int> = try {
        when {
            value == null -> Shape.ABSENT to 0
            value.isEmpty() -> Shape.EMPTY to 0
            value.length > AnTrace.MAX_TEXT -> Shape.OVERSIZE to 0
            value !is Spanned -> Shape.PLAIN to 0
            else -> {
                // No unbounded getSpans array; only presence of the nine reviewed span families.
                val length = value.length
                var mask = 0
                types.forEachIndexed { index, type ->
                    if (value.nextSpanTransition(0, length + 1, type) <= length) mask = mask or (1 shl index)
                }
                Shape.SPANNED to mask
            }
        }
    } catch (_: Throwable) { Shape.UNKNOWN to 0 }
    private fun snapshot(n: Notification?, stage: Stage, outcome: Outcome, group: Int) {
        // Only the original app's own build/post object, never listener payloads, actions or public/private content.
        for ((field, key) in fields) {
            if (events.exhausted()) break
            val observed = try { if (n == null) Shape.UNKNOWN to 0 else shape(n.extras?.getCharSequence(key)) }
                catch (_: Throwable) { Shape.UNKNOWN to 0 }
            emit(stage, outcome, group, field, observed.first, observed.second)
        }
    }
    private fun callback(stage: Stage, editor: Boolean = false) = object : XC_MethodHook() {
        override fun afterHookedMethod(param: MethodHookParam) {
            try {
                if (!hooks.active.get() || events.exhausted() || (editor && param.thisObject?.javaClass?.name !in editorClasses)) return
                if (stage in setOf(Stage.LISTENER_POSTED, Stage.LISTENER_REMOVED) && listenerEvents.next() == null) return
                emit(stage, if (param.hasThrowable()) Outcome.THREW else Outcome.RETURNED)
            } catch (_: Throwable) { }
        }
    }
    private fun buildCallback(post: Boolean) = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            try {
                if (!hooks.active.get() || events.exhausted()) return
                val group = groups.next() ?: return
                param.setObjectExtra(EXTRA_PREVIOUS, current.get())
                param.setObjectExtra(EXTRA_GROUP, group)
                current.set(group)
                // At K entry, the Notification is immediately before the original posting path.
                if (post) snapshot(param.args.getOrNull(1) as? Notification, Stage.POST, Outcome.OBSERVED, group)
            } catch (_: Throwable) { }
        }
        override fun afterHookedMethod(param: MethodHookParam) {
            val group = param.getObjectExtra(EXTRA_GROUP) as? Int ?: return
            try {
                if (hooks.active.get() && !events.exhausted()) snapshot(if (param.hasThrowable()) null else param.result as? Notification,
                    if (post) Stage.POST else Stage.BUILD, if (param.hasThrowable()) Outcome.THREW else Outcome.RETURNED, group)
            } catch (_: Throwable) { }
            finally { val previous = param.getObjectExtra(EXTRA_PREVIOUS) as? Int; if (previous == null) current.remove() else current.set(previous) }
        }
    }
    private fun htmlCallback() = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            try {
                if (!hooks.active.get() || events.exhausted()) return
                val group = current.get() ?: groups.next() ?: return
                param.setObjectExtra(EXTRA_GROUP, group)
                param.setObjectExtra(EXTRA_INPUT, AnTrace.input(param.args.getOrNull(0) == true, param.args.getOrNull(1) as? String))
            } catch (_: Throwable) { }
        }
        override fun afterHookedMethod(param: MethodHookParam) {
            try {
                if (!hooks.active.get() || events.exhausted()) return
                val group = param.getObjectExtra(EXTRA_GROUP) as? Int ?: return
                val input = param.getObjectExtra(EXTRA_INPUT) as? Input ?: return
                val value = if (param.hasThrowable()) Shape.UNKNOWN to 0 else shape(param.result as? CharSequence)
                emit(Stage.HTML, if (param.hasThrowable()) Outcome.THREW else Outcome.RETURNED,
                    group, Field.HTML, value.first, value.second, input)
            } catch (_: Throwable) { }
        }
    }
    private fun builderCallback(field: Field) = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            try {
                // Framework methods are observed only within the pinned app's synchronous build/post stack.
                if (!hooks.active.get() || events.exhausted()) return
                val group = current.get() ?: return
                val value = shape(param.args.getOrNull(0) as? CharSequence)
                emit(Stage.BUILDER_INPUT, Outcome.OBSERVED, group, field, value.first, value.second)
            } catch (_: Throwable) { }
        }
    }
    /** Resolve the complete pinned ABI before registering anything. Roll back partial registration. */
    private fun install(loader: ClassLoader) {
        fun cls(name: String) = Class.forName(name, false, loader)
        val info = cls("com.joaomgcd.common8.NotificationInfo")
        val listener = cls("com.joaomgcd.autonotification.service.ServiceNotificationIntercept")
        val editor = cls("com.joaomgcd.common.tasker.PreferenceActivitySingle")
        val intent = cls("com.joaomgcd.common.tasker.IntentTaskerPlugin")
        fun method(owner: Class<*>, name: String, result: Class<*>, static: Boolean = false, vararg args: Class<*>): Method =
            owner.getDeclaredMethod(name, *args).also { check(it.returnType == result && Modifier.isStatic(it.modifiers) == static) }
        val bool = Boolean::class.javaPrimitiveType!!
        val integer = Int::class.javaPrimitiveType!!
        val builder = Notification.Builder::class.java
        val bigText = Notification.BigTextStyle::class.java
        val text = CharSequence::class.java
        hooks.install(listOf(
            method(builder, "setContentTitle", builder, false, text) to builderCallback(Field.TITLE),
            method(builder, "setContentText", builder, false, text) to builderCallback(Field.TEXT),
            method(builder, "setSubText", builder, false, text) to builderCallback(Field.SUBTEXT),
            method(builder, "setContentInfo", builder, false, text) to builderCallback(Field.INFO),
            method(bigText, "setBigContentTitle", bigText, false, text) to builderCallback(Field.BIG_TITLE),
            method(bigText, "bigText", bigText, false, text) to builderCallback(Field.BIG_TEXT),
            method(info, "html", CharSequence::class.java, true, bool, String::class.java) to htmlCallback(),
            method(info, "Q", Notification::class.java, false, bool) to buildCallback(false),
            method(info, "K", Notification::class.java, false, integer, Notification::class.java, bool) to buildCallback(true),
            method(listener, "onListenerConnected", Void.TYPE) to callback(Stage.LISTENER_CONNECTED),
            method(listener, "onListenerDisconnected", Void.TYPE) to callback(Stage.LISTENER_DISCONNECTED),
            method(listener, "onNotificationPosted", Void.TYPE, false, StatusBarNotification::class.java) to callback(Stage.LISTENER_POSTED),
            method(listener, "onNotificationRemoved", Void.TYPE, false, StatusBarNotification::class.java) to callback(Stage.LISTENER_REMOVED),
            method(listener, "onNotificationRemoved", Void.TYPE, false, StatusBarNotification::class.java,
                NotificationListenerService.RankingMap::class.java, integer) to callback(Stage.LISTENER_REMOVED),
            method(editor, "getTaskerIntentFromValues", intent) to callback(Stage.EDITOR_SERIALIZE, true),
            method(editor, "setResultOkAndFinish", Void.TYPE, false, intent) to callback(Stage.EDITOR_RESULT, true)
        ))
    }
}
