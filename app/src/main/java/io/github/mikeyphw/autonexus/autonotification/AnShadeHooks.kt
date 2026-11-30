package io.github.mikeyphw.autonexus.autonotification

import android.app.Application
import android.app.Notification
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.text.Spanned
import android.view.View
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Stage
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Outcome
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Field
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Shape
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Reason
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Event
import io.github.mikeyphw.autonexus.autonotification.AnTrace.Budget
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets
import io.github.mikeyphw.autonexus.termuxtasker.ScopedHookSet
import java.lang.reflect.Field as JavaField
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Exact reviewed AxionOS row boundary. Scope is explicit; mutation defaults to off. */
object AnShadeHooks {
    private const val ROW = "com.android.systemui.statusbar.notification.row."
    private const val WRAPPER = ROW + "wrapper."
    private const val MAX_ERRORS = 3
    private const val CACHE_MS = 7000L
    private val armed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val hooks = ScopedHookSet()
    private val faults = AtomicInteger()
    private val events = Budget(AnTrace.MAX_EVENTS + 1)
    private val groups = Budget(AnTrace.MAX_EVENTS * 2)
    private val instance = SystemClock.elapsedRealtime()
    private data class Permit(val uid: Int, val enabled: Boolean, val until: Long)
    @Volatile private var permit: Permit? = null
    private data class ApkState(val uid: Int, val path: String, val updated: Long)

