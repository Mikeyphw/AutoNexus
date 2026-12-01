package io.github.mikeyphw.autonexus.autonotification

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.preference.PreferenceActivity
import android.preference.Preference
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.service.quicksettings.TileService
import android.view.Menu
import android.view.MenuItem
import android.view.accessibility.AccessibilityEvent
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets
import io.github.mikeyphw.autonexus.termuxtasker.ScopedHookSet
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Separate exact-package hook family. Failure never disables the existing HTML observer/repair. */
@Suppress("DEPRECATION")
internal object AnFullHooks {
    private val armed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val editorHooks = ScopedHookSet()
    private val presetTransferHooks = ScopedHookSet()
    private val testHooks = ScopedHookSet()
    private val tableTestHooks = ScopedHookSet()
    private val testTagHooks = ScopedHookSet()
    private const val TEST_TAG_FRAME = "autonexus.an.native.test.tag.v1"
    private const val TEST_TICKET = "autonexus.an.native.test.v1"
    private val healthHooks = ScopedHookSet()
    private val toastHooks = ScopedHookSet()
    private val tileHooks = ScopedHookSet()
    private val matchingHooks = ScopedHookSet()
    private val queryHooks = ScopedHookSet()
    private val queryProvenanceHooks = ScopedHookSet()
    private val queryTrace = AnQueryTrace()
    private val querySelectionHooks = ScopedHookSet()
    private val querySelection = AnQuerySelectionTrace()
    private val dispatchHooks = ScopedHookSet()
    private val queryMappingHooks = ScopedHookSet()
    private val queryFieldHooks = ScopedHookSet()
    private val queryFields = AnQueryFieldTrace()
    private val nestedExtras = AnNestedExtrasTrace()
    private val nestedExtrasHooks = ScopedHookSet()
    private val branchHooks = ScopedHookSet()
    private val branchTrace = AnQueryBranchTrace()
    private const val BRANCH_CALL = "autonexus.an.branch.call.v1"
    private const val EXTRAS_CONVERSION = "autonexus.an.extras.conversion.v1"
    private const val EXTRAS_ENCODE = "autonexus.an.extras.encode.v1"
    private const val JSON_PREVIEW_SAVE = "autonexus.an.query.preview.save.v1"
    private const val JSON_PREVIEW_FIRE = "autonexus.an.query.preview.fire.v2"
    private data class QuerySelector(val marker: String?, val json: Boolean)
    // DEX: R()/B() read the exact TextNames/GetAsJson values from this native Locale bundle.
    // No variable substitution, configuration mutation, or reading of other fields.
    private fun querySelector(receiver: Any?): QuerySelector? = try {
        val bundle=(receiver as? android.content.Intent)?.getBundleExtra("com.twofortyfouram.locale.intent.extra.BUNDLE") ?: error("missing native Query configuration")
        QuerySelector((bundle.get("TextNames") as? String)?.takeIf { it.length==40 }, bundle.get("GetAsJson") == true)
    } catch (_: Exception) { null }
    private const val JSON_PREVIEW_TICKET = "autonexus.an.query.preview.v1"
    private const val FIELD_FRAME = "autonexus.an.field.frame.v1"
    private const val FIELD_SCOPE = "autonexus.an.field.scope.v1"
    private const val FIELD_READ = "autonexus.an.field.read.v1"
    private const val FIELD_BUILD = "autonexus.an.field.build.v1"
    @Volatile private var queryAndroidField: java.lang.reflect.Field? = null
    private fun queryAndroidSource(receiver: Any?): Any? = try {
        val field = queryAndroidField
        if (field == null || receiver?.javaClass != field.declaringClass) null
        else field.get(receiver).takeIf { it?.javaClass == StatusBarNotification::class.java }
    } catch (_: Throwable) { null }

    private val actionOriginHooks = ScopedHookSet()
    @Volatile private var originalNotificationField: java.lang.reflect.Field? = null
    private const val SELECTION_FIRE = "autonexus.an.selection.fire.v1"
    private const val SELECTION_CALL = "autonexus.an.selection.call.v1"
    private const val SELECTION_FILL = "autonexus.an.selection.fill.v1"
    private const val DISPATCH_SELECTED = "autonexus.an.dispatch.selected.v1"
    private const val DISPATCH_CALL = "autonexus.an.dispatch.call.v1"
    private const val DISPATCH_SEND = "autonexus.an.dispatch.send.v1"
    private class QueryBinding(val query: Class<*>, val roster: Class<*>, val notification: Class<*>, val stored: java.lang.reflect.Field) {
        fun read(receiver: Any?): List<*>? = if (receiver?.javaClass == query) list(stored.get(receiver)) else null
        fun list(value: Any?): List<*>? = if (value?.javaClass == roster) value as List<*> else null
        fun member(value: Any) = value.javaClass == notification
    }
    @Volatile private var queryBinding: QueryBinding? = null
    private const val QUERY_FRAME = "autonexus.an.query.frame.v1"
    private val filterHooks = ScopedHookSet()
    private val comparisonHooks = ScopedHookSet()
    private val filterGateHooks = ScopedHookSet()
    private val ruleHooks = ScopedHookSet()
    private val actionResultHooks = ScopedHookSet()
    private val actionCorrelationHooks = ScopedHookSet()
    private val querySourceHooks = ScopedHookSet()
    private val actionTrace = AnActionTrace()
    private const val ACTION_FRAME = "autonexus.an.action.frame.v1"
    private const val ACTION_TICKET = "autonexus.an.action.ticket.v1"
    private val filterTrace = AnFilterTrace()
    private const val FILTER_FRAME = "autonexus.an.filter.frame.v1"
    private const val FILTER_TICKET = "autonexus.an.filter.ticket.v1"
    private val menuItems = WeakHashMap<MenuItem, java.lang.ref.WeakReference<PreferenceActivity>>()
    private const val MENU_ID = 0x00a90101
    val health = AnHealth { SystemClock.elapsedRealtime() }

