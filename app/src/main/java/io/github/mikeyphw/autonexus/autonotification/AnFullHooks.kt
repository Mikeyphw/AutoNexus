package io.github.mikeyphw.autonexus.autonotification

import android.app.Application
import android.content.Context
import android.preference.PreferenceActivity
import android.preference.Preference
import android.view.Menu
import android.view.MenuItem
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
    private val menuItems = WeakHashMap<MenuItem, java.lang.ref.WeakReference<PreferenceActivity>>()
    private const val MENU_ID = 0x00a90101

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
                                    try { android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        try { if (editorHooks.active.get()) installPresetTransfer(load.classLoader) } catch (_: Throwable) { }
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
                    } catch (_: Throwable) {
                        if (!AnDraftLifecycle.resultAllowed(a, param.args.getOrNull(0), null)) { AnDraftLifecycle.rejectNativeResult(a, param.args.getOrNull(0)); param.result = null }
                    }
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
                        if (!activity.isFinishing && !activity.isDestroyed) AnEnhancedEditor.open(activity)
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

}