    fun arm(load: XC_LoadPackage.LoadPackageParam) {
        val target = AnSystemIdentity.target
        if (load.packageName != target.pkg || load.processName != target.pkg || !armed.compareAndSet(false, true)) return
        if (!AnSystemIdentity.compatibleBuild()) { emit(Stage.SHADE_UNAVAILABLE, Outcome.UNKNOWN); return }
        try {
            XposedHelpers.findAndHookMethod(Application::class.java, "attach", Context::class.java, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable()) return
                    val context = param.args.getOrNull(0) as? Context ?: return
                    if (context.packageName != target.pkg || !started.compareAndSet(false, true)) return
                    try {
                        Thread({
                            try {
                                if (!PinnedTargets.exact(context, target)) { emit(Stage.SHADE_UNAVAILABLE, Outcome.UNKNOWN); return@Thread }
                                val abi = Abi(load.classLoader)
                                // Hash and binder operations occur only on this worker or the periodic worker.
                                val verified = AtomicBoolean(false)
                                var previous: ApkState? = null
                                fun refresh() {
                                    try {
                                        val info = context.packageManager.getPackageInfo(AnIdentity.target.pkg, 0)
                                        val app = info.applicationInfo ?: error("Missing package")
                                        val state = ApkState(app.uid, app.sourceDir, info.lastUpdateTime)
                                        if (previous != state || !verified.get()) {
                                            verified.set(false); permit = null
                                            verified.set(PinnedTargets.exact(context, AnIdentity.target)); previous = state
                                        }
                                        if (!verified.get() || PinnedTargets.uid(context, AnIdentity.target) != state.uid) { permit = null; return }
                                        val enabled = try {
                                            val provider = context.packageManager.resolveContentProvider(AnRestoreSettings.AUTHORITY, 0)
                                            if (provider?.packageName != AnRestoreSettings.MODULE || !provider.exported) false else {
                                                val reply = context.contentResolver.call(Uri.parse("content://${AnRestoreSettings.AUTHORITY}"), AnRestoreSettings.METHOD, null, null)
                                                AnRestoreSettings.decode(reply) == true
                                            }
                                        } catch (_: Throwable) { false }
                                        // Explicit LSPosed scope enables observation, not mutation. Invalid policy is false.
                                        permit = Permit(state.uid, enabled, SystemClock.elapsedRealtime() + CACHE_MS)
                                    } catch (_: Throwable) { permit = null }
                                }
                                hooks.install(listOf(abi.update to object : XC_MethodHook() {
                                    override fun afterHookedMethod(param: MethodHookParam) {
                                        if (!hooks.active.get() || param.hasThrowable() || faults.get() >= MAX_ERRORS) return
                                        try { observe(abi, param.thisObject ?: return) }
                                        catch (_: Throwable) {
                                            if (faults.incrementAndGet() == MAX_ERRORS) {
                                                hooks.active.set(false); permit = null; emit(Stage.SHADE_UNAVAILABLE, Outcome.UNKNOWN)
                                            }
                                        }
                                    }
                                }))
                                emit(Stage.SHADE_READY, Outcome.OBSERVED)
                                val executor = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "AutoNexus-AN-shade-policy").apply { isDaemon = true } }
                                executor.scheduleWithFixedDelay({ if (hooks.active.get()) refresh() else executor.shutdown() }, 0, 5, TimeUnit.SECONDS)
                            } catch (_: Throwable) { hooks.active.set(false); permit = null; emit(Stage.SHADE_UNAVAILABLE, Outcome.UNKNOWN) }
                        }, "AutoNexus-AN-shade-attest").apply { isDaemon = true; start() }
                    } catch (_: Throwable) { emit(Stage.SHADE_UNAVAILABLE, Outcome.UNKNOWN) }
                }
            })
        } catch (_: Throwable) { emit(Stage.SHADE_UNAVAILABLE, Outcome.UNKNOWN) }
    }
    private class Abi(private val loader: ClassLoader) {
        private fun cls(name: String) = Class.forName(name, false, loader)
        private fun field(owner: Class<*>, name: String, type: Class<*>): JavaField = owner.getDeclaredField(name).also {
            check(it.type == type && !Modifier.isStatic(it.modifiers)); it.isAccessible = true
        }
        private fun method(owner: Class<*>, name: String, type: Class<*>): Method = owner.getDeclaredMethod(name).also {
            check(it.returnType == type && !Modifier.isStatic(it.modifiers)); it.isAccessible = true
        }
        val content = cls(ROW + "NotificationContentView")
        val row = cls(ROW + "ExpandableNotificationRow")
        val wrapper = cls(WRAPPER + "NotificationViewWrapper")
        val template = cls(WRAPPER + "NotificationTemplateViewWrapper")
        val big = cls(WRAPPER + "NotificationBigTextTemplateViewWrapper")
        val floating = cls("com.android.internal.widget.ImageFloatingTextView")
        val entry = cls("com.android.systemui.statusbar.notification.collection.EntryAdapter")
        val bar = cls("com.android.systemui.plugins.statusbar.StatusBarStateController")
        val active = cls(ROW + "ActivatableNotificationView")
        private val bool = Boolean::class.javaPrimitiveType!!
        private val integer = Int::class.javaPrimitiveType!!
        val update = method(content, "onNotificationUpdated\$1", Void.TYPE)
        val sbn = field(content, "mSbn", StatusBarNotification::class.java)
        val containing = field(content, "mContainingNotification", row)
        val privateLayout = field(row, "mPrivateLayout", content)
        val publicLayout = field(row, "mPublicLayout", content)
        val sensitive = field(row, "mSensitive", bool)
        val hidden = field(row, "mSensitiveHiddenInGeneral", bool)
        val showingPublic = field(row, "mShowingPublic", bool)
        val hiddenHeight = field(row, "mHideSensitiveForIntrinsicHeight", bool)
        val groupChild = field(content, "mIsChildInGroup", bool)
        val summary = field(row, "mIsSummaryWithChildren", bool)
        val bundle = field(row, "mIsBundle", bool)
        val noBackground = field(row, "mShowNoBackground", bool)
        val entryAdapter = field(row, "mEntryAdapter", entry)
        val getSbn = method(entry, "getSbn", StatusBarNotification::class.java)
        val barController = field(row, "mStatusBarStateController", bar)
        // getState may be inherited from the platform plugin interface; exact signature is required.
        val getState = bar.getMethod("getState").also { check(it.returnType == integer && !Modifier.isStatic(it.modifiers)) }
        val opaque = method(active, "isBackgroundOpaque", bool)
        val transparent = method(row, "usesTransparentBackground", bool)
        val backgroundTint = field(active, "mCurrentBackgroundTint", integer)
        val contracted = field(content, "mContractedWrapper", wrapper)
        val expanded = field(content, "mExpandedWrapper", wrapper)
        val contractedChild = field(content, "mContractedChild", View::class.java)
        val expandedChild = field(content, "mExpandedChild", View::class.java)
        val root = field(wrapper, "mView", View::class.java)
        val title = field(template, "mTitle", TextView::class.java)
        val text = field(template, "mText", TextView::class.java)
        val bigText = field(big, "mBigtext", floating)
    }
    private fun observe(a: Abi, content: Any) {
        if (Build.VERSION.SDK_INT < 29) return // StatusBarNotification.getUid is public from API 29.
        val p = permit ?: return
        if (SystemClock.elapsedRealtime() > p.until || Looper.myLooper() != Looper.getMainLooper()) return
        val sbn = a.sbn.get(content) as? StatusBarNotification ?: return
        if (sbn.packageName != AnIdentity.target.pkg || sbn.uid != p.uid || sbn.user != Process.myUserHandle()) return
        val row = a.containing.get(content) ?: return
        if (a.privateLayout.get(row) !== content || a.publicLayout.get(row) === content ||
            a.sensitive.getBoolean(row) || a.hidden.getBoolean(row) || a.showingPublic.getBoolean(row) || a.hiddenHeight.getBoolean(row) ||
            a.groupChild.getBoolean(content) || a.summary.getBoolean(row) || a.bundle.getBoolean(row)) return
        val entry = a.entryAdapter.get(row) ?: return
        if (a.getSbn.invoke(entry) !== sbn) return // stale, reused or ambiguous row
        val bar = a.barController.get(row) ?: return
        if (a.getState.invoke(bar) != 0) return // SHADE only; not KEYGUARD or SHADE_LOCKED
        val extras = sbn.notification.extras ?: return
        val style = extras.getString("android.template")
        if (style != null && style != "android.app.Notification\$BigTextStyle") return
        val bg = if (!a.noBackground.getBoolean(row) && a.opaque.invoke(row) == true && a.transparent.invoke(row) == false)
            a.backgroundTint.getInt(row).takeIf(AnSpanRestore::opaque) else null
        val group = groups.next() ?: 0
        fun apply(wrapperField: JavaField, childField: JavaField, expanded: Boolean) {
            val w = wrapperField.get(content) ?: return
            if (w.javaClass != a.template && w.javaClass != a.big) return
            val root = a.root.get(w) as? View ?: return
            if (root !== childField.get(content)) return
            fun field(ref: JavaField, key: String, name: Field) {
                val view = ref.get(w) as? TextView ?: return
                // The exact field has to be part of this very wrapper, not a stale child.
                var parent: Any? = view; var depth = 0
                while (parent !== root && parent is View && depth++ < 32) parent = parent.parent
                if (parent !== root) return
                val source = extras.getCharSequence(key)
                val current = view.text
                snapshot(Stage.SYSTEM_RECEIVED, Outcome.OBSERVED, group, name, source)
                snapshot(Stage.SHADE_BEFORE, Outcome.OBSERVED, group, name, current)
                fun skip(reason: Reason) = snapshot(Stage.SHADE_SKIPPED, Outcome.UNKNOWN, group, name, current, reason)
                if (!p.enabled) { skip(Reason.POLICY_DISABLED); return }
                if (permit !== p || SystemClock.elapsedRealtime() > p.until) { skip(Reason.POLICY_STALE); return }
                val result = AnSpanRestore.evaluate(source, current, bg)
                val change = result.change
                if (change == null) { skip(result.reason); return }
                // Reapply only reviewed spans to the same text; never touch extras, visibility or actions.
                // A mutable TextView buffer can retain identity even when its characters changed.
                if (view.text !== current || !change.text.toString().contentEquals(view.text) ||
                    a.sbn.get(content) !== sbn || a.getSbn.invoke(entry) !== sbn ||
                    a.privateLayout.get(row) !== content || a.publicLayout.get(row) === content ||
                    a.sensitive.getBoolean(row) || a.hidden.getBoolean(row) || a.showingPublic.getBoolean(row) ||
                    a.hiddenHeight.getBoolean(row) || a.groupChild.getBoolean(content) ||
                    a.summary.getBoolean(row) || a.bundle.getBoolean(row) || a.getState.invoke(bar) != 0) {
                    skip(Reason.REBOUND); return
                }
                if (permit !== p || SystemClock.elapsedRealtime() > p.until) { skip(Reason.POLICY_STALE); return }
                view.text = change.text
                snapshot(Stage.SHADE_AFTER, Outcome.RETURNED, group, name, view.text, result.reason)
            }
            val bigTitle = expanded && extras.getCharSequence(Notification.EXTRA_TITLE_BIG) != null
            field(a.title, if (bigTitle) Notification.EXTRA_TITLE_BIG else Notification.EXTRA_TITLE, if (bigTitle) Field.BIG_TITLE else Field.TITLE)
            if (expanded && w.javaClass == a.big && extras.getCharSequence(Notification.EXTRA_BIG_TEXT) != null)
                field(a.bigText, Notification.EXTRA_BIG_TEXT, Field.BIG_TEXT)
            else field(a.text, Notification.EXTRA_TEXT, Field.TEXT)
        }
        apply(a.contracted, a.contractedChild, false)
        apply(a.expanded, a.expandedChild, true)
    }
    private fun snapshot(stage: Stage, outcome: Outcome, group: Int, field: Field, value: CharSequence?, reason: Reason = Reason.NONE) {
        if (group == 0) return
        val shape = when {
            value == null -> Shape.ABSENT
            value.isEmpty() -> Shape.EMPTY
            value.length > AnTrace.MAX_TEXT -> Shape.OVERSIZE
            value is Spanned -> Shape.SPANNED
            else -> Shape.PLAIN
        }
        emit(stage, outcome, group, field, shape, if (shape == Shape.SPANNED) AnSpanRestore.mask(value) else 0, reason,
            if (stage == Stage.SHADE_BEFORE) AnSpanRestore.visibleRepresentation(value) else null)
    }
    private fun emit(stage: Stage, outcome: Outcome, group: Int = 0, field: Field = Field.NONE, shape: Shape = Shape.NONE, mask: Int = 0, reason: Reason = Reason.NONE, representation: String? = null) {
        try {
            val seq = events.next() ?: return
            val e = if (seq == AnTrace.MAX_EVENTS + 1) Event(Process.myPid(), instance, SystemClock.elapsedRealtime(), seq, 0, Stage.LIMIT, Outcome.UNKNOWN)
                else Event(Process.myPid(), instance, SystemClock.elapsedRealtime(), seq, group, stage, outcome, field, shape, mask, reason = reason, representation = representation)
            if (e.valid()) XposedBridge.log(e.line())
        } catch (_: Throwable) { }
    }
}