    fun arm(load: XC_LoadPackage.LoadPackageParam) {
        val target = AnIdentity.target
        if (load.packageName != target.pkg || load.processName != target.pkg || !armed.compareAndSet(false, true)) return
        try {
            XposedHelpers.findAndHookMethod(Application::class.java, "attach", Context::class.java, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.hasThrowable()) return
                    val context = param.args.getOrNull(0) as? Context ?: return
                    if (context.packageName != target.pkg || !started.compareAndSet(false, true)) return
                    val application = param.thisObject as? Application ?: return
                    // Passive module-owned saved-state capture prevents a cold-start Activity from
                    // losing its opaque/encrypted draft witness while APK hashing runs off-main.
                    // No draft is decoded, no menu added and no native behavior changed before admission.
                    try { AnDraftLifecycle.observe(application) } catch (_: Throwable) { }
                    try {
                        Thread({
                            try {
                                if (PinnedTargets.exact(context, target) && AnEditorPolicy.requested(context)) {
                                    try {
                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            try { installEditor(load.classLoader); AnDraftLifecycle.install(application) }
                                            catch (_: Throwable) { AnDraftLifecycle.refuseStartup(application) }
                                        }
                                    } catch (_: Throwable) { }
                                    try { installHealth(load.classLoader) } catch (_: Throwable) { }
                                    try { android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        try { if (editorHooks.active.get()) installPresetTransfer(load.classLoader) } catch (_: Throwable) { }
                                        try { installNativeSemantics(load.classLoader) } catch (_: Throwable) { }
                                        try { installFilterGates(load.classLoader) } catch (_: Throwable) { }
                                        try { installStoredRuleObservers(load.classLoader) } catch (_: Throwable) { }
                                        try { installQuerySelection(load.classLoader) } catch (_: Throwable) { }
                                        try { installDispatchObservation(load.classLoader) } catch (_: Throwable) { }
                                        try { installQueryMapping(load.classLoader) } catch (_: Throwable) { }
                                        try { installActionOrigins(load.classLoader) } catch (_: Throwable) { }
                                        try { installQueryFields(load.classLoader) } catch (_: Throwable) { }
                                        try { installNestedExtras(load.classLoader) } catch (_: Throwable) { }
                                        try { installGetterBranches(load.classLoader) } catch (_: Throwable) { }
                                        try { if (editorHooks.active.get() && healthHooks.active.get()) installTest(load.classLoader) } catch (_: Throwable) { }
                                        try { if(testHooks.active.get()) installTableTest(load.classLoader) } catch (_: Throwable) { }
                                        try { if(testHooks.active.get()) installTestTag(load.classLoader) } catch (_: Throwable) { }
                                    } } catch (_: Throwable) { }
                                } else android.os.Handler(android.os.Looper.getMainLooper()).post { AnDraftLifecycle.refuseStartup(application) }
                            } catch (_: Throwable) { try { android.os.Handler(android.os.Looper.getMainLooper()).post { AnDraftLifecycle.refuseStartup(application) } } catch (_: Throwable) { } }
                        }, "AutoNexus-AN-editor-attest").apply { isDaemon = true; start() }
                    } catch (_: Throwable) { AnDraftLifecycle.refuseStartup(application) }
                }
            })
        } catch (_: Throwable) { }
    }

    private fun method(owner: Class<*>, name: String, returns: Class<*>, vararg args: Class<*>): Method =
        owner.getDeclaredMethod(name, *args).also { check(it.returnType == returns && !Modifier.isStatic(it.modifiers)) }

    private fun installEditor(loader: ClassLoader) {
        val owner = Class.forName("com.joaomgcd.common.billing.PreferenceActivitySingleInAppFullVersion", false, loader)
        check(PreferenceActivity::class.java.isAssignableFrom(owner))
        val bool = Boolean::class.javaPrimitiveType!!
        val base = Class.forName("com.joaomgcd.common.tasker.PreferenceActivitySingle", false, loader)
        check(base.isAssignableFrom(owner))
        val nativeIntent = Class.forName("com.joaomgcd.common.tasker.IntentTaskerPlugin", false, loader)
        val nativeCallback = Class.forName("com.joaomgcd.common.tasker.PreferenceActivitySingle\$DoDependendingOnPrefType", false, loader)
        val saveCallback = Class.forName("com.joaomgcd.common.tasker.PreferenceActivitySingle\$10", false, loader)
        check(nativeCallback.isAssignableFrom(saveCallback))
        // The original option handling (including original Save, license and permissions) is never replaced.
        // Exact APK DEX proves getTaskerIntentFromValues builds the object delivered through
        // setResultOkAndFinish (including deferred permission/warning callbacks).
        editorHooks.install(listOf(
            method(base, "finishWithTaskerIntent", bool) to object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!editorHooks.active.get()) return
                    try {
                        val activity = param.thisObject as? PreferenceActivity ?: return
                        if (AnEditorModel.family(activity.javaClass.name) == null) return
                        if (activity.isFinishing || activity.isDestroyed || AnDraftLifecycle.isNativeEditorRetired(activity)) {
                            if (AnDraftLifecycle.needsResultFence(activity)) param.result = true
                            return
                        }
                        // Native onKeyDown(BACK) directly returns this Boolean. A guarded Save is
                        // handled (true), not a signal to fall through to framework Back behavior.
                        if (AnEnhancedEditor.guardSave(activity)) {
                            if (AnDraftLifecycle.needsResultFence(activity)) AnDraftLifecycle.invalidateNativeResult(activity)
                            param.result = true
                        } else if (!AnDraftLifecycle.beginNativeSave(activity, param)) param.result = true
                    } catch (_: Throwable) {
                        val a = param.thisObject as? PreferenceActivity ?: return
                        if (AnDraftLifecycle.needsResultFence(a)) {
                            AnDraftLifecycle.invalidateNativeResult(a)
                            param.result = true
                        }
                    }
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? PreferenceActivity)?.let { AnDraftLifecycle.endNativeSave(it, param, param.hasThrowable()) }
                }
            },
            method(base, "doForPref", Preference::class.java, nativeCallback, nativeIntent, String::class.java) to object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!editorHooks.active.get()) return
                    val a = param.thisObject as? PreferenceActivity ?: return
                    if (!AnDraftLifecycle.hasActiveSaveFence(a) || param.args.getOrNull(0)?.javaClass != saveCallback) return
                    try {
                        AnDraftLifecycle.noteNativePreference(a, param.args.getOrNull(1)?.takeIf(nativeIntent::isInstance),
                            param.args.getOrNull(2) as? String, param.result as? Preference, param.hasThrowable())
                    } catch (_: Exception) { AnDraftLifecycle.invalidateNativeResult(a) }
                }
            },
            method(base, "getTaskerIntentFromValues", nativeIntent) to object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!editorHooks.active.get()) return
                    val a = param.thisObject as? PreferenceActivity ?: return
                    if (AnDraftLifecycle.hasActiveSaveFence(a)) AnDraftLifecycle.beginSerialization(a, param, runCatching { AnEnhancedEditor.nativeSaveFingerprint(a) }.getOrNull())
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!editorHooks.active.get()) return
                    val a = param.thisObject as? PreferenceActivity ?: return
                    if (AnEditorModel.family(a.javaClass.name) != null && AnDraftLifecycle.hasActiveSaveFence(a))
                        AnDraftLifecycle.captureNativeResult(a, param, param.result.takeIf { !param.hasThrowable() && nativeIntent.isInstance(it) && AnEnhancedEditor.nativeResultMatchesPlan(a, it) }, runCatching { AnEnhancedEditor.nativeSaveFingerprint(a) }.getOrNull(),
                            AnEnhancedEditor.nativeOutputFingerprint(a, param.result))
                }
            },
            method(base, "cancelAndFinish", Void.TYPE) to object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!editorHooks.active.get()) return
                    val a = param.thisObject as? PreferenceActivity ?: return
                    if (AnEditorModel.family(a.javaClass.name) != null && AnEnhancedEditor.guardNativeCancel(a)) {
                        AnDraftLifecycle.invalidateNativeResult(a); param.result = null; return
                    }
                    if (AnEditorModel.family(a.javaClass.name) != null && AnDraftLifecycle.needsResultFence(a))
                        AnDraftLifecycle.invalidateNativeResult(a)
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!editorHooks.active.get()) return
                    val a = param.thisObject as? PreferenceActivity ?: return
                    if (AnEditorModel.family(a.javaClass.name) != null && AnDraftLifecycle.needsResultFence(a) &&
                        !param.hasThrowable() && (a.isFinishing || a.isDestroyed)) AnDraftLifecycle.retireNativeEditor(a)
                }
            },
            method(base, "setResultOkAndFinish", Void.TYPE, nativeIntent) to object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!editorHooks.active.get()) return
                    val a = param.thisObject as? PreferenceActivity ?: return
                    if (AnEditorModel.family(a.javaClass.name) == null) return
                    if (a.isDestroyed || a.isFinishing || AnDraftLifecycle.isNativeEditorRetired(a)) {
                        if (AnDraftLifecycle.needsResultFence(a)) param.result = null
                        return
                    }
                    try {
                        if (AnEnhancedEditor.guardNativeResult(a, param.args.getOrNull(0))) param.result = null
                        else if (health.queryPreview.waitingFor(a)) {
                            // Guard already admitted the exact original serialized result. Store only the
                            // transient identity until the native completion callback; never generate it.
                            val result=param.args.getOrNull(0)
                            if(result!=null) param.setObjectExtra(JSON_PREVIEW_SAVE,result)
                        }
                    } catch (_: Throwable) {
                        if (!AnDraftLifecycle.resultAllowed(a, param.args.getOrNull(0), null)) { AnDraftLifecycle.rejectNativeResult(a, param.args.getOrNull(0)); param.result = null }
                    }
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val a=param.thisObject as? PreferenceActivity ?: return
                        if(!health.queryPreview.waitingFor(a)) return
                        val result=param.getObjectExtra(JSON_PREVIEW_SAVE) ?: return
                        val config=querySelector(result)
                        health.queryPreview.saved(a,config?.marker,config?.json==true,editorHooks.active.get() && !param.hasThrowable() && a.isFinishing && result===param.args.getOrNull(0))
                    } catch (_: Throwable) { }
                }
            },
            method(owner, "onCreateOptionsMenu", bool, Menu::class.java) to object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!editorHooks.active.get() || param.hasThrowable() || param.result != true) return
                    try {
                        val activity = param.thisObject as? PreferenceActivity ?: return
                        if (AnEditorModel.family(activity.javaClass.name) == null) return
                        val menu = param.args.getOrNull(0) as? Menu ?: return
                        if (menu.findItem(MENU_ID) != null || activity.preferenceScreen == null) return
                        val item = menu.add(Menu.NONE, MENU_ID, Menu.NONE, "AutoNexus · Enhanced editor")
                        synchronized(menuItems) { menuItems[item] = java.lang.ref.WeakReference(activity) }
                    } catch (_: Throwable) { }
                }
            },
            method(owner, "onOptionsItemSelected", bool, MenuItem::class.java) to object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!editorHooks.active.get()) return
                    try {
                        val activity = param.thisObject as? PreferenceActivity ?: return
                        val item = param.args.getOrNull(0) as? MenuItem ?: return
                        if (item.itemId != MENU_ID || synchronized(menuItems) { menuItems[item]?.get() } !== activity ||
                            AnEditorModel.family(activity.javaClass.name) == null) return
                        // Consume only the module-created menu item, even if opening fails.
                        param.result = true
                        if (!activity.isFinishing && !activity.isDestroyed) AnEnhancedEditor.open(activity, health)
                    } catch (_: Throwable) { }
                }
            }
        ))
    }

    private fun installPresetTransfer(loader: ClassLoader) {
        val owner = Class.forName("com.joaomgcd.autonotification.activity.ActivityConfigNotify", false, loader)
        check(PreferenceActivity::class.java.isAssignableFrom(owner))
        val int = Int::class.javaPrimitiveType!!
        presetTransferHooks.install(listOf(method(owner, "onActivityResult", Void.TYPE, int, int, android.content.Intent::class.java) to object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!presetTransferHooks.active.get()) return
                try {
                    val a = param.thisObject as? PreferenceActivity ?: return
                    val request = param.args.getOrNull(0) as? Int ?: return
                    val result = param.args.getOrNull(1) as? Int ?: return
                    if (AnPresetTransfer.result(a, request, result, param.args.getOrNull(2) as? android.content.Intent)) param.result = null
                } catch (_: Throwable) { }
            }
        }))
        if (presetTransferHooks.active.get()) AnPresetTransfer.enable()
    }

    private fun installTest(loader: ClassLoader) {
        val owner = Class.forName("com.joaomgcd.common8.NotificationInfo", false, loader)
        val notification = android.app.Notification::class.java
        val id = method(owner, "getId", String::class.java)
        testHooks.install(listOf(method(owner, "K", notification, Int::class.javaPrimitiveType!!, notification, Boolean::class.javaPrimitiveType!!) to object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!testHooks.active.get()) return
                try {
                    if(testTagHooks.active.get()) AnNativeTest.enterPost(param.thisObject)?.let { param.setObjectExtra(TEST_TAG_FRAME, it) }
                    if (param.args.getOrNull(2) != false) return
                    val candidate = AnNativeTest.candidate(param.args.getOrNull(0) as? Int ?: return) ?: return
                    val ticket = AnNativeTest.begin(candidate, id.invoke(param.thisObject), param.args.getOrNull(1) as? android.app.Notification, param.args.getOrNull(2),param.thisObject) ?: return
                    param.setObjectExtra(TEST_TICKET, ticket)
                    val frame = param.getObjectExtra(TEST_TAG_FRAME) as? AnNativeTest.TagFrame ?: return
                    if (!ticket.fixture.isolate) return
                    val binding = testTagBinding ?: return
                    if (param.thisObject?.javaClass !== binding.first.declaringClass) return
                    val context = binding.first.invoke(param.thisObject) as? Context ?: return
                    if (context.packageName != AnIdentity.target.pkg) return
                    AnNativeTest.attachTag(frame, ticket, context.getSystemService(android.app.NotificationManager::class.java),
                        param.args.getOrNull(1) as? android.app.Notification, binding.second.invoke(param.thisObject))
                } catch (_: Throwable) { }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                // Always unwind the exact invocation, even when no fixture was admitted or K threw.
                (param.getObjectExtra(TEST_TAG_FRAME) as? AnNativeTest.TagFrame)?.let { frame ->
                    try { AnNativeTest.leavePost(frame, param.result, param.hasThrowable()) } catch (_: Throwable) { }
                }
                val ticket = param.getObjectExtra(TEST_TICKET) as? AnNativeTest.Ticket ?: return
                if (testHooks.active.get()) try { AnNativeTest.finish(ticket, param.hasThrowable(), param.result is android.app.Notification) } catch (_: Throwable) { }
            }
        }))
        if (testHooks.active.get()) AnNativeTest.enable()
    }

    @Volatile private var testTagBinding: Pair<Method, Method>? = null
    private fun installTestTag(loader: ClassLoader) {
        val owner = Class.forName("com.joaomgcd.common8.NotificationInfo", false, loader)
        val context = method(owner, "getContext", Context::class.java)
        val timeout = method(owner, "getTimeout", java.lang.Long::class.java)
        val tag = method(owner, "getTag", String::class.java)
        testTagHooks.install(listOf(tag to object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!testTagHooks.active.get() || param.hasThrowable()) return
                try { AnNativeTest.tagFor(param.thisObject, param.result)?.let { param.result = it } } catch (_: Throwable) { }
            }
        }))
        if (testTagHooks.active.get()) { testTagBinding = context to timeout; AnNativeTest.enableTag() }
    }

    private fun installTableTest(loader: ClassLoader) {
        val owner=Class.forName("com.joaomgcd.common8.NotificationInfo",false,loader)
        val table=Class.forName("com.joaomgcd.common8.NotificationInfoTable",false,loader)
        val builder=Class.forName("com.joaomgcd.common8.NotificationInfoTable$"+"b",false,loader)
        val id=method(owner,"getId",String::class.java)
        val create=table.getDeclaredMethod("getForTable",builder,Int::class.javaPrimitiveType!!,Array<String>::class.java,Array<String>::class.java,java.lang.Boolean::class.java)
        check(create.returnType==owner && Modifier.isStatic(create.modifiers) && Modifier.isPublic(create.modifiers))
        tableTestHooks.install(listOf(create to object: XC_MethodHook() {
            override fun afterHookedMethod(param:MethodHookParam) {
                if(!tableTestHooks.active.get() || param.hasThrowable()) return
                try {
                    val result=param.result ?: return
                    if(result.javaClass==owner && AnNativeTest.snapshot()?.fixture?.kind==AnNativeTest.Kind.TABLE)
                        AnNativeTest.tableBuilt(result,id.invoke(result))
                } catch (_:Throwable) { }
            }
        }))
        if(tableTestHooks.active.get()) AnNativeTest.enableTable()
    }

    private fun installHealth(loader: ClassLoader) {
        fun cls(name: String) = Class.forName(name, false, loader)
        fun observe(group: ScopedHookSet, action: (XC_MethodHook.MethodHookParam) -> Unit) = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (group.active.get() && !param.hasThrowable()) try { action(param) } catch (_: Throwable) { }
            }
        }
        // Independent failure domains. Missing optional hooks cannot disable listener observation.
        try {
            val listener = cls("com.joaomgcd.autonotification.service.ServiceNotificationIntercept")
            check(NotificationListenerService::class.java.isAssignableFrom(listener))
            val sbn = StatusBarNotification::class.java
            healthHooks.install(listOf(
                method(listener, "onListenerConnected", Void.TYPE) to observe(healthHooks) { p -> (p.thisObject as? NotificationListenerService)?.let(AnListenerInspection::connected); health.connection(AnHealth.Connection.CONNECTED) },
                method(listener, "onListenerDisconnected", Void.TYPE) to observe(healthHooks) { p -> (p.thisObject as? NotificationListenerService)?.let(AnListenerInspection::disconnected); health.connection(AnHealth.Connection.DISCONNECTED) },
                method(listener, "onDestroy", Void.TYPE) to observe(healthHooks) { p -> (p.thisObject as? NotificationListenerService)?.let(AnListenerInspection::disconnected); health.connection(AnHealth.Connection.DESTROYED) },
                method(listener, "onNotificationPosted", Void.TYPE, sbn) to observe(healthHooks) { p -> health.post(); AnNativeTest.listener(p.args.getOrNull(0) as? StatusBarNotification, false) },
                method(listener, "onNotificationRemoved", Void.TYPE, sbn, NotificationListenerService.RankingMap::class.java, Int::class.javaPrimitiveType!!) to observe(healthHooks) { p -> health.remove(); AnNativeTest.listener(p.args.getOrNull(0) as? StatusBarNotification, true) }
            ))
        } catch (_: Throwable) { }
        try {
            val toast = cls("com.joaomgcd.autonotification.service.ServiceToastIntercept")
            toastHooks.install(listOf(method(toast, "onAccessibilityEvent", Void.TYPE, AccessibilityEvent::class.java) to observe(toastHooks) { p ->
                if ((p.args.getOrNull(0) as? AccessibilityEvent)?.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) health.toast()
            }))
        } catch (_: Throwable) { }
        try {
            val tile = cls("M2.J")
            check(TileService::class.java.isAssignableFrom(tile))
            fun tileEvent(listening: Boolean?, click: Boolean) = observe(tileHooks) { p ->
                val service = p.thisObject as? TileService ?: return@observe
                val number = AnEditorModel.tileNumber(service.javaClass.name) ?: return@observe
                val state = if (listening == false) null else try { service.qsTile?.state } catch (_: Exception) { null }
                health.tile(number, listening, state, click)
            }
            tileHooks.install(listOf(
                method(tile, "onStartListening", Void.TYPE) to tileEvent(true, false),
                method(tile, "onStopListening", Void.TYPE) to tileEvent(false, false),
                method(tile, "onClick", Void.TYPE) to tileEvent(null, true)
            ))
        } catch (_: Throwable) { }
        try {
            val intercepted = cls("com.joaomgcd.autonotification.InterceptedNotification")
            val bool = Boolean::class.javaPrimitiveType!!
            matchingHooks.install(listOf("IntentInterceptNotification", "IntentNotificationInterceptActions", "IntentNotificationInterceptReply").map { name ->
                method(cls("com.joaomgcd.autonotification.intent.$name"), "matchesNotificationType", bool, intercepted) to observe(matchingHooks) { p ->
                    (p.result as? Boolean)?.let {
                        filterTrace.eventType(p.thisObject, p.args.getOrNull(0), it)
                        if (name == "IntentInterceptNotification") health.interceptMatch(it) else health.match(it)
                    }
                }
            })
        } catch (_: Throwable) { }
        // Exact aggregate filter boundary from the pinned DEX. Do not inspect the
        // notification or filter arguments, call the engine again, or infer delivery.
        try {
            val intercepted = cls("com.joaomgcd.autonotification.InterceptedNotification")
            val prefix = "com.joaomgcd.autonotification.intent."
            val roster = mapOf(
                cls(prefix + "IntentInterceptNotification") to AnHealth.FilterKind.INTERCEPT,
                cls(prefix + "IntentNotificationInterceptActions") to AnHealth.FilterKind.ACTION,
                cls(prefix + "IntentNotificationInterceptReply") to AnHealth.FilterKind.REPLY)
            // f0 is a private native string-comparison helper. Only the exact reviewed
            // invert getters mark its immediately following call; Query's unmarked calls
            // and app-list alternatives require their separate bounded gate observer.
            try {
                val bool = Boolean::class.javaPrimitiveType!!
                val comparisons = mutableListOf<Pair<Method, XC_MethodHook>>()
                comparisons += method(intercepted, "f0", bool, String::class.java, String::class.java, bool, bool, bool, bool) to object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!comparisonHooks.active.get() || !filterHooks.active.get()) return
                        try {
                            filterTrace.beginComparison(param.thisObject)?.let { ticket ->
                                try { param.setObjectExtra(FILTER_TICKET, ticket) }
                                catch (_: Throwable) { filterTrace.finishComparison(ticket, null) }
                            }
                        } catch (_: Throwable) { }
                    }
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val ticket = param.getObjectExtra(FILTER_TICKET) as? AnFilterTrace.Ticket ?: return
                            filterTrace.finishComparison(ticket, if (param.hasThrowable()) null else param.result as? Boolean)
                        } catch (_: Throwable) { }
                    }
                }
                val markers = mapOf("getInvertPackage" to AnFilterTrace.Criterion.PACKAGE, "getInvertApp" to AnFilterTrace.Criterion.APP,
                    "getInvertText" to AnFilterTrace.Criterion.TEXT, "getInvertCategoryName" to AnFilterTrace.Criterion.CATEGORY, "getInvertTitle" to AnFilterTrace.Criterion.TITLE)
                for (owner in roster.keys) {
                    for ((getter, criterion) in markers) comparisons += method(owner, getter, java.lang.Boolean::class.java) to object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!comparisonHooks.active.get() || !filterHooks.active.get() || param.hasThrowable() || param.result !is Boolean) return
                            try { filterTrace.mark(param.thisObject, criterion) } catch (_: Throwable) { }
                        }
                    }
                }
                comparisonHooks.install(comparisons)
            } catch (_: Throwable) { /* aggregate observation remains independently available */ }
            filterHooks.install(listOf(method(intercepted, "d0", Boolean::class.javaPrimitiveType!!, cls("F2.g"), cls("F2.h")) to object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!filterHooks.active.get() || !comparisonHooks.active.get()) return
                    try {
                        val filter = param.args.getOrNull(0)
                        val frame = filterTrace.enter(param.thisObject, filter, roster[filter?.javaClass], param.args.getOrNull(1))
                        try { param.setObjectExtra(FILTER_FRAME, frame) }
                        catch (_: Throwable) { filterTrace.leave(frame, null) }
                    } catch (_: Throwable) { }
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    try {
                        val result = if (param.hasThrowable()) null else param.result as? Boolean
                        (param.getObjectExtra(FILTER_FRAME) as? AnFilterTrace.Frame)?.let { frame ->
                            filterTrace.leave(frame, result)?.let(health::filterDetail)
                        }
                        if (!filterHooks.active.get() || result == null) return
                        val kind = roster[param.args.getOrNull(0)?.javaClass] ?: return
                        health.filterGate(kind, result)
                    } catch (_: Throwable) { }
                }
            }))
        } catch (_: Throwable) { }
        // Native result-only observation. Do not call these methods, inspect reply contents,
        // retry actions, read error messages, or treat success as target-app completion.
        try {
            val notification = cls("com.joaomgcd.autonotification.InterceptedNotification")
            val result = cls("com.joaomgcd.common.tasker.ActionFireResult")
            fun publicField(name: String, type: Class<*>) = result.getDeclaredField(name).also {
                check(it.type == type && Modifier.isPublic(it.modifiers) && !Modifier.isStatic(it.modifiers))
            }
            val bool = Boolean::class.javaPrimitiveType!!
            val success = publicField("success", bool)
            val cancelled = publicField("cancelled", bool)
            val errorCode = publicField("errorCode", String::class.java)
            fun staticMethod(name: String, vararg args: Class<*>): Method = notification.getDeclaredMethod(name, *args).also {
                check(it.returnType == result && Modifier.isPublic(it.modifiers) && Modifier.isStatic(it.modifiers))
            }
            fun callback(boundary: AnHealth.ActionBoundary) = object : XC_MethodHook() {
                private fun valid(param: MethodHookParam) = if (boundary == AnHealth.ActionBoundary.DIRECT_REPLY) param.thisObject?.javaClass == notification else param.thisObject == null
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!actionResultHooks.active.get() || !actionCorrelationHooks.active.get()) return
                    try {
                        val exact = boundary.takeIf { valid(param) }
                        val receiver = param.thisObject.takeIf { exact == AnHealth.ActionBoundary.DIRECT_REPLY }
                        val frame = actionTrace.enter(exact, namedIdentifier(exact, param), receiver, directOrigin(receiver))
                        try { param.setObjectExtra(ACTION_FRAME, frame) }
                        catch (_: Throwable) { actionTrace.leave(frame, AnHealth.ActionOutcome.UNKNOWN, null) }
                    } catch (_: Throwable) { }
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    val frame = param.getObjectExtra(ACTION_FRAME) as? AnActionTrace.Frame
                    if (!actionResultHooks.active.get() || !valid(param)) {
                        frame?.let { actionTrace.leave(it, AnHealth.ActionOutcome.UNKNOWN, null) }
                        return
                    }
                    val outcome = try {
                        val value = param.result
                        when {
                            param.hasThrowable() -> AnHealth.ActionOutcome.EXCEPTION
                            value == null || value.javaClass != result -> AnHealth.ActionOutcome.UNKNOWN
                            success.getBoolean(value) && !cancelled.getBoolean(value) -> AnHealth.ActionOutcome.SUCCESS
                            cancelled.getBoolean(value) -> AnHealth.ActionOutcome.CANCELLED
                            // Only classify fixed codes proven in the exact direct-reply helper.
                            boundary == AnHealth.ActionBoundary.DIRECT_REPLY -> when (errorCode.get(value)) {
                                "cancelled" -> AnHealth.ActionOutcome.CANCELLED
                                "noargs" -> AnHealth.ActionOutcome.NO_REMOTE_INPUT
                                else -> AnHealth.ActionOutcome.FAILED
                            }
                            else -> when (errorCode.get(value)) {
                                "notaskervalue" -> AnHealth.ActionOutcome.UNRESOLVED_VARIABLE
                                "noaction" -> AnHealth.ActionOutcome.NO_REGISTERED_ACTION
                                else -> AnHealth.ActionOutcome.FAILED
                            }
                        }
                    } catch (_: Throwable) { AnHealth.ActionOutcome.UNKNOWN }
                    try {
                        frame?.let { actionTrace.leave(it, outcome, param.result.takeIf { value -> !param.hasThrowable() && value?.javaClass == result }) }?.let(health::actionCorrelation)
                        health.actionResult(boundary, outcome)
                    } catch (_: Throwable) { }
                }
            }
            actionResultHooks.install(listOf(
                staticMethod("h", Context::class.java, String::class.java) to callback(AnHealth.ActionBoundary.ACTION),
                staticMethod("i", Context::class.java, String::class.java, String::class.java, bool) to callback(AnHealth.ActionBoundary.NAMED_REPLY),
                method(notification, "g0", result, String::class.java, bool) to callback(AnHealth.ActionBoundary.DIRECT_REPLY)
            ))
            health.actionObserverReady()
        } catch (_: Throwable) { }
        try {
            val query = cls("com.joaomgcd.autonotification.intent.IntentNotificationQuery")
            queryHooks.install(listOf(method(query, "fillLocalVarsAndValues", Void.TYPE, java.util.HashMap::class.java) to object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!queryHooks.active.get()) return
                    try {
                        val binding = queryBinding.takeIf { querySelectionHooks.active.get() }
                        if (binding != null) {
                            querySelection.consume(param.thisObject, binding.read(param.thisObject), SystemClock.elapsedRealtime(), binding::member)?.let {
                                param.setObjectExtra(SELECTION_FILL, it)
                            }
                        }
                    } catch (_: Throwable) { }
                    if (param.thisObject?.javaClass == query && health.queryPreview.observing()) {
                        val config=querySelector(param.thisObject)
                        val selection=param.getObjectExtra(SELECTION_FILL) as? AnQuerySelectionTrace.Consumption
                        health.queryPreview.begin(param.thisObject,config?.marker,config?.json==true,selection?.result?.complete==true)?.let { ticket ->
                            try { param.setObjectExtra(JSON_PREVIEW_TICKET,ticket) }
                            catch (_: Throwable) { health.queryPreview.complete(ticket,null) }
                        }
                    }
                    if (queryFieldHooks.active.get()) try {
                        val fieldFrame = queryFields.enter(param.args.getOrNull(0), param.thisObject?.javaClass == query,
                            param.getObjectExtra(SELECTION_FILL) as? AnQuerySelectionTrace.Consumption, ::queryAndroidSource)
                        try { param.setObjectExtra(FIELD_FRAME,fieldFrame) }
                        catch (_: Throwable) { queryFields.leave(fieldFrame,false,false,::queryAndroidSource) }
                    } catch (_: Throwable) { }
                    if (!queryProvenanceHooks.active.get()) return
                    try {
                        val frame = queryTrace.enter(param.args.getOrNull(0), param.thisObject?.javaClass == query, param.thisObject,
                            param.getObjectExtra(SELECTION_FILL) as? AnQuerySelectionTrace.Consumption)
                        try { param.setObjectExtra(QUERY_FRAME, frame) }
                        catch (_: Throwable) { queryTrace.leave(frame, false) }
                    } catch (_: Throwable) { }
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!queryHooks.active.get()) return
                    val previewTicket = try { param.getObjectExtra(JSON_PREVIEW_TICKET) as? AnQueryPreviewCapture.Ticket } catch (_: Throwable) { null }
                    try {
                        val exact = param.thisObject?.javaClass == query
                        val completed = exact && !param.hasThrowable()
                        val frame = param.getObjectExtra(QUERY_FRAME) as? AnQueryTrace.Frame
                        val provenance = try { frame?.let { queryTrace.leave(it, completed) } } catch (_: Throwable) { null }
                        val binding = queryBinding.takeIf { querySelectionHooks.active.get() }
                        val selected = try { if (completed && binding != null) querySelection.confirm(param.getObjectExtra(SELECTION_FILL) as? AnQuerySelectionTrace.Consumption,
                                binding.read(param.thisObject), true, binding::member) else null } catch (_: Throwable) { null }
                        val attributed = (param.getObjectExtra(FIELD_FRAME) as? AnQueryFieldTrace.Frame)?.let {
                            queryFields.leaveWithPreview(it,completed,selected?.boundToOutput == true,::queryAndroidSource,
                                previewTicket?.let { ticket -> { raw: String ->
                                    val config=querySelector(param.thisObject)
                                    health.queryPreview.complete(ticket,raw.takeIf { health.queryPreview.stillBound(ticket,param.thisObject,config?.marker,config?.json==true) })
                                } })
                        }
                        if (completed) {
                            val stable = if (selected?.boundToOutput == true) provenance else provenance?.copy(jsonSelectionBound = false,
                                routes = provenance.routes.map { it.copy(selectedSourceCalls = 0) })
                            (param.args.getOrNull(0) as? Map<*, *>)?.let { health.queryShape(it, stable, selected, attributed) }
                        }
                    } catch (_: Throwable) { }
                    finally { previewTicket?.let { health.queryPreview.complete(it,null) } }
                }
            }))
            // The output-map identity confines the array observer to the exact Query invocation.
            // JSON is only a route observation within that invocation, not a proof of returned content.
            try {
                val serializer = cls("com.joaomgcd.common.tasker.IntentTaskerPlugin")
                fun staticSerializer(name: String, returns: Class<*>, vararg args: Class<*>): Method =
                    serializer.getDeclaredMethod(name, *args).also {
                        check(it.returnType == returns && Modifier.isStatic(it.modifiers) && Modifier.isPublic(it.modifiers))
                    }
                queryProvenanceHooks.install(listOf(
                    staticSerializer("addArrayVariable", Void.TYPE, java.util.HashMap::class.java, String::class.java,
                        Array<String>::class.java, String::class.java, Int::class.javaObjectType) to object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!queryProvenanceHooks.active.get() || param.thisObject != null) return
                            try { queryTrace.array(param.args.getOrNull(0), param.args.getOrNull(1), param.args.getOrNull(2), !param.hasThrowable()) } catch (_: Throwable) { }
                            if (queryFieldHooks.active.get()) try { queryFields.arrayWritten(param.args.getOrNull(0),param.args.getOrNull(1),param.args.getOrNull(2),param.args.getOrNull(3),param.args.getOrNull(4),!param.hasThrowable()) } catch (_: Throwable) { queryFields.abort() }
                        }
                    },
                    staticSerializer("getLocalVarAndValuesJSON", String::class.java, Context::class.java,
                        String::class.java, Any::class.java) to object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!queryFieldHooks.active.get() || param.thisObject != null) return
                            try { queryFields.begin(AnQueryFieldTrace.Route.JSON,param.args.getOrNull(1),param.args.getOrNull(2))?.let { scope ->
                                try { param.setObjectExtra(FIELD_SCOPE,scope) } catch (_: Throwable) { queryFields.end(scope,null,false) }
                            } } catch (_: Throwable) { queryFields.abort() }
                        }
                        override fun afterHookedMethod(param: MethodHookParam) {
                            try { (param.getObjectExtra(FIELD_SCOPE) as? AnQueryFieldTrace.Scope)?.let { queryFields.end(it,param.result,!param.hasThrowable()) } } catch (_: Throwable) { queryFields.abort() }
                            if (!queryProvenanceHooks.active.get() || param.thisObject != null) return
                            try { queryTrace.json(param.args.getOrNull(1), !param.hasThrowable() && param.result is String, (param.result as? String).takeIf { !param.hasThrowable() }, param.args.getOrNull(2)) } catch (_: Throwable) { }
                        }
                    }
                ))
            } catch (_: Throwable) { }
        } catch (_: Throwable) { }
    }

    /** The pinned aggregate d0 branch operands; observe, never invoke native methods or change results.
     * This group is optional and independently rollback-safe; comparison and aggregate hooks survive. */
    private fun installFilterGates(loader: ClassLoader) {
        if (!filterHooks.active.get() || !comparisonHooks.active.get()) return
        fun cls(name: String) = Class.forName(name, false, loader)
        val prefix = "com.joaomgcd.autonotification."
        val notification = cls(prefix + "InterceptedNotification")
        val bool = Boolean::class.javaPrimitiveType!!
        val integer = Int::class.javaPrimitiveType!!
        val boxed = java.lang.Integer::class.java
        val flags = java.lang.Boolean::class.java
        fun observer(action: (XC_MethodHook.MethodHookParam) -> Unit) = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!filterGateHooks.active.get() || !filterHooks.active.get() || !comparisonHooks.active.get() || param.hasThrowable()) return
                try { action(param) } catch (_: Throwable) { }
            }
        }
        val specs = mutableListOf<Pair<Method, XC_MethodHook>>()
        val config = listOf(
            Triple("getId", String::class.java, AnFilterTrace.Gate.ID),
            Triple("getHasMediaSession", flags, AnFilterTrace.Gate.MEDIA),
            Triple("getIgnoreGroupSummary", flags, AnFilterTrace.Gate.IGNORE_GROUP),
            Triple("getIsGroupSummary", flags, AnFilterTrace.Gate.GROUP),
            Triple("getCategoryImportanceInt", ArrayList::class.java, AnFilterTrace.Gate.IMPORTANCE),
            Triple("getHasReplyAction", flags, AnFilterTrace.Gate.REPLY),
            Triple("getInterceptApps", ArrayList::class.java, AnFilterTrace.Gate.APP_LIST),
            Triple("getPriority", boxed, AnFilterTrace.Gate.PRIORITY))
        val filterInterface = cls("F2.g")
        for (name in listOf("IntentInterceptNotification", "IntentNotificationInterceptActions", "IntentNotificationInterceptReply")) {
            val owner = cls(prefix + "intent." + name)
            check(filterInterface.isAssignableFrom(owner))
            for ((getter, type, criterion) in config) specs += method(owner, getter, type) to observer { p ->
                filterTrace.config(p.thisObject, criterion, p.result)
            }
        }
        // Query is a context (F2.h), not a d0 filter (F2.g).
        val context = cls("F2.h")
        val query = cls(prefix + "intent.IntentNotificationQuery")
        check(context.isAssignableFrom(query) && !filterInterface.isAssignableFrom(query))
        specs += method(notification, "k0", bool, context) to observer { p ->
            filterTrace.context(p.thisObject, p.args.getOrNull(0), p.result as? Boolean)
            if (querySelectionHooks.active.get()) querySelection.groupGate(p.args.getOrNull(0), p.thisObject, p.result as? Boolean)
        }
        for ((name, type) in listOf("M" to integer, "S" to integer, "t" to bool, "a0" to bool,
                "W" to cls("p3.b"), "getChannelImportance" to String::class.java)) {
            specs += method(notification, name, type) to observer { p ->
                filterTrace.nativeValue(p.thisObject, name, p.result)
                if (name == "W" && dispatchHooks.active.get()) actionTrace.directInput(p.thisObject, p.result)
            }
        }
        val converter = cls("com.joaomgcd.common.Util").getDeclaredMethod("T1", String::class.java, boxed)
        check(converter.returnType == boxed && Modifier.isStatic(converter.modifiers) && Modifier.isPublic(converter.modifiers))
        specs += converter to observer { p ->
            if (p.thisObject == null) filterTrace.parsed(p.args.getOrNull(0), p.args.getOrNull(1), p.result)
        }
        val api = cls("com.joaomgcd.common8.a").getDeclaredMethod("e", integer)
        check(api.returnType == bool && Modifier.isStatic(api.modifiers) && Modifier.isPublic(api.modifiers))
        specs += api to observer { p ->
            if (p.thisObject == null) filterTrace.replyApi(p.args.getOrNull(0), p.result as? Boolean)
        }
        filterGateHooks.install(specs)
    }

    private fun installStoredRuleObservers(loader: ClassLoader) {
        fun cls(name: String) = Class.forName(name, false, loader)
        // The original static Block boundary checks its own active rule and native predicates.
        // The Snooze selector is a separate native predicate, not a stored database or execution result.
        try {
            val notification = cls("com.joaomgcd.autonotification.InterceptedNotification")
            val input = cls("com.joaomgcd.autonotification.snooze.json.InputSnooze")
            fun exact(owner: Class<*>, name: String, returns: Class<*>, vararg types: Class<*>): Method = owner.getDeclaredMethod(name,*types).also {
                check(it.returnType == returns && Modifier.isPublic(it.modifiers) && Modifier.isStatic(it.modifiers))
            }
            fun observe(boundary: AnHealth.RuleBoundary, first: Class<*>, second: Class<*>) = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!ruleHooks.active.get() || param.thisObject != null || param.args.size != 2 || !first.isInstance(param.args[0]) || !second.isInstance(param.args[1])) return
                    try { health.ruleDecision(boundary, if (param.hasThrowable()) null else param.result as? Boolean) } catch (_: Throwable) { }
                }
            }
            ruleHooks.install(listOf(
                exact(notification,"j0",Boolean::class.javaPrimitiveType!!,Context::class.java,StatusBarNotification::class.java) to observe(AnHealth.RuleBoundary.BLOCK,Context::class.java,StatusBarNotification::class.java),
                exact(cls("N2.c"),"a",java.lang.Boolean::class.java,input,notification) to observe(AnHealth.RuleBoundary.SNOOZE,input,notification)
            ))
            health.ruleObserverReady()
        } catch (_: Throwable) { /* stored-rule UI remains available; no inferred native result */ }
    }

    // Only the named wrapper/registry ID and the reply input object's identity are used transiently.
    private fun namedIdentifier(boundary: AnHealth.ActionBoundary?, p: XC_MethodHook.MethodHookParam): Any? =
        if (boundary == AnHealth.ActionBoundary.ACTION || boundary == AnHealth.ActionBoundary.NAMED_REPLY) p.args.getOrNull(1) as? String else null
    private fun correlationOperand(route: AnActionTrace.Route, p: XC_MethodHook.MethodHookParam): Any? =
        if (route == AnActionTrace.Route.REGISTRY) p.args.getOrNull(1) as? String else p.args.getOrNull(1)

    /** Observe the exact selection result stored by fire, then consume a one-use weak witness at fill.
     * No selection is run here; no criterion text or notification content is collected. */
    private fun installQuerySelection(loader: ClassLoader) {
        if (!queryHooks.active.get()) return
        fun cls(n: String) = Class.forName(n, false, loader)
        val query = cls("com.joaomgcd.autonotification.intent.IntentNotificationQuery")
        val notification = cls("com.joaomgcd.autonotification.InterceptedNotification")
        val roster = cls("w2.s"); val filter = cls("w2.m")
        val result = cls("com.joaomgcd.common.tasker.ActionFireResult")
        val bool = Boolean::class.javaPrimitiveType!!
        check(roster.superclass == ArrayList::class.java)
        fun field(owner: Class<*>, name: String, type: Class<*>, modifiers: Int) = owner.getDeclaredField(name).also {
            check(it.type == type && it.modifiers == modifiers); it.isAccessible = true
        }
        val binding = QueryBinding(query, roster, notification, field(query, "m", roster, 0))
        val owner = field(filter, "g", query, Modifier.PRIVATE)
        val filtering = field(filter, "f", bool, Modifier.PRIVATE)
        val fields = listOf("a" to AnQuerySelectionTrace.Criterion.APP_NAME, "b" to AnQuerySelectionTrace.Criterion.PACKAGE,
            "c" to AnQuerySelectionTrace.Criterion.TITLE, "d" to AnQuerySelectionTrace.Criterion.TEXT, "e" to AnQuerySelectionTrace.Criterion.INDEXED_TEXT)
            .map { (name, kind) -> field(filter, name, String::class.java, Modifier.PRIVATE) to kind }
        val appList = field(filter, "i", ArrayList::class.java, Modifier.PRIVATE)
        val reply = field(filter, "h", bool, Modifier.PRIVATE)
        val media = field(filter, "j", bool, Modifier.PRIVATE)
        queryBinding = binding
        try {
            querySelectionHooks.install(listOf(
                method(query, "fire", result) to object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (!querySelectionHooks.active.get()) return
                        try {
                            if(p.thisObject?.javaClass==query && health.queryPreview.observing()) {
                                val config=querySelector(p.thisObject)
                                health.queryPreview.fire(p.thisObject,config?.marker,config?.json==true)?.let { ticket ->
                                    try { p.setObjectExtra(JSON_PREVIEW_FIRE,ticket) }
                                    catch (_: Throwable) { health.queryPreview.fireFinished(ticket,p.thisObject,false) }
                                }
                            }
                            val frame = querySelection.enter(p.thisObject.takeIf { it?.javaClass == query })
                            try { p.setObjectExtra(SELECTION_FIRE, frame) }
                            catch (_: Throwable) { querySelection.leave(frame, null, false, SystemClock.elapsedRealtime(), binding::member) }
                        } catch (_: Throwable) { }
                    }
                    override fun afterHookedMethod(p: MethodHookParam) {
                        try {
                            val frame = p.getObjectExtra(SELECTION_FIRE) as? AnQuerySelectionTrace.Frame ?: return
                            val completed = querySelectionHooks.active.get() && !p.hasThrowable() && p.result?.javaClass == result
                            val stored = try { if (completed) binding.read(p.thisObject) else null } catch (_: Throwable) { null }
                            querySelection.leave(frame, stored, completed, SystemClock.elapsedRealtime(), binding::member)
                        } catch (_: Throwable) { }
                        finally {
                            try {
                                val preview=p.getObjectExtra(JSON_PREVIEW_FIRE) as? AnQueryPreviewCapture.Ticket
                                if(preview!=null) health.queryPreview.fireFinished(preview,p.thisObject,
                                    querySelectionHooks.active.get() && !p.hasThrowable() && p.result?.javaClass==result)
                            } catch (_: Throwable) { }
                        }
                    }
                },
                method(roster, "j", roster, Context::class.java, filter) to object : XC_MethodHook() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (!querySelectionHooks.active.get() || p.thisObject?.javaClass != roster) return
                        try {
                            val config = p.args.getOrNull(1)?.takeIf { it.javaClass == filter } ?: return
                            val criteria = fields.mapNotNull { (field, kind) -> kind.takeIf { field.get(config) != null } }.toMutableList()
                            val apps = appList.get(config)
                            if (apps?.javaClass == ArrayList::class.java && (apps as ArrayList<*>).isNotEmpty()) criteria += AnQuerySelectionTrace.Criterion.APP_LIST
                            if (reply.getBoolean(config)) criteria += AnQuerySelectionTrace.Criterion.REPLY
                            if (media.getBoolean(config)) criteria += AnQuerySelectionTrace.Criterion.MEDIA
                            val ticket = querySelection.begin(p.thisObject, owner.get(config), filtering.getBoolean(config), criteria) ?: return
                            try { p.setObjectExtra(SELECTION_CALL, ticket) } catch (_: Throwable) { querySelection.finish(ticket, null, binding::member) }
                        } catch (_: Throwable) { }
                    }
                    override fun afterHookedMethod(p: MethodHookParam) {
                        try {
                            val ticket = p.getObjectExtra(SELECTION_CALL) as? AnQuerySelectionTrace.Selection ?: return
                            querySelection.finish(ticket, binding.list(p.result.takeIf { !p.hasThrowable() }), binding::member)
                        } catch (_: Throwable) { }
                    }
                },
                method(roster, "h", roster) to object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        if (!querySelectionHooks.active.get() || p.thisObject?.javaClass != roster) return
                        try { querySelection.copied(p.thisObject, binding.list(p.result.takeIf { !p.hasThrowable() }), binding::member) } catch (_: Throwable) { }
                    }
                }
            ))
        } catch (failure: Throwable) { queryBinding = null; throw failure }
    }

    /** Observe only PendingIntent sends tied to the exact native selected action/reply input.
     * No send is initiated, no Intent contents inspected, no target completion inferred. */
    private fun installDispatchObservation(loader: ClassLoader) {
        if (!actionCorrelationHooks.active.get()) return
        fun cls(n: String) = Class.forName(n, false, loader)
        val prefix = "com.joaomgcd.autonotification."
        val action = cls(prefix + "f"); val namedReply = cls(prefix + "b"); val input = cls("p3.b")
        val result = cls("com.joaomgcd.common.tasker.ActionFireResult")
        val pending = android.app.PendingIntent::class.java
        val intent = android.content.Intent::class.java
        val integer = Int::class.javaPrimitiveType!!
        fun static(owner: Class<*>, name: String, vararg args: Class<*>): Method = owner.getDeclaredMethod(name, *args).also {
            check(it.returnType == Void.TYPE && Modifier.isStatic(it.modifiers) && Modifier.isPublic(it.modifiers))
        }
        fun selected(owner: Class<*>, name: String, args: Class<*>, isReply: Boolean) = method(owner,name,result,Context::class.java,args) to object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (!dispatchHooks.active.get() || p.thisObject?.javaClass != owner) return
                try { actionTrace.selected(p.thisObject, isReply, SystemClock.elapsedRealtime())?.let { frame ->
                    try { p.setObjectExtra(DISPATCH_SELECTED,frame) } catch (_: Throwable) { actionTrace.selectedDone(frame,null) }
                } } catch (_: Throwable) { }
            }
            override fun afterHookedMethod(p: MethodHookParam) {
                try { (p.getObjectExtra(DISPATCH_SELECTED) as? AnActionTrace.Frame)?.let { actionTrace.selectedDone(it,p.result.takeIf { v -> !p.hasThrowable() && v?.javaClass == result }) } } catch (_: Throwable) { }
            }
        }
        fun token(owner: Class<*>, name: String, isReply: Boolean) = method(owner,name,pending) to object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!dispatchHooks.active.get() || p.thisObject?.javaClass != owner) return
                try { actionTrace.pending(p.thisObject,p.result.takeIf { !p.hasThrowable() && pending.isInstance(it) },isReply) } catch (_: Throwable) { }
            }
        }
        fun send(vararg args: Class<*>) = method(pending,"send",Void.TYPE,*args) to object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (!dispatchHooks.active.get() || p.thisObject?.javaClass != pending) return
                try { actionTrace.send(p.thisObject,p.args.getOrNull(2))?.let { ticket ->
                    try { p.setObjectExtra(DISPATCH_SEND,ticket) } catch (_: Throwable) { actionTrace.sent(ticket,false) }
                } } catch (_: Throwable) { }
            }
            override fun afterHookedMethod(p: MethodHookParam) {
                try { (p.getObjectExtra(DISPATCH_SEND) as? AnActionTrace.SendTicket)?.let { actionTrace.sent(it,!p.hasThrowable()) } } catch (_: Throwable) { }
            }
        }
        fun prepared(owner: Class<*>, name: String) = static(owner,name,java.lang.reflect.Array.newInstance(owner,0).javaClass,intent,android.os.Bundle::class.java) to object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!dispatchHooks.active.get() || p.thisObject != null) return
                try { actionTrace.prepared(p.args.getOrNull(1),!p.hasThrowable()) } catch (_: Throwable) { }
            }
        }
        dispatchHooks.install(listOf(
            selected(action,"e",cls(prefix + "f\$b"),false), selected(namedReply,"f",cls(prefix + "b\$a"),true),
            token(action,"f",false), token(input,"d",true),
            static(cls("com.joaomgcd.common.i1"),"G0",pending) to object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!dispatchHooks.active.get() || p.thisObject != null) return
                    try { actionTrace.actionSend(p.args.getOrNull(0))?.let { frame ->
                        try { p.setObjectExtra(DISPATCH_CALL,frame) } catch (_: Throwable) { actionTrace.actionSendDone(frame) }
                    } } catch (_: Throwable) { }
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    try { (p.getObjectExtra(DISPATCH_CALL) as? AnActionTrace.Frame)?.let(actionTrace::actionSendDone) } catch (_: Throwable) { }
                }
            },
            send(), send(Context::class.java,integer,intent),
            send(Context::class.java,integer,intent,android.app.PendingIntent.OnFinished::class.java,android.os.Handler::class.java,String::class.java,android.os.Bundle::class.java),
            prepared(android.app.RemoteInput::class.java,"addResultsToIntent"), prepared(cls("androidx.core.app.n"),"b")
        ))
    }

    private fun directOrigin(receiver: Any?): Boolean = try {
        actionOriginHooks.active.get() && receiver != null && originalNotificationField?.get(receiver)?.javaClass == StatusBarNotification::class.java
    } catch (_: Throwable) { false }

    /** Bind selected registry object to a previously observed native notification/action slot,
     * without persisting an ID, package, title, notification or PendingIntent. */
    private fun installActionOrigins(loader: ClassLoader) {
        if (!dispatchHooks.active.get()) return
        fun cls(n: String) = Class.forName(n, false, loader)
        val prefix = "com.joaomgcd.autonotification."
        val notification = cls(prefix + "InterceptedNotification")
        val action = cls(prefix + "f"); val reply = cls(prefix + "b"); val base = cls(prefix + "g")
        fun field(owner: Class<*>, name: String, type: Class<*>, flags: Int) = owner.getDeclaredField(name).also {
            check(it.type == type && it.modifiers == flags); it.isAccessible = true
        }
        val source = field(notification,"u",StatusBarNotification::class.java,Modifier.PRIVATE)
        val id = field(base,"a",String::class.java,Modifier.PRIVATE)
        val names = (1..5).map { i -> Triple("getNotificationButton${i}Action", ('a' + i).toString(), AnActionTrace.OriginSlot.entries[i - 1]) } +
            listOf(Triple("getNotificationContentAction","k",AnActionTrace.OriginSlot.CONTENT),
                Triple("getNotificationDismissAction","l",AnActionTrace.OriginSlot.DISMISS),Triple("getNotificationReply","i",AnActionTrace.OriginSlot.REPLY))
        val specs = names.map { (name, cache, slot) ->
            val type = if (slot == AnActionTrace.OriginSlot.REPLY) reply else action
            val stored = field(notification,cache,type,0)
            method(notification,name,String::class.java) to object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!actionOriginHooks.active.get() || p.thisObject?.javaClass != notification || p.hasThrowable() || p.result !is String) return
                    try {
                        val selected = stored.get(p.thisObject)?.takeIf { it.javaClass == type } ?: return
                        // The exact getter returns g.c(), which returns this same field object.
                        if (id.get(selected) !== p.result) return
                        val original = source.get(p.thisObject)?.takeIf { it.javaClass == StatusBarNotification::class.java } ?: return
                        actionTrace.origin(selected,original,slot,SystemClock.elapsedRealtime())
                    } catch (_: Throwable) { }
                }
            }
        } + (method(base,"c",String::class.java) to object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if (!actionOriginHooks.active.get() || p.thisObject?.javaClass !in setOf(action,reply) || p.hasThrowable()) return
                try { actionTrace.registeredIdentity(p.thisObject,p.result) } catch (_: Throwable) { }
            }
        })
        originalNotificationField = source
        try { actionOriginHooks.install(specs) }
        catch (failure: Throwable) { originalNotificationField = null; throw failure }
    }

    /** Native list and custom-indexed output routes. Only the fixed route, array/list identity
     * and counts are retained; custom names and their values are not inspected. */
    private fun installQueryMapping(loader: ClassLoader) {
        if (!queryProvenanceHooks.active.get()) return
        fun cls(n: String) = Class.forName(n, false, loader)
        val query = cls("com.joaomgcd.autonotification.intent.IntentNotificationQuery")
        val serializer = cls("com.joaomgcd.common.tasker.IntentTaskerPlugin")
        val list = serializer.getDeclaredMethod("addArrayVariable",java.util.HashMap::class.java,String::class.java,java.util.List::class.java)
        check(list.returnType == Void.TYPE && Modifier.isPublic(list.modifiers) && Modifier.isStatic(list.modifiers))
        val callbacks = mapOf(cls("F2.z0") to AnQueryTrace.InternalBuilder.FIRST, cls("F2.A0") to AnQueryTrace.InternalBuilder.SECOND)
        queryMappingHooks.install(listOf(
            method(query,"u",Void.TYPE,ArrayList::class.java,String::class.java,cls("O2.e")) to object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!queryFieldHooks.active.get() || p.thisObject?.javaClass != query) return
                    try { queryFields.beginBuilder(p.thisObject,p.args.getOrNull(0),callbacks[p.args.getOrNull(2)?.javaClass])?.let { b ->
                        try { p.setObjectExtra(FIELD_BUILD,b) } catch (_: Throwable) { queryFields.endBuilder(b,false) }
                    } } catch (_: Throwable) { queryFields.abort() }
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    try { (p.getObjectExtra(FIELD_BUILD) as? AnQueryFieldTrace.Builder)?.let { queryFields.endBuilder(it,!p.hasThrowable()) } } catch (_: Throwable) { queryFields.abort() }
                    if (!queryMappingHooks.active.get() || p.thisObject?.javaClass != query) return
                    try { queryTrace.internalBuild(p.thisObject,p.args.getOrNull(0),callbacks[p.args.getOrNull(2)?.javaClass],!p.hasThrowable()) } catch (_: Throwable) { }
                }
            },
            list to object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!queryMappingHooks.active.get() || p.thisObject != null) return
                    try { queryTrace.internalList(p.args.getOrNull(0),p.args.getOrNull(1),p.args.getOrNull(2),!p.hasThrowable()) } catch (_: Throwable) { }
                    if (queryFieldHooks.active.get()) try { queryFields.internalWritten(p.args.getOrNull(0),p.args.getOrNull(1),p.args.getOrNull(2),!p.hasThrowable()) } catch (_: Throwable) { queryFields.abort() }
                }
            },
            method(query,"U",Void.TYPE,java.util.HashMap::class.java,ArrayList::class.java,Array<String>::class.java) to object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!queryMappingHooks.active.get() || p.thisObject?.javaClass != query) return
                    try { queryTrace.custom(p.thisObject,p.args.getOrNull(0),p.args.getOrNull(1),p.args.getOrNull(2),!p.hasThrowable()) } catch (_: Throwable) { }
                    if (queryFieldHooks.active.get()) try { queryFields.customWritten(p.args.getOrNull(0),p.args.getOrNull(1),p.args.getOrNull(2),!p.hasThrowable()) } catch (_: Throwable) { queryFields.abort() }
                }
            }
        ))
    }

    /** Exact annotated field reader and serializer boundaries. No platform-wide reflection hooks. */
    private fun installNestedExtras(loader: ClassLoader) {
        if(!queryFieldHooks.active.get()) return
        val notification=Class.forName("com.joaomgcd.autonotification.InterceptedNotification",false,loader)
        val bundle=android.os.Bundle::class.java
        val base=Class.forName("android.os.BaseBundle",false,loader)
        val mapper=Class.forName("com.joaomgcd.common.i1",false,loader)
        val encoder=Class.forName("com.joaomgcd.common.Q0",false,loader)
        fun static(owner: Class<*>,name: String,returns: Class<*>,vararg args: Class<*>) = owner.getDeclaredMethod(name,*args).also {
            check(it.returnType==returns && Modifier.isStatic(it.modifiers) && Modifier.isPublic(it.modifiers) && Modifier.isFinal(it.modifiers))
        }
        val read=base.getDeclaredMethod("get",String::class.java).also { check(it.returnType==Any::class.java && !Modifier.isStatic(it.modifiers)) }
        nestedExtrasHooks.install(listOf(
            method(notification,"K",bundle) to object: XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) { if(nestedExtrasHooks.active.get()) try { nestedExtras.root(p.thisObject,p.result,!p.hasThrowable()); if(branchHooks.active.get()) branchTrace.root(p.thisObject,p.result,!p.hasThrowable()) } catch (_: Throwable) { nestedExtras.abort() } }
            },
            static(mapper,"Y0",Map::class.java,bundle,java.lang.reflect.Array.newInstance(Class::class.java,0).javaClass) to object: XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) { if(nestedExtrasHooks.active.get()) try { nestedExtras.begin(p.args.getOrNull(0))?.let { p.setObjectExtra(EXTRAS_CONVERSION,it) } } catch (_: Throwable) { nestedExtras.abort() } }
                override fun afterHookedMethod(p: MethodHookParam) { if(nestedExtrasHooks.active.get()) try { (p.getObjectExtra(EXTRAS_CONVERSION) as? AnNestedExtrasTrace.Conversion)?.let { nestedExtras.end(it,p.result,!p.hasThrowable()) } } catch (_: Throwable) { nestedExtras.abort() } }
            },
            read to object: XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) { if(nestedExtrasHooks.active.get()) try { nestedExtras.read(p.thisObject,p.args.getOrNull(0),p.result,!p.hasThrowable()); if(branchHooks.active.get()) branchTrace.extra(p.thisObject,p.args.getOrNull(0),p.result,!p.hasThrowable()) } catch (_: Throwable) { nestedExtras.abort() } }
            },
            static(encoder,"b",String::class.java,Any::class.java) to object: XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) { if(nestedExtrasHooks.active.get()) try { if(nestedExtras.encodeBegin(p.args.getOrNull(0))) p.setObjectExtra(EXTRAS_ENCODE,true) } catch (_: Throwable) { nestedExtras.abort() } }
                override fun afterHookedMethod(p: MethodHookParam) { if(nestedExtrasHooks.active.get()) try { if(p.getObjectExtra(EXTRAS_ENCODE)==true) nestedExtras.encodeEnd(p.args.getOrNull(0),p.result,!p.hasThrowable()) } catch (_: Throwable) { nestedExtras.abort() } }
            }
        ))
    }

    private fun installGetterBranches(loader: ClassLoader) {
        if (!queryFieldHooks.active.get() || !nestedExtrasHooks.active.get()) return
        val notification = Class.forName("com.joaomgcd.autonotification.InterceptedNotification",false,loader)
        val cacheNames = mapOf("getNotificationTEXT" to "N", "getNotificationTEXT_LINES" to "n", "getNotificationTitle" to "q", "getNotificationText" to "a")
        val names = cacheNames.keys + setOf("getNotificationTITLE_BIG","getNotificationTITLE","getNotificationTickerText")
        val specs = mutableListOf<Pair<Method,XC_MethodHook>>()
        for (name in names) {
            val type = if(name=="getNotificationTEXT_LINES") Array<String>::class.java else String::class.java
            val getter = method(notification,name,type).also { check(it.modifiers==Modifier.PUBLIC) }
            val cache = cacheNames[name]?.let { key -> notification.getDeclaredField(key).also {
                check(it.type==type && it.modifiers==(if(key=="N") Modifier.PRIVATE else 0));it.isAccessible=true
            } }
            specs += getter to object : XC_MethodHook() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if(!branchHooks.active.get() || p.thisObject?.javaClass!=notification || !branchTrace.accepts(p.thisObject,name)) return
                    try { branchTrace.begin(p.thisObject,name,cache?.get(p.thisObject))?.let { p.setObjectExtra(BRANCH_CALL,it) } }
                    catch (_: Throwable) { branchTrace.abort() }
                }
                override fun afterHookedMethod(p: MethodHookParam) {
                    try { val call=p.getObjectExtra(BRANCH_CALL) as? AnQueryBranchTrace.Call ?: return
                        branchTrace.end(call,p.thisObject,cache?.get(p.thisObject),p.result,!p.hasThrowable())
                    } catch (_: Throwable) { branchTrace.abort() }
                }
            }
        }
        fun observe(action: (XC_MethodHook.MethodHookParam)->Unit) = object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) {
                if(branchHooks.active.get()) try { action(p) } catch (_: Throwable) { branchTrace.abort() }
            }
        }
        specs += method(notification,"G",android.view.ViewGroup::class.java).also { check(it.modifiers==Modifier.PRIVATE) } to observe { p -> branchTrace.viewRoot(p.thisObject,p.result,!p.hasThrowable()) }
        specs += method(android.view.View::class.java,"findViewById",android.view.View::class.java,Int::class.javaPrimitiveType!!) to observe { p -> branchTrace.viewFound(p.thisObject,p.args.getOrNull(0),p.result,!p.hasThrowable()) }
        specs += method(android.widget.TextView::class.java,"getText",CharSequence::class.java) to observe { p -> branchTrace.viewText(p.thisObject,p.result,!p.hasThrowable()) }
        branchHooks.install(specs)
    }

    private fun installQueryFields(loader: ClassLoader) {
        if (!querySelectionHooks.active.get() || !queryProvenanceHooks.active.get() || !querySourceHooks.active.get() || !queryMappingHooks.active.get()) return
        fun cls(n: String) = Class.forName(n,false,loader)
        val notification = cls("com.joaomgcd.autonotification.InterceptedNotification")
        val native = "com.joaomgcd.common.tasker."
        val descriptor = cls(native+"TaskerVariableClass")
        val serializer = cls(native+"IntentTaskerPlugin")
        val companion = cls(native+"IntentTaskerPluginHelper$"+"Companion")
        val json = org.json.JSONObject::class.java
        fun field(owner: Class<*>, name: String, type: Class<*>) = owner.getDeclaredField(name).also {
            check(it.type == type && it.modifiers == Modifier.PRIVATE); it.isAccessible = true
        }
        val android = field(notification,"u",StatusBarNotification::class.java)
        val methodField = field(descriptor,"method",Method::class.java)
        val nameField = field(descriptor,"originalName",String::class.java)
        val multipleField = field(descriptor,"multiple",Boolean::class.javaPrimitiveType!!)
        val jsonField = field(descriptor,"isJson",Boolean::class.javaPrimitiveType!!)
        val getters = AnQueryFields.specs.associate { spec ->
            method(notification,spec.getter,if(spec.multiple) Array<String>::class.java else String::class.java).also { check(Modifier.isPublic(it.modifiers)) } to spec
        }
        fun spec(d: Any?): AnQueryFields.Spec? {
            if (d?.javaClass != descriptor) return null
            val known = getters[methodField.get(d) as? Method] ?: return null
            return known.takeIf { multipleField.getBoolean(d) == it.multiple && jsonField.getBoolean(d) == it.json }
        }
        fun static(owner: Class<*>, name: String, returns: Class<*>, vararg args: Class<*>) = owner.getDeclaredMethod(name,*args).also {
            check(it.returnType == returns && Modifier.isStatic(it.modifiers))
        }
        fun scopeHook(objectRoute: Boolean) = object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (!queryFieldHooks.active.get() || p.thisObject != null) return
                try {
                    val scope = if (objectRoute) queryFields.beginObject(p.args.getOrNull(1),p.args.getOrNull(4),queryAndroidSource(p.args.getOrNull(4)))
                    else queryFields.begin(AnQueryFieldTrace.Route.MAP,p.args.getOrNull(1),p.args.getOrNull(2))
                    scope?.let { try { p.setObjectExtra(FIELD_SCOPE,it) } catch (_: Throwable) { queryFields.end(it,null,false) } }
                } catch (_: Throwable) { queryFields.abort() }
            }
            override fun afterHookedMethod(p: MethodHookParam) {
                try { (p.getObjectExtra(FIELD_SCOPE) as? AnQueryFieldTrace.Scope)?.let {
                    queryFields.end(it,p.result,!p.hasThrowable()) { obj,key -> if(obj.javaClass == json) (obj as org.json.JSONObject).opt(key) else null }
                } } catch (_: Throwable) { queryFields.abort() }
            }
        }
        fun reader(multiple: Boolean) = object : XC_MethodHook() {
            override fun beforeHookedMethod(p: MethodHookParam) {
                if (!queryFieldHooks.active.get() || !queryFields.reading() || p.thisObject?.javaClass != descriptor) return
                try { val receiver = p.args.getOrNull(0)
                    queryFields.readStart(p.thisObject,spec(p.thisObject),nameField.get(p.thisObject),receiver,queryAndroidSource(receiver),multiple)?.let {
                        try { p.setObjectExtra(FIELD_READ,it); if(nestedExtrasHooks.active.get()) nestedExtras.start(it); if(branchHooks.active.get()) branchTrace.start(it) } catch (_: Throwable) { queryFields.abort(); nestedExtras.abort(); branchTrace.abort() }
                    }
                } catch (_: Throwable) { queryFields.abort() }
            }
            override fun afterHookedMethod(p: MethodHookParam) {
                try { (p.getObjectExtra(FIELD_READ) as? AnQueryFieldTrace.Ticket)?.let {
                    queryFields.readDone(it,p.thisObject,spec(p.thisObject),nameField.get(p.thisObject),p.args.getOrNull(0),queryAndroidSource(p.args.getOrNull(0)),p.result,!p.hasThrowable(),nestedExtras.finish(it,p.result,!p.hasThrowable()),branchTrace.finish(it,p.result,!p.hasThrowable()))
                } } catch (_: Throwable) { queryFields.abort(); nestedExtras.abort(); branchTrace.abort() }
            }
        }
        val specs = mutableListOf(
            static(serializer,"getLocalVarAndValues",HashMap::class.java,Context::class.java,String::class.java,Any::class.java,ArrayList::class.java) to scopeHook(false),
            static(companion,"getLocalVarAndValuesJSON$"+"getSingleObject",json,Context::class.java,String::class.java,Any::class.java,ArrayList::class.java,Any::class.java) to scopeHook(true),
            method(descriptor,"getValue",String::class.java,Any::class.java) to reader(false),
            method(descriptor,"getValueArray",Array<String>::class.java,Any::class.java) to reader(true),
            static(cls("com.joaomgcd.common.Util"),"w1",String::class.java,Array<String>::class.java,String::class.java) to object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) { if(queryFieldHooks.active.get()) try { queryFields.joined(p.args.getOrNull(0),p.args.getOrNull(1),p.result,!p.hasThrowable()); if(branchHooks.active.get()) branchTrace.joined(p.args.getOrNull(0),p.args.getOrNull(1),p.result,!p.hasThrowable()) } catch (_: Throwable) { queryFields.abort() } }
            },
            static(cls(native+"IntentTaskerPluginKt"),"access$"+"set",Void.TYPE,json,String::class.java,Any::class.java) to object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (!queryFieldHooks.active.get() || !queryFields.reading()) return
                    try { val obj = p.args.getOrNull(0); val key = p.args.getOrNull(1) as? String
                        val stored = if(obj?.javaClass == json && key != null && key.length <= 256 && !p.hasThrowable()) (obj as org.json.JSONObject).opt(key) else null
                        queryFields.jsonAssigned(obj,key,p.args.getOrNull(2),stored,!p.hasThrowable())
                    } catch (_: Throwable) { queryFields.abort() }
                }
            }
        )
        for ((name,returns) in listOf("a" to org.json.JSONArray::class.java,"b" to json)) specs.add(static(companion,name,returns,String::class.java) to object : XC_MethodHook() {
            override fun afterHookedMethod(p: MethodHookParam) { if(queryFieldHooks.active.get()) try { queryFields.parsed(p.args.getOrNull(0),p.result,!p.hasThrowable()) } catch (_: Throwable) { queryFields.abort() } }
        })
        for ((name,kind) in listOf("F2.z0" to AnQueryTrace.InternalBuilder.FIRST,"F2.A0" to AnQueryTrace.InternalBuilder.SECOND)) {
            val callback=cls(name)
            specs.add(method(callback,"a",Any::class.java,Any::class.java,Any::class.java) to object : XC_MethodHook() {
                override fun afterHookedMethod(p: MethodHookParam) { if(queryFieldHooks.active.get() && p.thisObject?.javaClass == callback) try {
                    val receiver=p.args.getOrNull(0); queryFields.built(kind,receiver,queryAndroidSource(receiver),p.result,!p.hasThrowable())
                } catch (_: Throwable) { queryFields.abort() } }
            })
        }
        queryAndroidField=android
        try { queryFieldHooks.install(specs) } catch (failure: Throwable) { queryAndroidField=null; throw failure }
    }

    /** Additional exact-APK semantic observers are independently rollback-safe. */
    private fun installNativeSemantics(loader: ClassLoader) {
        fun cls(name: String) = Class.forName(name, false, loader)
        try {
            if (actionResultHooks.active.get()) {
                val registry = cls("com.joaomgcd.autonotification.i")
                val reply = cls("com.joaomgcd.support.util.NotificationReply")
                val result = cls("com.joaomgcd.common.tasker.ActionFireResult")
                val bool = Boolean::class.javaPrimitiveType!!
                val registered = method(registry, "k", result, Context::class.java, String::class.java, cls("com.joaomgcd.autonotification.g\$a"))
                val helper = reply.getDeclaredMethod("reply", Context::class.java, cls("p3.b"), String::class.java, bool, cls("O2.b"))
                check(helper.returnType == result && Modifier.isStatic(helper.modifiers) && Modifier.isPublic(helper.modifiers))
                fun observe(route: AnActionTrace.Route) = object : XC_MethodHook() {
                    private fun valid(p: MethodHookParam) = if (route == AnActionTrace.Route.REGISTRY) p.thisObject != null && registry.isInstance(p.thisObject) else p.thisObject == null
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!actionCorrelationHooks.active.get() || !valid(param)) return
                        try {
                            actionTrace.begin(route, correlationOperand(route, param))?.let { ticket ->
                                try { param.setObjectExtra(ACTION_TICKET, ticket) }
                                catch (_: Throwable) { actionTrace.finish(ticket, null) }
                            }
                        } catch (_: Throwable) { }
                    }
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val ticket = param.getObjectExtra(ACTION_TICKET) as? AnActionTrace.Ticket ?: return
                            actionTrace.finish(ticket, param.result.takeIf { !param.hasThrowable() && it?.javaClass == result })
                        } catch (_: Throwable) { }
                    }
                }
                actionCorrelationHooks.install(listOf(registered to observe(AnActionTrace.Route.REGISTRY), helper to observe(AnActionTrace.Route.REPLY_HELPER)))
            }
        } catch (_: Throwable) { /* result counts remain independently available */ }
        try {
            if (queryProvenanceHooks.active.get()) {
                val notification = cls("com.joaomgcd.autonotification.InterceptedNotification")
                val sources = mapOf("Q" to AnQueryTrace.Route.TEXTS, "J" to AnQueryTrace.Route.BIG_TEXTS,
                    "N" to AnQueryTrace.Route.IMAGES, "I" to AnQueryTrace.Route.BIG_IMAGES)
                querySourceHooks.install(sources.map { (name, route) ->
                    method(notification, name, Array<String>::class.java) to object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!querySourceHooks.active.get() || param.thisObject?.javaClass != notification) return
                            try { queryTrace.source(route, param.result.takeIf { !param.hasThrowable() }, param.thisObject); if(branchHooks.active.get()) branchTrace.extracted(param.thisObject,name,param.result,!param.hasThrowable()) } catch (_: Throwable) { }
                            if(queryFieldHooks.active.get()) try { queryFields.extracted(route,param.thisObject,queryAndroidSource(param.thisObject),param.result.takeIf { !param.hasThrowable() }) } catch (_: Throwable) { queryFields.abort() }
                        }
                    }
                })
            }
        } catch (_: Throwable) { /* serializer observations remain independently available */ }
    }

}
