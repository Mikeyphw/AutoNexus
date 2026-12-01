package io.github.mikeyphw.autonexus.autonotification

import android.app.AlertDialog
import android.app.Application
import android.app.NotificationManager
import android.app.Notification
import android.content.ComponentName
import android.service.notification.StatusBarNotification
import android.content.Context
import android.content.pm.*
import android.os.Bundle
import android.preference.EditTextPreference
import android.preference.PreferenceScreen
import android.view.Menu
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import com.joaomgcd.autonotification.activity.*
import com.joaomgcd.autonotification.service.ServiceNotificationIntercept
import com.joaomgcd.autonotification.service.ServiceTile40
import com.joaomgcd.autonotification.intent.IntentNotificationQuery
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.io.File
import com.joaomgcd.common.tasker.ActionFireResult

private fun views(v: View?): List<View> = when (v) {
    null -> emptyList()
    is LinearLayout -> listOf(v) + v.children.flatMap(::views)
    else -> listOf(v)
}
private fun press(dialog: AlertDialog, label: String) {
    val button = views(dialog.content).filterIsInstance<Button>().single { it.text.toString().startsWith(label) }
    check(button.performClick())
}
private fun opaqueDraftToken(state: Bundle): String {
    val tokens = state.keySet().filter { state.get(it) is String }
    check(tokens.size == 1 && state.getString(tokens.single()).length == 36)
    return state.getString(tokens.single())
}
private fun fencedDraftState(state: Bundle) {
    check(state.keySet().size == 2 && state.keySet().any { state.get(it) == true })
    opaqueDraftToken(state)
}
private fun field(dialog: AlertDialog) = views(dialog.content).filterIsInstance<EditText>().single()
private fun configure(a: ActivityConfigNotify): Pair<EditTextPreference, EditTextPreference> {
    val root = PreferenceScreen(a)
    val title = EditTextPreference(a).apply { key = "config_notification_title"; this.title = "Notification title"; text = null }
    val body = EditTextPreference(a).apply { key = "config_notification_text"; this.title = "Notification body"; text = "old body" }
    root.addPreference(title); root.addPreference(body); a.preferenceScreen = root
    return title to body
}
private fun presetStoreFixture() {
    val directory = java.nio.file.Files.createTempDirectory("an-presets-fixture").toFile()
    try {
        val module = object : Context() {
            override fun getPackageName() = AnEditorPolicy.MODULE
            override fun getFilesDir() = directory
        }
        val foreign = object : Context() { override fun getFilesDir() = directory }
        val empty = AnPresetCatalog.empty
        val raw = AnEditorModel.notifyPresets.values.first()
        val next = AnPresetCatalog.put(empty, "Fixture", raw, false)!!
        check(AnPresetStore.read(foreign) == null && !AnPresetStore.replace(foreign,empty,next))
        check(directory.list()!!.isEmpty())
        check(AnPresetStore.read(module) == empty && AnPresetStore.replace(module,empty,next))
        val base = directory.listFiles()!!.single()
        val bytes = base.readBytes()
        check(AnPresetStore.read(module) == next && !AnPresetStore.replace(module,empty,empty))
        check(bytes.contentEquals(base.readBytes()))
        val replacement = AnPresetCatalog.put(next,"Fixture",AnEditorModel.notifyPresets.values.last(),true)!!
        android.util.AtomicFile.failStart = true
        check(!AnPresetStore.replace(module,next,replacement)); android.util.AtomicFile.failStart = false
        check(AnPresetStore.read(module) == next)
        android.util.AtomicFile.failFinish = true
        check(!AnPresetStore.replace(module,next,replacement)); android.util.AtomicFile.failFinish = false
        check(AnPresetStore.read(module) == next && bytes.contentEquals(base.readBytes()))
        check(AnPresetStore.replace(module,next,replacement) && AnPresetStore.read(module) == replacement)
        check(AnPresetStore.replace(module,replacement,empty) && AnPresetStore.read(module) == empty)
        base.writeBytes(byteArrayOf(1,2,3))
        check(AnPresetStore.read(module) == null && !AnPresetStore.replace(module,empty,next))
        check(base.readBytes().contentEquals(byteArrayOf(1,2,3)))
    } finally { directory.deleteRecursively() }
    println("AN_PRESET_STORAGE_BOUNDARY_PASS")
}
private fun blockRuleFixture(app: Application) {
    val directory = java.nio.file.Files.createTempDirectory("an-rule-db").toFile()
    val owner = ActivityConfigBlock()
    Context.ruleDatabasePath = directory
    val f = File(directory, "BlockFilterForDB")
    f.writeBytes(byteArrayOf(1))
    fun result(exact: Boolean = false, sample: AnBlockRuleInspection.Sample? = null): AnBlockRuleInspection.Result {
        val latch = java.util.concurrent.CountDownLatch(1)
        val value = java.util.concurrent.atomic.AtomicReference<AnBlockRuleInspection.Result>()
        check(AnBlockRuleInspection.request(owner,"com.example.app",exact,sample) { a,r -> check(a === owner); value.set(r); latch.countDown() })
        check(latch.await(5, java.util.concurrent.TimeUnit.SECONDS))
        return value.get()
    }
    try {
        check(!AnBlockRuleInspection.request(owner,"com.example.app") { _,_ -> error("not foreground") })
        app.callbacks.onActivityResumed(owner)
        check(!AnBlockRuleInspection.request(owner,"%package") { _,_ -> error("variable accepted") })
        check(!AnBlockRuleInspection.request(owner,"com.example.app' OR 1=1") { _,_ -> error("nonliteral accepted") })
        check(AnBlockRuleInspection.literalPackage("com.example.app"))
        check(!AnBlockRuleInspection.request(ActivityConfigNotify(),"com.example.app") { _,_ -> error("wrong editor") })
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,1,0),intArrayOf(1,0,1),intArrayOf(1,2,1),intArrayOf(0,1,0),intArrayOf(3,0,0))
        val complete = result()
        check(complete == AnBlockRuleInspection.Result(AnBlockRuleInspection.Status.COMPLETE,5,1,1,1,2,2))
        check(android.database.sqlite.SQLiteDatabase.requestedPackage == "com.example.app")
        check(complete.impact == AnBlockRuleInspection.KeyImpact.UNKNOWN)
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,1,0),intArrayOf(1,0,1))
        check(result(true).impact == AnBlockRuleInspection.KeyImpact.OPPOSING_FLAGS)
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,1,0))
        check(result(true).impact == AnBlockRuleInspection.KeyImpact.ACTIVE_NO_STORED_RESTRICTIONS)
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,1,1))
        check(result(true).impact == AnBlockRuleInspection.KeyImpact.ACTIVE_RESTRICTED)
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,0,0))
        check(result(true).impact == AnBlockRuleInspection.KeyImpact.INACTIVE)
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,2,0))
        check(result(true).impact == AnBlockRuleInspection.KeyImpact.INVALID_FLAG)
        android.database.sqlite.SQLiteDatabase.fixtureRows = emptyArray()
        check(result(true).impact == AnBlockRuleInspection.KeyImpact.ABSENT)
        val sample = AnBlockRuleInspection.Sample("Hello","MESSAGE",42,1)
        check(!AnBlockRuleInspection.request(owner,"com.example.app",false,sample) { _,_ -> error("global sample accepted") })
        check(!AnBlockRuleInspection.request(owner,"com.example.app",true,AnBlockRuleInspection.Sample("x".repeat(2049),null,null,null)) { _,_ -> error("oversized sample accepted") })
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,1,1,1,3,1,1))
        check(result(true,sample).witness == AnBlockRuleInspection.Witness.MATCH)
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,1,1,2,3,1,1))
        check(result(true,sample).witness == AnBlockRuleInspection.Witness.UNKNOWN)
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,1,1,2,0,1,1))
        check(result(true,sample).witness == AnBlockRuleInspection.Witness.NONE)
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,1,1,1,1,1,1),intArrayOf(1,0,1,1,1,1,1))
        check(result(true,sample).let { it.witness == AnBlockRuleInspection.Witness.UNKNOWN && it.predicates == null })
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(1,1,1,9,1,1,1))
        check(result(true,sample).status == AnBlockRuleInspection.Status.UNAVAILABLE)
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(2,1,0))
        check(result(true).status == AnBlockRuleInspection.Status.UNAVAILABLE)
        android.database.sqlite.SQLiteDatabase.fixtureRows = Array(65) { intArrayOf(1,1,0) }
        check(result().let { it.status == AnBlockRuleInspection.Status.TRUNCATED && it.examined == 64 && it.exactBlocked == 64 })
        android.database.sqlite.SQLiteDatabase.fixtureRows = emptyArray()
        check(result() == AnBlockRuleInspection.Result(AnBlockRuleInspection.Status.COMPLETE))
        android.database.sqlite.SQLiteDatabase.fixtureVersion = 2
        check(result().status == AnBlockRuleInspection.Status.UNAVAILABLE)
        android.database.sqlite.SQLiteDatabase.fixtureVersion = 3
        android.database.sqlite.SQLiteDatabase.fixtureReadOnly = false
        check(result().status == AnBlockRuleInspection.Status.UNAVAILABLE)
        android.database.sqlite.SQLiteDatabase.fixtureReadOnly = true
        android.database.sqlite.SQLiteDatabase.fixtureTable = false
        check(result().status == AnBlockRuleInspection.Status.UNAVAILABLE)
        android.database.sqlite.SQLiteDatabase.fixtureTable = true
        android.database.sqlite.SQLiteDatabase.fixtureError = true
        check(result().status == AnBlockRuleInspection.Status.UNAVAILABLE)
        android.database.sqlite.SQLiteDatabase.fixtureError = false
        f.delete()
        check(result().status == AnBlockRuleInspection.Status.UNAVAILABLE)
        f.writeBytes(byteArrayOf(1))
        android.database.sqlite.SQLiteDatabase.fixtureRows = arrayOf(intArrayOf(7,1,0))
        check(result().status == AnBlockRuleInspection.Status.UNAVAILABLE)
        android.database.sqlite.SQLiteDatabase.fixtureRows = emptyArray()
        android.database.sqlite.SQLiteDatabase.fixtureDelay = 3500
        check(result().status == AnBlockRuleInspection.Status.TIMED_OUT)
        check(!AnBlockRuleInspection.request(owner,"com.example.app") { _,_ -> error("worker overlap") })
        Thread.sleep(1500)
        android.database.sqlite.SQLiteDatabase.fixtureDelay = 0
        check(result().status == AnBlockRuleInspection.Status.COMPLETE)
        check(android.database.sqlite.SQLiteDatabase.opens == android.database.sqlite.SQLiteDatabase.closes + 1) // failed open has no handle
    } finally {
        Context.ruleDatabasePath = null; directory.deleteRecursively(); app.callbacks.onActivityDestroyed(owner)
    }
    println("AN_BLOCK_RULE_READ_ONLY_BOUNDARY_PASS")
}

private fun ui() {
    val app = Application(); AnDraftLifecycle.install(app)
    blockRuleFixture(app)
    val inspected = ActivityConfigNotify(); configure(inspected)
    val service = ServiceNotificationIntercept()
    AnListenerInspection.connected(service)
    Context.listenerAccess = true
    check(!AnListenerInspection.request(inspected) { _, _ -> error("non-foreground Activity accepted") })
    app.callbacks.onActivityResumed(inspected)
    Context.listenerAccess = false
    check(!AnListenerInspection.request(inspected) { _, _ -> error("permission refusal bypassed") })
    Context.listenerAccess = true
    service.active = Array(65) { StatusBarNotification().apply {
        notification.flags = Notification.FLAG_GROUP_SUMMARY
        notification.actions = arrayOf(Notification.Action())
        notification.extras.putString(Notification.EXTRA_TITLE, "secret body not read")
    } }
    val done = java.util.concurrent.CountDownLatch(1)
    val result = java.util.concurrent.atomic.AtomicReference<AnListenerInspection.Result>()
    check(AnListenerInspection.request(inspected) { _, value -> result.set(value); done.countDown() })
    check(done.await(5, java.util.concurrent.TimeUnit.SECONDS))
    val r = result.get()
    check(r.available && r.truncated && r.rows.size == 64)
    check(r.rows.first().let { it.pkg == "sample.app" && it.id == 42 && it.groupSummary && it.replyActions == 1 && it.titlePresent == true && it.textPresent == false })
    check(!r.toString().contains("secret body"))
    AnListenerInspection.disconnected(service)
    check(!AnListenerInspection.request(inspected) { _, _ -> error("disconnected listener accepted") })
    app.callbacks.onActivityDestroyed(inspected)
    println("AN_METADATA_BOUNDARY_PASS")
    fun dynamic(a: android.preference.PreferenceActivity, fields: List<Triple<Int,String,String?>>): List<EditTextPreference> {
        val root = PreferenceScreen(a)
        val configured = fields.map { (id,k,v) -> EditTextPreference(a).apply { key=k; this.title=a.getString(id); text=v; root.addPreference(this) } }
        a.preferenceScreen=root; return configured
    }
    val query=ActivityConfigNotificationQuery()
    val queryFieldsUi=dynamic(query,listOf(Triple(123,"QueryTitle","mail"),Triple(0x7f10014e,"TextNames",null)))
    val jsonPref=android.preference.CheckBoxPreference(query).apply { key="GetAsJson"; title="Get As JSON"; isChecked=true;query.preferenceScreen.addPreference(this) }
    app.callbacks.onActivityResumed(query)
    val previewHealth=AnHealth { 0L }
    AnEnhancedEditor.open(query,previewHealth);press(AlertDialog.latest(),"Redacted native Query JSON tree")
    val preview=AlertDialog.latest();press(preview,"Generate disposable Query selector")
    val uiMarker=previewHealth.queryPreview.snapshot().selector!!;queryFieldsUi[1].text=uiMarker
    press(preview,"Bind selected Query to original Save")
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(previewHealth.queryPreview.snapshot().state==AnQueryPreviewCapture.State.WAITING_SAVE)
    val uiOwner=Any();check(previewHealth.queryPreview.fire(uiOwner,uiMarker,true)==null)
    check(previewHealth.queryPreview.saved(query,uiMarker,true,true));val previewTicket=previewHealth.queryPreview.fire(uiOwner,uiMarker,true)!!
    previewHealth.queryPreview.fireFinished(previewTicket,uiOwner,true)
    check(previewHealth.queryPreview.begin(uiOwner,uiMarker,true,true)===previewTicket)
    previewHealth.queryPreview.complete(previewTicket,"""[{"antitle":"private content"}]""")
    press(preview,"Refresh capture");press(preview,"Open redacted JSON tree")
    press(AlertDialog.latest(),"Item 1 · OBJECT")
    check(views(AlertDialog.latest().content).filterIsInstance<android.widget.TextView>().any { it.text.toString()=="antitle · STRING" })
    check(views(AlertDialog.latest().content).filterIsInstance<android.widget.TextView>().none { "private content" in it.text.toString() })
    val timeline=previewHealth.timeline
    app.callbacks.onActivityPaused(query)
    check(!AnEnhancedEditor.exportTimeline(query,timeline,null) && query.fixtureStartedActivity==null)
    app.callbacks.onActivityResumed(query);timeline.enable(true);timeline.record(AnDiagnosticTimeline.Kind.QUERY_OUTPUT)
    check(!AnEnhancedEditor.exportTimeline(query,timeline,AnDiagnosticTimeline.Kind.TOAST) && query.fixtureStartedActivity==null)
    query.fixtureStartActivityFails=true;check(!AnEnhancedEditor.exportTimeline(query,timeline,null));query.fixtureStartActivityFails=false
    check(AnEnhancedEditor.exportTimeline(query,timeline,AnDiagnosticTimeline.Kind.QUERY_OUTPUT))
    val chosen=query.fixtureStartedActivity.fixtureChosen;check(chosen.action==android.content.Intent.ACTION_SEND && chosen.type=="text/plain")
    val report=chosen.getStringExtra(android.content.Intent.EXTRA_TEXT)
    check(report.contains("filter=QUERY_OUTPUT\ncount=1\n") && report.endsWith("0,QUERY_OUTPUT\n") && "private content" !in report)
    timeline.clear();check(!AnEnhancedEditor.exportTimeline(query,timeline,null))
    app.callbacks.onActivityPaused(query);timeline.record(AnDiagnosticTimeline.Kind.QUERY_OUTPUT)
    check(!AnEnhancedEditor.exportTimeline(query,timeline,null))
    app.callbacks.onActivityDestroyed(query)
    println("AN_R20_TIMELINE_EXPORT_UI_PASS")

}
fun main(args: Array<String>) {
    if (args[2] == "ui") { ui(); return }
    val target = AnIdentity.target
    val loader = ActivityConfigNotify::class.java.classLoader
    val pm = object : PackageManager() {
        override fun getPackagesForUid(uid: Int) = if (uid == 100) arrayOf(target.pkg) else arrayOf("foreign")
        override fun resolveContentProvider(a: String, flags: Int) = ProviderInfo().apply { packageName = AnEditorPolicy.MODULE; exported = true }
        override fun getPackageInfo(p: String, flags: Int) = PackageInfo().apply {
            packageName = target.pkg; versionName = if (args[2] == "wrong-version") "0" else target.name
            longVersionCode = target.code; versionCode = target.code.toInt(); signingInfo = SigningInfo(arrayOf(Signature(File(args[1]).readBytes())))
            applicationInfo = ApplicationInfo().apply { uid = 100; sourceDir = args[0] }
        }
    }
    val module = object : Context() { override fun getPackageName() = AnEditorPolicy.MODULE; override fun getPackageManager() = pm }
    check(AnEditorPolicy.read(module) == false)
    val provider = AnRestoreSettingsProvider().apply { context = module; callingPackage = target.pkg }
    if (args[2] == "wrong-version") check(runCatching { provider.call(AnEditorPolicy.METHOD, null, null) }.isFailure)
    else check(AnEditorPolicy.decode(provider.call(AnEditorPolicy.METHOD, null, null)) == false)
    check(AnEditorPolicy.write(module, args[2] != "policy-disabled"))
    check(AnEditorPolicy.decode(AnEditorPolicy.encode(true)) == true)
    check(AnEditorPolicy.decode(Bundle()) == null)
    provider.callingPackage = "foreign"
    check(runCatching { provider.call(AnEditorPolicy.METHOD, null, null) }.isFailure)
    provider.callingPackage = target.pkg
    check(runCatching { provider.call(AnEditorPolicy.METHOD, "unexpected", null) }.isFailure)
    val context = object : Context() {
        override fun getPackageName() = target.pkg
        override fun getPackageManager() = pm
        override fun getContentResolver() = object : android.content.ContentResolver() {
            override fun call(uri: android.net.Uri, method: String, arg: String?, extras: Bundle?) = provider.call(method, arg, extras)
        }
    }
    val app = Application()
    AnFullHooks.arm(XC_LoadPackage.LoadPackageParam("other", "other", loader)); check(XposedBridge.hooks.isEmpty())
    AnFullHooks.arm(XC_LoadPackage.LoadPackageParam(target.pkg, target.pkg, loader))
    check(XposedBridge.hooks.size == 1)
    if (args[2] == "rollback") XposedBridge.failAt = 3
    if (args[2] == "comparison-rollback") XposedBridge.failAt = 22
    if (args[2] == "action-rollback") XposedBridge.failAt = 39
    if (args[2] == "query-provenance-rollback") XposedBridge.failAt = 43
    if (args[2] == "preset-rollback") XposedBridge.failAt = 44
    if (args[2] == "action-correlation-rollback") XposedBridge.failAt = 46
    if (args[2] == "query-source-rollback") XposedBridge.failAt = 48
    if (args[2] == "filter-gate-rollback") XposedBridge.failAt = 52
    if (args[2] == "rule-observer-rollback") XposedBridge.failAt = 85
    if (args[2] == "r18-selection-rollback") XposedBridge.failAt = 87
    if (args[2] == "r18-dispatch-rollback") XposedBridge.failAt = 90
    if (args[2] == "r18-mapping-rollback") XposedBridge.failAt = 100
    if (args[2] == "r18-origin-rollback") XposedBridge.failAt = 103
    if (args[2] == "r19-field-rollback") XposedBridge.failAt = 112
    if (args[2] == "r22-nested-rollback") XposedBridge.failAt = 123
    if (args[2] == "branch-rollback") XposedBridge.failAt = 126
    if (args[2] == "f1d-post-rollback") XposedBridge.failAt = 135
    if (args[2] == "f1d-table-rollback") XposedBridge.failAt = 136
    if (args[2] == "f1d-tag-rollback") XposedBridge.failAt = 137
    XposedBridge.hooks.getValue(Application::class.java.getDeclaredMethod("attach", Context::class.java)).afterHookedMethod(XC_MethodHook.MethodHookParam(app, arrayOf(context)))
    if (args[2] in setOf("wrong-version", "policy-disabled")) { Thread.sleep(300); check(XposedBridge.hooks.size == 1 && app.callbacks==null); println(if (args[2] == "wrong-version") "AN_WRONG_IDENTITY_REFUSED" else "AN_POLICY_DISABLED_REFUSED"); return }
    // Fixture worker is asynchronous, wait for both independent registrations.
    Thread.sleep(1000)
    // Preserve every earlier hook-set assertion; classify the additive R18 ABI separately.
    val r18Keys = setOf("w2.s#j", "w2.s#h", "com.joaomgcd.autonotification.intent.IntentNotificationQuery#fire", "com.joaomgcd.autonotification.intent.IntentNotificationQuery#u", "com.joaomgcd.autonotification.intent.IntentNotificationQuery#U", "com.joaomgcd.autonotification.f#e", "com.joaomgcd.autonotification.f#f", "com.joaomgcd.autonotification.b#f", "p3.b#d", "com.joaomgcd.common.i1#G0", "android.app.PendingIntent#send", "android.app.RemoteInput#addResultsToIntent", "androidx.core.app.n#b", "com.joaomgcd.autonotification.g#c") +
        ((1..5).map { "getNotificationButton${it}Action" } + listOf("getNotificationContentAction","getNotificationDismissAction","getNotificationReply")).map { "com.joaomgcd.autonotification.InterceptedNotification#$it" }
    fun isR18(m: java.lang.reflect.Method) = "${m.declaringClass.name}#${m.name}" in r18Keys || m.name == "addArrayVariable" && m.parameterCount == 3
    fun isR19(m: java.lang.reflect.Method) = m.declaringClass.name in setOf("com.joaomgcd.common.tasker.TaskerVariableClass", "com.joaomgcd.common.tasker.IntentTaskerPluginHelper$"+"Companion", "com.joaomgcd.common.tasker.IntentTaskerPluginKt", "F2.z0", "F2.A0") || m.name in setOf("getLocalVarAndValues","w1")
    if (args[2] == "supported" || args[2].startsWith("r18-") || args[2].startsWith("r19-") || args[2].startsWith("r20-") || args[2].startsWith("r21-") || args[2].startsWith("r22-") || args[2].startsWith("f1d-")) repeat(100) { if (XposedBridge.registrations.get() < 137) Thread.sleep(25) }
    val allHooks = XposedBridge.hooks.toMap()
    val postHooks=allHooks.filterKeys { it.declaringClass.name=="com.joaomgcd.common8.NotificationInfo" && it.name=="K" }
    val tableHooks=allHooks.filterKeys { it.declaringClass.name=="com.joaomgcd.common8.NotificationInfoTable" }
    val tagHooks=allHooks.filterKeys { it.declaringClass.name=="com.joaomgcd.common8.NotificationInfo" && it.name=="getTag" }
    val nestedHooks=allHooks.filterKeys { it.declaringClass.name+"#"+it.name in setOf("android.os.BaseBundle#get","com.joaomgcd.autonotification.InterceptedNotification#K","com.joaomgcd.common.i1#Y0","com.joaomgcd.common.Q0#b") }
    val branchNames=setOf("getNotificationTEXT","getNotificationTEXT_LINES","getNotificationTitle","getNotificationText","getNotificationTITLE_BIG","getNotificationTITLE","getNotificationTickerText","G","findViewById","getText")
    val branchHooks=allHooks.filterKeys { it.name in branchNames }
    val hooks = allHooks.filterKeys { !isR18(it) && !isR19(it) && it !in postHooks && it !in tableHooks && it !in tagHooks && it !in nestedHooks && it !in branchHooks }
    val newHooks = allHooks.filterKeys { isR18(it) }
    check(hooks.keys.any { it.name == "onListenerConnected" })
    val registered = hooks.keys.filter { it.name in setOf("onCreateOptionsMenu", "onOptionsItemSelected", "finishWithTaskerIntent", "getTaskerIntentFromValues", "setResultOkAndFinish", "doForPref", "cancelAndFinish") }
    if (args[2] == "rollback") { check(registered.isEmpty()); check(hooks.keys.count { it.name == "onNotificationPosted" } == 1); check(hooks.size == 77); println("AN_GROUP_ROLLBACK_PASS"); return }
    if (args[2] == "comparison-rollback") {
        check(registered.size == 7 && hooks.size == 36)
        check(hooks.keys.none { it.name == "f0" || it.name.startsWith("getInvert") })
        val callback = hooks.entries.single { it.key.name == "d0" }.value
        val param = XC_MethodHook.MethodHookParam(com.joaomgcd.autonotification.InterceptedNotification(), arrayOf(com.joaomgcd.autonotification.intent.IntentInterceptNotification(), null))
        callback.beforeHookedMethod(param); param.result = false; callback.afterHookedMethod(param)
        check(AnFullHooks.health.snapshot().filters.single { it.kind == AnHealth.FilterKind.INTERCEPT }.rejected == 1L)
        check(AnFullHooks.health.snapshot().filterDetails.isEmpty())
        println("AN_COMPARISON_ROLLBACK_AGGREGATE_SURVIVES_PASS"); return
    }
    if (args[2] == "action-rollback") {
        check(registered.size == 7 && hooks.size == 80)
        check(hooks.keys.none { it.name in setOf("h", "i", "g0") })
        check(!AnFullHooks.health.snapshot().actionObserverReady)
        check(hooks.keys.any { it.name == "fillLocalVarsAndValues" })
        println("AN_ACTION_RESULT_ROLLBACK_QUERY_SURVIVES_PASS"); return
    }
    if (args[2] == "query-provenance-rollback") {
        check(registered.size == 7 && hooks.size == 79)
        check(hooks.keys.none { it.name in setOf("addArrayVariable", "getLocalVarAndValuesJSON") })
        val cb = hooks.entries.single { it.key.name == "fillLocalVarsAndValues" }.value
        val p = XC_MethodHook.MethodHookParam(IntentNotificationQuery(), arrayOf(hashMapOf("anjson" to "private")))
        cb.beforeHookedMethod(p); cb.afterHookedMethod(p)
        check(AnFullHooks.health.snapshot().query?.fields == 1 && AnFullHooks.health.snapshot().queryProvenance == null)
        println("AN_QUERY_PROVENANCE_ROLLBACK_SHAPE_SURVIVES_PASS"); return
    }
    if (args[2] == "preset-rollback") {
        check(registered.size == 7 && hooks.size == 84 && !AnPresetTransfer.available)
        println("AN_PRESET_TRANSFER_ROLLBACK_TEST_SURVIVES_PASS"); return
    }
    if (args[2] == "action-correlation-rollback") {
        check(hooks.keys.none { it.name == "k" || it.name == "reply" })
        check(AnFullHooks.health.snapshot().actionObserverReady)
        check(hooks.keys.any { it.name == "Q" }); println("AN_ACTION_CORRELATION_ROLLBACK_COUNTS_SURVIVE_PASS"); return
    }
    if (args[2] == "query-source-rollback") {
        check(hooks.keys.none { it.name in setOf("Q","J","N","I") })
        check(hooks.keys.any { it.name == "addArrayVariable" } && hooks.keys.any { it.name == "k" })
        println("AN_QUERY_SOURCE_ROLLBACK_ROUTES_SURVIVE_PASS"); return
    }
    if (args[2] == "filter-gate-rollback") {
        check(hooks.keys.none { it.name in setOf("getHasMediaSession", "k0", "T1") })
        check(hooks.keys.any { it.name == "d0" } && hooks.keys.any { it.name == "f0" })
        check(AnFullHooks.health.snapshot().ruleObserverReady && hooks.keys.any { it.name == "j0" })
        println("AN_FILTER_GATE_ROLLBACK_RULES_SURVIVE_PASS"); return
    }
    if (args[2] == "rule-observer-rollback") {
        check(hooks.keys.none { it.name == "j0" || it.declaringClass.name == "N2.c" })
        check(!AnFullHooks.health.snapshot().ruleObserverReady && hooks.keys.any { it.name == "d0" } && hooks.keys.any { it.name == "k0" })
        println("AN_STORED_RULE_OBSERVER_ROLLBACK_PASS"); return
    }
    check(registered.size == 7 && hooks.size == 85)
    if (args[2].startsWith("r18-")) {
        val expected = when (args[2]) {
            "r18-selection-rollback" -> 22
            "r18-dispatch-rollback" -> 6
            "r18-mapping-rollback" -> 22
            "r18-origin-rollback" -> 16
            else -> error("unknown mode")
        }
        check(newHooks.size == expected) { "R18 rollback ${args[2]}: ${newHooks.keys}" }
        println("AN_R18_INDEPENDENT_ROLLBACK_PASS ${args[2]}"); return
    }
    check(newHooks.size == 25) { "R18 roster: ${newHooks.keys}" }
    val fields = allHooks.filterKeys { isR19(it) }
    if (args[2] == "r19-field-rollback") { check(fields.isEmpty()); println("AN_R19_FIELD_ROLLBACK_PASS"); return }
    check(fields.size == 10) { "R19 roster: ${fields.keys}" }
    if(args[2]=="r22-nested-rollback") { check(nestedHooks.isEmpty());println("AN_R22_NESTED_ROLLBACK_PASS");return }
    check(nestedHooks.size==4) { "nested hooks $nestedHooks" }
    if(args[2]=="branch-rollback") { check(branchHooks.isEmpty());println("AN_F1B_BRANCH_ROLLBACK_PASS");return }
    check(branchHooks.size==10) { "branch hooks $branchHooks" }
    if (args[2].startsWith("f1d-")) {
        val postFailed=args[2]=="f1d-post-rollback"
        check(postHooks.size==if(postFailed) 0 else 1)
        check(tableHooks.size==if(postFailed || args[2]=="f1d-table-rollback") 0 else 1)
        check(tagHooks.size==if(postFailed || args[2]=="f1d-tag-rollback") 0 else 1)
        check(AnPresetTransfer.available && AnFullHooks.health.snapshot().ruleObserverReady)
        println("AN_F1D_INDEPENDENT_HOOK_ROLLBACK_PASS ${args[2]}");return
    }
    check(AnPresetTransfer.available && postHooks.size==1 && tableHooks.size==1 && tagHooks.size==1)
    check(AnFullHooks.health.snapshot().ruleObserverReady)
    val block = hooks.entries.single { it.key.name == "j0" }.value
    val snooze = hooks.entries.single { it.key.declaringClass.name == "N2.c" }.value
    val nativeNotification = com.joaomgcd.autonotification.InterceptedNotification()
    val nativeSnooze = com.joaomgcd.autonotification.snooze.json.InputSnooze()
    val sampleSbn = StatusBarNotification().apply { pkg = "com.example.app"; id = 1 }
    fun rule(cb: XC_MethodHook, arguments: Array<Any?>, result: Any?, receiver: Any? = null, failure: Boolean = false) {
        val param=XC_MethodHook.MethodHookParam(receiver,arguments); param.result=result
        if (failure) param.throwable=IllegalStateException("fixture")
        cb.afterHookedMethod(param)
    }
    rule(block,arrayOf(context,sampleSbn),true); rule(block,arrayOf(context,sampleSbn),false); rule(block,arrayOf(context,sampleSbn),null,failure=true)
    rule(block,arrayOf(context,"foreign"),true); rule(block,arrayOf(context,sampleSbn),true,receiver=nativeNotification)
    rule(snooze,arrayOf(nativeSnooze,nativeNotification),true); rule(snooze,arrayOf(nativeSnooze,nativeNotification),false)
    rule(snooze,arrayOf(nativeSnooze,nativeNotification),"foreign")
    check(AnFullHooks.health.snapshot().ruleObservations == AnHealth.RuleBoundary.entries.map { AnHealth.RuleObservation(it,1,1,1) })
    // Guard actual final native result identity, not only the earlier Save invocation.
    val saveOwner=ActivityConfigNotify();val (saveTitle,saveBody)=configure(saveOwner)
    val saveSession=AnDraftLifecycle.session(saveOwner)!!
    check(saveSession.stage("config_notification_title",null,"new"))
    val finishHook=hooks.entries.single { it.key.name=="finishWithTaskerIntent" }.value
    val serializeHook=hooks.entries.single { it.key.name=="getTaskerIntentFromValues" }.value
    val finalHook=hooks.entries.single { it.key.name=="setResultOkAndFinish" }.value
    fun finishParam()=XC_MethodHook.MethodHookParam(saveOwner,emptyArray())
    fun finishResult(result:Any)=XC_MethodHook.MethodHookParam(saveOwner,arrayOf(result)).also(finalHook::beforeHookedMethod)
    val dispatchHook=hooks.entries.single { it.key.name=="doForPref" }.value
    fun beginResult(owner:ActivityConfigNotify=saveOwner, output: (Bundle)->Unit={}, omitDispatch: Set<String> = emptySet(), foreignDispatch: Boolean = false, during:()->Unit={}):com.joaomgcd.common.tasker.IntentTaskerPlugin {
        val f=XC_MethodHook.MethodHookParam(owner,emptyArray());finishHook.beforeHookedMethod(f);check(!f.returnEarly)
        val result=com.joaomgcd.common.tasker.IntentTaskerPlugin()
        val encoded=XC_MethodHook.MethodHookParam(owner,emptyArray());serializeHook.beforeHookedMethod(encoded)
        during()
        val bundle=Bundle()
        val store=android.preference.PreferenceManager.getDefaultSharedPreferences(owner)
        val callback=com.joaomgcd.common.tasker.`PreferenceActivitySingle$10`()
        fun serialize(group:android.preference.PreferenceGroup) {
            for(i in 0 until group.preferenceCount) {
                val p=group.getPreference(i)
                if(p is android.preference.PreferenceGroup) { serialize(p);continue }
                if(!AnEnhancedEditor.isSerializedType(p) || p.key in omitDispatch) continue
                when(p) {
                    is android.preference.CheckBoxPreference -> bundle.putBoolean(p.key,store.getBoolean(p.key,false))
                    is android.preference.MultiSelectListPreference -> bundle.putStringArray(p.key,store.getStringSet(p.key,emptySet()).sorted().toTypedArray())
                    else -> bundle.putString(p.key,store.getString(p.key,null))
                }
                val dispatch=XC_MethodHook.MethodHookParam(owner,arrayOf(callback,if(foreignDispatch) com.joaomgcd.common.tasker.IntentTaskerPlugin() else result,p.key))
                dispatch.result=p;dispatchHook.afterHookedMethod(dispatch)
            }
        }
        serialize(owner.preferenceScreen)
        output(bundle);result.putExtra("com.twofortyfouram.locale.intent.extra.BUNDLE",bundle)
        encoded.result=result;serializeHook.afterHookedMethod(encoded)
        finishHook.afterHookedMethod(f);return result
    }
    // Actual native Save and Cancel hooks enforce the typed journal, including output roster.
    run {
        val typedOwner=ActivityConfigNotify();configure(typedOwner)
        val typedFlag=android.preference.CheckBoxPreference(typedOwner).apply { key="fixture_owned_flag";isChecked=false }
        typedOwner.preferenceScreen.addPreference(typedFlag)
        val typedSession=AnDraftLifecycle.session(typedOwner)!!
        val typedBaseline=AnEnhancedEditor.nativeTransactionSnapshot(typedOwner)!!
        check(typedSession.startNativeTransaction(typedBaseline));val typedTxn=typedSession.nativeTransaction()!!
        check(typedTxn.begin(typedFlag.key,typedBaseline));typedFlag.isChecked=true
        val pendingSave=XC_MethodHook.MethodHookParam(typedOwner,emptyArray());finishHook.beforeHookedMethod(pendingSave);check(pendingSave.returnEarly);finishHook.afterHookedMethod(pendingSave)
        val typedCancel=hooks.entries.single { it.key.name=="cancelAndFinish" }.value
        val pendingCancel=XC_MethodHook.MethodHookParam(typedOwner,emptyArray());typedCancel.beforeHookedMethod(pendingCancel);check(pendingCancel.returnEarly)
        check(typedTxn.confirm(AnEnhancedEditor.nativeTransactionSnapshot(typedOwner)))
        val wrongTyped=beginResult(typedOwner,output={it.putBoolean(typedFlag.key,false)})
        check(XC_MethodHook.MethodHookParam(typedOwner,arrayOf(wrongTyped)).also(finalHook::beforeHookedMethod).returnEarly)
        val goodTyped=beginResult(typedOwner)
        check(!XC_MethodHook.MethodHookParam(typedOwner,arrayOf(goodTyped)).also(finalHook::beforeHookedMethod).returnEarly)
        check(typedTxn.beginRestore(AnEnhancedEditor.nativeTransactionSnapshot(typedOwner)))
        check(typedTxn.begin(typedFlag.key,AnEnhancedEditor.nativeTransactionSnapshot(typedOwner)));typedFlag.isChecked=false
        check(typedTxn.confirm(AnEnhancedEditor.nativeTransactionSnapshot(typedOwner)))
        check(!XC_MethodHook.MethodHookParam(typedOwner,emptyArray()).also(typedCancel::beforeHookedMethod).returnEarly)
        println("AN_R22_TYPED_NATIVE_SAVE_CANCEL_PASS")
    }
    val refused=finishParam();finishHook.beforeHookedMethod(refused);check(refused.returnEarly && refused.result==true);finishHook.afterHookedMethod(refused)
    check(finishResult(com.joaomgcd.common.tasker.IntentTaskerPlugin()).returnEarly)
    saveTitle.text="new";val firstResult=beginResult()
    saveBody.text="new unrelated value";check(finishResult(firstResult).returnEarly)
    saveBody.text="old body";check(finishResult(firstResult).returnEarly) // refusal permanently retires this result
    val secondResult=beginResult();check(finishResult(firstResult).returnEarly && !finishResult(secondResult).returnEarly)
    check(finishResult(secondResult).returnEarly) // final handoff cannot be replayed
    val thirdResult=beginResult();saveTitle.text="external";check(finishResult(thirdResult).returnEarly)
    saveTitle.text="new";check(finishResult(thirdResult).returnEarly)
    val mutated=beginResult { saveBody.text="serializer changed a supported field" }
    check(finishResult(mutated).returnEarly)
    saveBody.text="old body"
    val nested=beginResult {
        val nestedCall=finishParam();finishHook.beforeHookedMethod(nestedCall);check(nestedCall.returnEarly);finishHook.afterHookedMethod(nestedCall)
        check(AnDraftLifecycle.hasActiveSaveFence(saveOwner))
    }
    check(finishResult(nested).returnEarly)
    val icon = com.joaomgcd.systemicons.SystemIconPreference(saveOwner).apply { key="config_action_1_icon" }
    val ringtone = android.preference.RingtonePreference(saveOwner).apply { key="notificaitionsound" }
    val checkbox = android.preference.CheckBoxPreference(saveOwner).apply { key="config_notification_persistent" }
    val multi = android.preference.MultiSelectListPreference(saveOwner).apply { key="fixture_multi" }
    val list = android.preference.ListPreference(saveOwner).apply { key="fixture_list" }
    listOf(icon,ringtone,checkbox,multi,list).forEach(saveOwner.preferenceScreen::addPreference)
    val storage = android.preference.PreferenceManager.getDefaultSharedPreferences(saveOwner)
    storage.edit().putString(icon.key,"fixture icon").putString(ringtone.key,"fixture sound").commit()
    val iconResult=beginResult();storage.edit().putString(icon.key,"changed icon").commit();check(finishResult(iconResult).returnEarly)
    val ringtoneResult=beginResult();storage.edit().putString(ringtone.key,"changed sound").commit();check(finishResult(ringtoneResult).returnEarly)
    val checkboxResult=beginResult();storage.edit().putBoolean(checkbox.key,true).commit();check(finishResult(checkboxResult).returnEarly)
    val multiResult=beginResult();storage.edit().putStringSet(multi.key,setOf("one","two")).commit();check(finishResult(multiResult).returnEarly)
    val listResult=beginResult();storage.edit().putString(list.key,"changed list").commit();check(finishResult(listResult).returnEarly)
    val storageResult=beginResult();storage.edit().putString(saveBody.key,"widget unchanged").commit();check(finishResult(storageResult).returnEarly)
    saveBody.text="old body"
    // Actual output must contain the exact staged text, including key presence and type.
    check(finishResult(beginResult(output={it.remove(saveTitle.key)})).returnEarly)
    check(finishResult(beginResult(output={it.putBoolean(saveTitle.key,true)})).returnEarly)
    check(finishResult(beginResult(output={it.putString(saveTitle.key,"wrong native output")})).returnEarly)
    check(finishResult(beginResult(output={it.putString(saveTitle.key,null)})).returnEarly)
    val outputChanged=beginResult()
    outputChanged.getBundleExtra("com.twofortyfouram.locale.intent.extra.BUNDLE").putString(saveTitle.key,"changed after serialization")
    check(finishResult(outputChanged).returnEarly)
    val metadataChanged=beginResult()
    metadataChanged.getBundleExtra("com.twofortyfouram.locale.intent.extra.BUNDLE").putString("fixture_native_metadata","native callback value")
    check(!finishResult(metadataChanged).returnEarly)
    // Full original roster parity includes all non-text fields and previously confirmed baselines.
    check(finishResult(beginResult(output={it.remove(icon.key)})).returnEarly)
    check(finishResult(beginResult(output={it.putString(ringtone.key,"bad ringtone")})).returnEarly)
    check(finishResult(beginResult(output={it.putString(checkbox.key,"true")})).returnEarly)
    check(finishResult(beginResult(output={it.putString(list.key,"bad list")})).returnEarly)
    check(finishResult(beginResult(output={it.putStringArray(multi.key,arrayOf("one","one"))})).returnEarly)
    check(finishResult(beginResult(output={it.putStringArray(multi.key,arrayOf("other","two"))})).returnEarly)
    check(finishResult(beginResult(omitDispatch=setOf(saveTitle.key))).returnEarly)
    check(finishResult(beginResult(foreignDispatch=true)).returnEarly)
    val orderChanged=beginResult()
    orderChanged.getBundleExtra("com.twofortyfouram.locale.intent.extra.BUNDLE").putStringArray(multi.key,arrayOf("two","one"))
    check(finishResult(orderChanged).returnEarly)
    check(!finishResult(beginResult()).returnEarly)
    // Native cancellation invalidates a deferred result; a late permission callback cannot
    // replace RESULT_CANCELED, including after the original Activity is destroyed.
    val cancelOwner=ActivityConfigNotify();val (cancelTitle,_)=configure(cancelOwner)
    val cancelSession=AnDraftLifecycle.session(cancelOwner)!!
    check(cancelSession.stage(cancelTitle.key,null,"draft"));cancelTitle.text="draft"
    val cancelResult=beginResult(cancelOwner)
    val cancelHook=hooks.entries.single { it.key.name=="cancelAndFinish" }.value
    val cancelParam=XC_MethodHook.MethodHookParam(cancelOwner,emptyArray())
    cancelHook.beforeHookedMethod(cancelParam);check(!cancelParam.returnEarly)
    cancelOwner.finishing=true;cancelHook.afterHookedMethod(cancelParam)
    check(AnDraftLifecycle.isNativeEditorRetired(cancelOwner))
    fun lateCancelResult()=XC_MethodHook.MethodHookParam(cancelOwner,arrayOf(cancelResult)).also(finalHook::beforeHookedMethod)
    check(lateCancelResult().returnEarly)
    app.callbacks.onActivityDestroyed(cancelOwner);cancelOwner.destroyed=true
    check(lateCancelResult().returnEarly)
    val cancelUi=ActivityConfigNotify();configure(cancelUi);app.callbacks.onActivityResumed(cancelUi)
    AnEnhancedEditor.open(cancelUi,AnFullHooks.health)
    val cancelDialog=AlertDialog.latest();check(cancelDialog.getButton(AlertDialog.BUTTON_NEUTRAL).text=="Cancel task")
    cancelDialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();AlertDialog.latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
    check(cancelUi.fixtureCancelCalls==0 && cancelDialog.isShowing)
    cancelDialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(cancelUi.fixtureCancelCalls==1 && cancelUi.finishing && !cancelDialog.isShowing && AnDraftLifecycle.isNativeEditorRetired(cancelUi))
    app.callbacks.onActivityDestroyed(cancelUi)
    println("AN_NATIVE_CANCEL_BOUNDARY_PASS")
    println("AN_NATIVE_TYPED_OUTPUT_PARITY_PASS")
    println("AN_NATIVE_LINKED_OUTPUT_PARITY_PASS")
    // Widget-only mutation is refused before original serialization.
    saveTitle.fixtureWidgetOnly("new");storage.edit().putString(saveTitle.key,"not confirmed").commit()
    val badSave=finishParam();finishHook.beforeHookedMethod(badSave);check(badSave.returnEarly)
    saveTitle.text="new"
    // A failed storage read cannot admit an older result or invoke native Save with linked changes.
    val readResult=beginResult();android.content.SharedPreferences.failRead=true
    check(finishResult(readResult).returnEarly)
    val readFailure=finishParam();finishHook.beforeHookedMethod(readFailure);check(readFailure.returnEarly)
    android.content.SharedPreferences.failRead=false
    // No scan of unrelated preferences; only exact native field values participate.
    val unrelatedResult=beginResult();storage.edit().putString("unrelated_private", "changed").commit();check(!finishResult(unrelatedResult).returnEarly)
    // Even previously cleared drafts must invalidate a deferred pre-edit result.
    val clearedOwner=ActivityConfigNotify();configure(clearedOwner)
    val beforeEdit=beginResult(clearedOwner)
    val cleared=AnDraftLifecycle.session(clearedOwner)!!;check(cleared.stage("config_notification_title",null,"temporary") && cleared.clear())
    check(cleared.hasEdited() && !cleared.hasChanges())
    fun clearedFinish(result:Any)=XC_MethodHook.MethodHookParam(clearedOwner,arrayOf(result)).also(finalHook::beforeHookedMethod)
    check(clearedFinish(beforeEdit).returnEarly)
    val fresh=beginResult(clearedOwner);check(!clearedFinish(fresh).returnEarly)
    app.callbacks.onActivityDestroyed(clearedOwner)
    println("AN_NATIVE_SERIALIZER_STORAGE_FENCE_PASS")
    val rotatedResult=beginResult()
    check(saveSession.acceptConfirmedBaseline(mapOf("config_notification_title" to "new", "config_notification_text" to "old body")))
    AnDraftLifecycle.invalidateNativeResult(saveOwner)
    val saveState=Bundle();app.callbacks.onActivitySaveInstanceState(saveOwner,saveState)
    check(saveState.keySet().size==2 && saveState.keySet().any { saveState.get(it)==true })
    saveOwner.changing=true;app.callbacks.onActivityDestroyed(saveOwner)
    val newOwner=ActivityConfigNotify();val (newTitle,newBody)=configure(newOwner);newTitle.text="new"
    app.callbacks.onActivityCreated(newOwner,saveState)
    check(AnDraftLifecycle.existing(newOwner)!=null && !AnDraftLifecycle.existing(newOwner)!!.hasChanges())
    fun newFinish(result:Any)=XC_MethodHook.MethodHookParam(newOwner,arrayOf(result)).also(finalHook::beforeHookedMethod)
    check(newFinish(rotatedResult).returnEarly)
    val currentResult=beginResult(newOwner);check(!newFinish(currentResult).returnEarly && newFinish(currentResult).returnEarly)
    app.callbacks.onActivityDestroyed(newOwner)
    // No in-memory recovery record: acknowledgement never authorizes a previously deferred result.
    val lostSaveOwner=ActivityConfigNotify();configure(lostSaveOwner);app.callbacks.onActivityCreated(lostSaveOwner,saveState)
    check(AnDraftLifecycle.lostDraft(lostSaveOwner));AnDraftLifecycle.acknowledgeLoss(lostSaveOwner)
    check(XC_MethodHook.MethodHookParam(lostSaveOwner,arrayOf(rotatedResult)).also(finalHook::beforeHookedMethod).returnEarly)
    app.callbacks.onActivityDestroyed(lostSaveOwner)
    println("AN_DEFERRED_NATIVE_RESULT_FENCE_PASS")
    val documentOwner = ActivityConfigNotify()
    val foreignOwner = ActivityConfigNotify()
    app.callbacks.onActivityResumed(documentOwner)
    val document = AnEditorModel.notifyPresets.values.first()
    check(AnPresetDocument.encode(document)!!.contentEquals(document.toByteArray(Charsets.UTF_8)))
    check(AnPresetDocument.read(java.io.ByteArrayInputStream(byteArrayOf(0xff.toByte()))) == null)
    check(AnPresetDocument.read(java.io.ByteArrayInputStream(ByteArray(AnPresetDocument.MAX_BYTES+1){65})) == null)
    check(AnPresetDocument.read(java.io.ByteArrayInputStream("invalid".toByteArray())) == null)
    check(AnPresetTransfer.request(documentOwner))
    val request = documentOwner.documentRequest
    val selectedUri = android.content.Intent("fixture").setData(android.net.Uri.parse("content://fixture/preset"))
    check(documentOwner.documentIntent.action == android.content.Intent.ACTION_OPEN_DOCUMENT && documentOwner.documentIntent.flags == android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    check(!AnPresetTransfer.request(documentOwner))
    check(!AnPresetTransfer.result(foreignOwner,request,-1,selectedUri))
    check(!AnPresetTransfer.result(documentOwner,request+1,-1,selectedUri))
    android.content.ContentResolver.document = document.toByteArray(Charsets.UTF_8)
    val resultHook = hooks.entries.single { it.key.name == "onActivityResult" }.value
    val resultParam = XC_MethodHook.MethodHookParam(documentOwner, arrayOf(request,-1,selectedUri))
    resultHook.beforeHookedMethod(resultParam)
    check(resultParam.returnEarly)
    repeat(100) { if (AnPresetTransfer.state(documentOwner) == AnPresetTransfer.State.READING) Thread.sleep(10) }
    check(AnPresetTransfer.raw(documentOwner) == document && AnPresetTransfer.raw(foreignOwner) == null)
    check(!AnPresetTransfer.result(documentOwner,request,-1,selectedUri))
    AnPresetTransfer.discard(documentOwner)
    check(AnPresetTransfer.request(documentOwner) && documentOwner.documentRequest != request)
    check(!AnPresetTransfer.result(documentOwner,request,-1,selectedUri))
    check(AnPresetTransfer.result(documentOwner,documentOwner.documentRequest,-1,android.content.Intent("fixture").setData(android.net.Uri.parse("file:///secret"))))
    check(AnPresetTransfer.state(documentOwner) == AnPresetTransfer.State.UNAVAILABLE)
    check(AnPresetTransfer.request(documentOwner))
    check(AnPresetTransfer.result(documentOwner,documentOwner.documentRequest,0,null))
    check(AnPresetTransfer.state(documentOwner) == AnPresetTransfer.State.CANCELLED)
    app.callbacks.onActivityDestroyed(documentOwner)
    check(AnPresetTransfer.state(documentOwner) == null)
    println("AN_PRESET_DOCUMENT_BOUNDARY_PASS")
    run {
        val fixture = AnNativeTest.arm(emptySet())!!
        check(AnEditorModel.parseNotifyImport(fixture.document)?.keys == setOf("notificaitionid","config_notification_title","config_notification_text"))
        check(AnNativeTest.arm(emptySet()) == null)
        val postHook = postHooks.values.single()
        val n = Notification().apply { extras.putString(Notification.EXTRA_TITLE, fixture.title) }
        val nativeInfo = com.joaomgcd.common8.NotificationInfo().apply { id = fixture.id }
        val fixtureSbn = StatusBarNotification().apply { id = fixture.androidId; pkg = target.pkg; notification = n }
        AnNativeTest.listener(fixtureSbn,false); check(AnNativeTest.snapshot()?.posted == 0)
        val skip = XC_MethodHook.MethodHookParam(nativeInfo, arrayOf(fixture.androidId,n,true))
        postHook.beforeHookedMethod(skip); postHook.afterHookedMethod(skip); check(AnNativeTest.snapshot()?.attempts == 0)
        val wrongId = XC_MethodHook.MethodHookParam(nativeInfo, arrayOf(fixture.androidId+1,n,false))
        postHook.beforeHookedMethod(wrongId); postHook.afterHookedMethod(wrongId); check(AnNativeTest.snapshot()?.attempts == 0)
        val wrongTitle = XC_MethodHook.MethodHookParam(nativeInfo,arrayOf(fixture.androidId,Notification(),false))
        postHook.beforeHookedMethod(wrongTitle); postHook.afterHookedMethod(wrongTitle); check(AnNativeTest.snapshot()?.attempts == 0)
        val pTest = XC_MethodHook.MethodHookParam(nativeInfo, arrayOf(fixture.androidId,n,false))
        postHook.beforeHookedMethod(pTest)
        check(AnNativeTest.snapshot()?.attempts == 1 && !pTest.returnEarly)
        pTest.result = n; postHook.afterHookedMethod(pTest); postHook.afterHookedMethod(pTest)
        check(AnNativeTest.snapshot()?.returned == 1)
        AnNativeTest.listener(StatusBarNotification().apply { id=fixture.androidId; notification=n }, false)
        check(AnNativeTest.snapshot()?.posted == 0)
        val postedHook = hooks.entries.single { it.key.name == "onNotificationPosted" }.value
        postedHook.afterHookedMethod(XC_MethodHook.MethodHookParam(ServiceNotificationIntercept(),arrayOf(fixtureSbn)))
        check(AnNativeTest.snapshot()?.posted == 1)
        AnNativeTest.listener(fixtureSbn,true); check(AnNativeTest.snapshot()?.removed == 1)
        val beforeExpiry=android.os.SystemClock.time
        android.os.SystemClock.time += 15*60_000L+1
        check(AnNativeTest.snapshot()==null)
        android.os.SystemClock.time=beforeExpiry
        AnNativeTest.stop(); postHook.afterHookedMethod(pTest); check(AnNativeTest.snapshot() == null)
        val tableFixture=AnNativeTest.arm(emptySet(),AnNativeTest.Kind.TABLE)!!
        val tableInfo=com.joaomgcd.common8.NotificationInfo().apply { id=tableFixture.id }
        val tableNote=Notification().apply { extras.putString(Notification.EXTRA_TITLE,tableFixture.title) }
        fun tablePost(owner:Any) { val p=XC_MethodHook.MethodHookParam(owner,arrayOf(tableFixture.androidId,tableNote,false));postHook.beforeHookedMethod(p);p.result=tableNote;postHook.afterHookedMethod(p) }
        tablePost(tableInfo);check(AnNativeTest.snapshot()?.attempts==0)
        val tableHook=tableHooks.values.single()
        val tableBuild=XC_MethodHook.MethodHookParam(null,arrayOf(com.joaomgcd.common8.NotificationInfoTable.b(),2,arrayOf("Bold","Plain"),emptyArray<String>(),false))
        tableBuild.result=tableInfo;tableHook.afterHookedMethod(tableBuild);check(AnNativeTest.snapshot()?.tableBuilds==1)
        tablePost(com.joaomgcd.common8.NotificationInfo().apply { id=tableFixture.id });check(AnNativeTest.snapshot()?.attempts==0)
        tablePost(tableInfo);tablePost(tableInfo);check(AnNativeTest.snapshot()?.let { it.attempts==1 && it.returned==1 }==true)
        AnNativeTest.stop();println("AN_R20_TABLE_NATIVE_BOUNDARY_PASS")
        // Isolated tag use is invocation-local; cleanup requires the actual tagged active post.
        val tagHook=tagHooks.values.single()
        fun getTag(owner:Any, original:String?=null):Any? {
            val call=XC_MethodHook.MethodHookParam(owner,emptyArray());call.result=original;tagHook.afterHookedMethod(call);return call.result
        }
        fun runTagged(change: (StatusBarNotification)->Unit, expect:Boolean, delayed:Boolean=false, callback:Boolean=true) {
            android.app.NotificationManager.active=emptyArray()
            android.os.Handler.fixtureCleanup=null
            val before=android.app.NotificationManager.cancelCalls
            val f=AnNativeTest.arm(emptySet(),isolate=true)!!
            val owner=com.joaomgcd.common8.NotificationInfo().apply { id=f.id }
            val note=Notification().apply { extras.putString(Notification.EXTRA_TITLE,f.title) }
            val call=XC_MethodHook.MethodHookParam(owner,arrayOf(f.androidId,note,false));postHook.beforeHookedMethod(call)
            check(getTag(Any())==null)
            val nested=XC_MethodHook.MethodHookParam(Any(),arrayOf(f.androidId+1,note,false));postHook.beforeHookedMethod(nested)
            check(getTag(owner)==null);postHook.afterHookedMethod(nested)
            val tag=getTag(owner) as String
            check(tag.startsWith("io.github.mikeyphw.autonexus.fixture.") && owner.tag==null)
            val active=StatusBarNotification().apply { id=f.androidId;pkg=target.pkg;notification=note;this.tag=tag;postTime=10 }
            if(!delayed) android.app.NotificationManager.active=arrayOf(active)
            call.result=note;postHook.afterHookedMethod(call)
            check(getTag(owner)==null && android.os.Handler.fixtureCleanup!=null)
            if(delayed) {
                android.app.NotificationManager.active=arrayOf(active)
                if(callback) AnNativeTest.listener(active,false)
            }
            change(active);android.os.Handler.fixtureCleanup.run();android.os.Handler.fixtureCleanup.run()
            check(android.app.NotificationManager.cancelCalls==before+(if(expect) 1 else 0))
            if(expect) check(android.app.NotificationManager.cancelledTag==tag && android.app.NotificationManager.cancelledId==f.androidId)
            check(AnNativeTest.snapshot()?.let{ it.tagged==1 && it.cleanupRequested==(if(expect) 1 else 0) && it.cleanupRefused==(if(expect) 0 else 1) }==true)
            AnNativeTest.stop()
        }
        runTagged({},true)
        runTagged({},true,delayed=true)
        runTagged({},false,delayed=true,callback=false)
        runTagged({ AnNativeTest.listener(it,true) },false)
        runTagged({it.postTime=11; AnNativeTest.listener(it,false);it.postTime=10},false)
        runTagged({it.postTime=11},false)
        runTagged({it.tag="other"},false)
        runTagged({it.pkg="other.app"},false)
        runTagged({it.notification=Notification()},false)
        runTagged({android.app.NotificationManager.active=arrayOf(it,StatusBarNotification().apply { id=it.id;pkg=it.pkg;tag=it.tag;postTime=it.postTime })},false)
        android.app.NotificationManager.active=emptyArray();android.os.Handler.fixtureCleanup=null
        val timeoutFixture=AnNativeTest.arm(emptySet(),isolate=true)!!
        val timeoutOwner=com.joaomgcd.common8.NotificationInfo().apply { id=timeoutFixture.id;timeout=1L }
        val timeoutNote=Notification().apply { extras.putString(Notification.EXTRA_TITLE,timeoutFixture.title) }
        val timeoutCall=XC_MethodHook.MethodHookParam(timeoutOwner,arrayOf(timeoutFixture.androidId,timeoutNote,false))
        postHook.beforeHookedMethod(timeoutCall);check(getTag(timeoutOwner)==null);timeoutCall.result=timeoutNote;postHook.afterHookedMethod(timeoutCall)
        check(android.os.Handler.fixtureCleanup==null && AnNativeTest.snapshot()?.tagged==0);AnNativeTest.stop()
        fun refuseTag(existing:String?, duplicate:Boolean) {
            val f=AnNativeTest.arm(emptySet(),isolate=true)!!
            val owner=com.joaomgcd.common8.NotificationInfo().apply { id=f.id; tag=existing }
            val note=Notification().apply { extras.putString(Notification.EXTRA_TITLE,f.title) }
            val call=XC_MethodHook.MethodHookParam(owner,arrayOf(f.androidId,note,false));postHook.beforeHookedMethod(call)
            val first=getTag(owner,existing)
            if(existing!=null) check(first==existing) else check(first is String)
            if(duplicate) check(getTag(owner)==null)
            call.result=note;postHook.afterHookedMethod(call)
            check(android.os.Handler.fixtureCleanup==null);AnNativeTest.stop()
        }
        refuseTag("original-tag",false);refuseTag(null,true)
        val stopped=AnNativeTest.arm(emptySet(),isolate=true)!!
        val stoppedOwner=com.joaomgcd.common8.NotificationInfo().apply{id=stopped.id}
        val stoppedNote=Notification().apply{extras.putString(Notification.EXTRA_TITLE,stopped.title)}
        val stoppedCall=XC_MethodHook.MethodHookParam(stoppedOwner,arrayOf(stopped.androidId,stoppedNote,false))
        postHook.beforeHookedMethod(stoppedCall);val stoppedTag=getTag(stoppedOwner) as String
        android.app.NotificationManager.active=arrayOf(StatusBarNotification().apply{id=stopped.androidId;pkg=target.pkg;tag=stoppedTag;notification=stoppedNote;postTime=20})
        stoppedCall.result=stoppedNote;postHook.afterHookedMethod(stoppedCall)
        val stoppedTask=android.os.Handler.fixtureCleanup;val beforeStop=android.app.NotificationManager.cancelCalls
        AnNativeTest.stop();stoppedTask.run();check(android.app.NotificationManager.cancelCalls==beforeStop)
        runTagged({android.app.NotificationManager.failRead=true},false)
        android.app.NotificationManager.failRead=false
        runTagged({android.app.NotificationManager.failCancel=true},false)
        android.app.NotificationManager.failCancel=false
        println("AN_R21_ISOLATED_FIXTURE_CLEANUP_PASS")

        println("AN_USER_RUN_NATIVE_TEST_OBSERVATION_BOUNDARY_PASS")
        val ownerDraft=AnDraftSession()
        val owned=AnNativeTest.arm(emptySet(),owner=ownerDraft)!!
        check(AnNativeTest.canStage(owned,ownerDraft))
        check(!AnNativeTest.canStage(owned,AnDraftSession()))
        AnNativeTest.stop();check(!AnNativeTest.canStage(owned,ownerDraft))
        println("AN_F1D_FIXTURE_DRAFT_OWNER_PASS")
    }
    val a = ActivityConfigNotify(); configure(a); val menu = Menu()
    val created = hooks.entries.single { it.key.name == "onCreateOptionsMenu" }.value
    created.afterHookedMethod(XC_MethodHook.MethodHookParam(a, arrayOf(menu)).apply { result = true })
    val item = menu.findItem(0x00a90101); check(item != null)
    val selected = hooks.entries.single { it.key.name == "onOptionsItemSelected" }.value
    val foreign = XC_MethodHook.MethodHookParam(ActivityConfigNotify(), arrayOf(item)); selected.beforeHookedMethod(foreign); check(foreign.result == null)
    val own = XC_MethodHook.MethodHookParam(a, arrayOf(item)); selected.beforeHookedMethod(own); check(own.result == true)
    val listener = ServiceNotificationIntercept()
    hooks.entries.single { it.key.name == "onListenerConnected" }.value.afterHookedMethod(XC_MethodHook.MethodHookParam(listener, emptyArray()))
    check(AnFullHooks.health.snapshot().connection == AnHealth.Connection.CONNECTED)
    hooks.entries.single { it.key.name == "onStartListening" }.value.afterHookedMethod(XC_MethodHook.MethodHookParam(ServiceTile40(), emptyArray()))
    check(AnFullHooks.health.snapshot().tiles.last()?.state == 2)
    val gate = hooks.entries.single { it.key.name == "d0" }.value
    val notification = com.joaomgcd.autonotification.InterceptedNotification()
    val filter = com.joaomgcd.autonotification.intent.IntentInterceptNotification()
    val comparison = hooks.entries.single { it.key.name == "f0" }.value
    val titleMarker = hooks.entries.single { it.key.name == "getInvertTitle" && it.key.declaringClass == filter.javaClass }.value
    val packageMarker = hooks.entries.single { it.key.name == "getInvertPackage" && it.key.declaringClass == filter.javaClass }.value
    fun compare(receiver: Any, result: Boolean) {
        val p = XC_MethodHook.MethodHookParam(receiver, arrayOf("private-text", "private-filter", false, false, false, false))
        comparison.beforeHookedMethod(p); p.result = result; comparison.afterHookedMethod(p)
        check(p.result == result)
    }
    val outer = XC_MethodHook.MethodHookParam(notification, arrayOf(filter, null))
    gate.beforeHookedMethod(outer)
    packageMarker.afterHookedMethod(XC_MethodHook.MethodHookParam(filter, emptyArray()).apply { result=false })
    compare(notification, true)
    val unknown = XC_MethodHook.MethodHookParam(notification, arrayOf(object : F2.g {}, null))
    gate.beforeHookedMethod(unknown); compare(notification, false); unknown.result = true; gate.afterHookedMethod(unknown)
    titleMarker.afterHookedMethod(XC_MethodHook.MethodHookParam(filter, emptyArray()).apply { result=false })
    compare(com.joaomgcd.autonotification.InterceptedNotification(), true)
    compare(notification, false)
    outer.result = false; gate.afterHookedMethod(outer)
    check(outer.result == false)
    val detail = AnFullHooks.health.snapshot().filterDetails.single()
    check(detail == AnFilterTrace.Result(AnHealth.FilterKind.INTERCEPT, false, listOf(
        AnFilterTrace.Count(AnFilterTrace.Criterion.PACKAGE,1,0), AnFilterTrace.Count(AnFilterTrace.Criterion.TITLE,0,1)),false))
    check(detail.decisiveCriteria == listOf(AnFilterTrace.Criterion.TITLE))
    compare(notification, true)
    check(AnFullHooks.health.snapshot().filterDetails.single() == detail)
    val second = XC_MethodHook.MethodHookParam(notification, arrayOf(filter, null))
    gate.beforeHookedMethod(second); compare(notification,false); compare(notification,true); second.result = true; gate.afterHookedMethod(second)
    check(AnFullHooks.health.snapshot().filterDetails.single().comparisons == listOf(AnFilterTrace.Count(AnFilterTrace.Criterion.UNCLASSIFIED,1,1)))
    val failure = XC_MethodHook.MethodHookParam(notification, arrayOf(filter, null))
    gate.beforeHookedMethod(failure); compare(notification,false); failure.throwable = IllegalStateException(); gate.afterHookedMethod(failure)
    check(AnFullHooks.health.snapshot().filterDetails.single().accepted)
    check(AnFullHooks.health.snapshot().filters.single { it.kind == AnHealth.FilterKind.INTERCEPT }.let { it.accepted == 1L && it.rejected == 1L })
    check(AnFullHooks.health.snapshot().filters.sumOf { it.accepted + it.rejected } == 2L)
    check(!AnFullHooks.health.snapshot().toString().contains("private-text"))
    val typeGate = hooks.entries.single { it.key.name == "matchesNotificationType" && it.key.declaringClass == filter.javaClass }.value
    val typed = XC_MethodHook.MethodHookParam(notification,arrayOf(filter,null))
    gate.beforeHookedMethod(typed)
    typeGate.afterHookedMethod(XC_MethodHook.MethodHookParam(filter,arrayOf(notification)).apply { result=false })
    typed.result=false;gate.afterHookedMethod(typed)
    check(AnFullHooks.health.snapshot().filterDetails.single().eventTypeRejected)
    val mediaGetter = hooks.entries.single { it.key.name == "getHasMediaSession" && it.key.declaringClass == filter.javaClass }.value
    val mediaNative = hooks.entries.single { it.key.name == "t" }.value
    val mediaFrame = XC_MethodHook.MethodHookParam(notification,arrayOf(filter,null))
    gate.beforeHookedMethod(mediaFrame)
    mediaGetter.afterHookedMethod(XC_MethodHook.MethodHookParam(filter,emptyArray()).apply { result=true })
    mediaNative.afterHookedMethod(XC_MethodHook.MethodHookParam(notification,emptyArray()).apply { result=false })
    mediaFrame.result=false;gate.afterHookedMethod(mediaFrame)
    check(AnFullHooks.health.snapshot().filterDetails.single().decisiveGates == listOf(AnFilterTrace.Gate.MEDIA))
    check(AnFullHooks.health.snapshot().ruleObserverReady)
    println("AN_NATIVE_FILTER_REQUIRED_CONDITION_PASS")
    val query = hashMapOf("private" to "do-not-retain", "anjson" to "private JSON", "antexts1" to "secret")
    val queryHook = hooks.entries.single { it.key.name == "fillLocalVarsAndValues" }.value
    val arrayHook = hooks.entries.single { it.key.name == "addArrayVariable" }.value
    val jsonHook = hooks.entries.single { it.key.name == "getLocalVarAndValuesJSON" }.value
    fun arrayRoute(map: Any, name: String, values: Array<String>, error: Boolean = false) {
        val param = XC_MethodHook.MethodHookParam(null,arrayOf(map,name,values,null,null))
        if (error) param.throwable = IllegalStateException("private array error")
        arrayHook.afterHookedMethod(param)
    }
    val queryParam = XC_MethodHook.MethodHookParam(IntentNotificationQuery(), arrayOf(query))
    arrayRoute(query,"antexts",arrayOf("outside")) // outside invocation ignored
    queryHook.beforeHookedMethod(queryParam)
    val produced = arrayOf("private native text", "private second")
    val source = hooks.entries.single { it.key.name == "Q" }.value
    source.afterHookedMethod(XC_MethodHook.MethodHookParam(notification,emptyArray()).apply { result=produced })
    arrayRoute(query,"antexts",produced)
    arrayRoute(hashMapOf<String,String>(),"antexts",arrayOf("wrong map"))
    arrayRoute(query,"custom_private_name",arrayOf("private value"))
    val inner = XC_MethodHook.MethodHookParam(IntentNotificationQuery(), arrayOf(hashMapOf("anjson" to "private inner")))
    queryHook.beforeHookedMethod(inner)
    arrayRoute(query,"antexts",arrayOf("wrong nested map"))
    queryHook.afterHookedMethod(inner)
    arrayRoute(query,"animagesbig",arrayOf("private image"),true)
    val jsonResult = String(charArrayOf('p','r','i','v','a','t','e'))
    jsonHook.afterHookedMethod(XC_MethodHook.MethodHookParam(null,arrayOf(context,"an",Any())).apply { result = jsonResult })
    query["anjson"] = jsonResult
    queryHook.afterHookedMethod(queryParam)
    val provenance = AnFullHooks.health.snapshot().queryProvenance!!
    check(provenance.routes == listOf(AnQueryTrace.Observation(AnQueryTrace.Route.TEXTS,1,2L,0,1),AnQueryTrace.Observation(AnQueryTrace.Route.BIG_IMAGES,0,0L,1),AnQueryTrace.Observation(AnQueryTrace.Route.JSON,1,null,0,outputIdentityConfirmed=true)))
    check(listOf("private native text","custom_private_name","private JSON value","private array error").none { it in provenance.toString() })
    println("AN_QUERY_PROVENANCE_BOUNDARY_PASS")
    check(AnFullHooks.health.snapshot().query == AnHealth.QueryShape(3,3,0,0,false,listOf(AnHealth.KnownOutput("anjson",1,1,0,0), AnHealth.KnownOutput("antexts",1,1,0,0))))
    check(XposedBridge.logs.none { "do-not-retain" in it })
    check(AnFullHooks.health.snapshot().actionObserverReady)
    val privateResult = ActionFireResult(false,false,"user-private-error","private message")
    fun action(name: String, receiver: Any?, value: Any?, exception: Throwable? = null) {
        val callback = hooks.entries.single { it.key.name == name }.value
        val param = XC_MethodHook.MethodHookParam(receiver, arrayOf("secret reply text"))
        param.result = value; param.throwable = exception
        callback.afterHookedMethod(param)
        check(param.result === value && param.throwable === exception)
    }
    action("h",null,ActionFireResult(true,false,null,null))
    action("i",null,privateResult)
    action("g0",notification,ActionFireResult(false,false,"cancelled","private cancellation text"))
    action("g0",notification,ActionFireResult(false,false,"noargs","private remote input text"))
    action("g0",notification,null,IllegalStateException("secret exception message"))
    action("g0",notification,Any())
    action("g0",notification,privateResult)
    action("g0",notification,ActionFireResult(true,true,null,null))
    action("h",notification,ActionFireResult(true,false,null,null))
    action("g0",Any(),ActionFireResult(true,false,null,null))
    val counts = AnFullHooks.health.snapshot().actionResults
    check(counts.sumOf { it.count } == 8L)
    fun count(boundary: AnHealth.ActionBoundary, outcome: AnHealth.ActionOutcome) = counts.single { it.boundary == boundary && it.outcome == outcome }.count
    check(count(AnHealth.ActionBoundary.ACTION, AnHealth.ActionOutcome.SUCCESS) == 1L)
    check(count(AnHealth.ActionBoundary.NAMED_REPLY, AnHealth.ActionOutcome.FAILED) == 1L)
    check(count(AnHealth.ActionBoundary.DIRECT_REPLY, AnHealth.ActionOutcome.CANCELLED) == 2L)
    check(count(AnHealth.ActionBoundary.DIRECT_REPLY, AnHealth.ActionOutcome.NO_REMOTE_INPUT) == 1L)
    check(count(AnHealth.ActionBoundary.DIRECT_REPLY, AnHealth.ActionOutcome.EXCEPTION) == 1L)
    check(count(AnHealth.ActionBoundary.DIRECT_REPLY, AnHealth.ActionOutcome.UNKNOWN) == 1L)
    check(count(AnHealth.ActionBoundary.DIRECT_REPLY, AnHealth.ActionOutcome.FAILED) == 1L)
    check(listOf("user-private-error","private message","secret reply text","secret exception message").none { it in AnFullHooks.health.snapshot().toString() || XposedBridge.logs.any { log -> it in log } })
    val named = hooks.entries.single { it.key.name == "i" }.value
    val registry = hooks.entries.single { it.key.name == "k" }.value
    val reply = hooks.entries.single { it.key.name == "reply" }.value
    val nativeResult = ActionFireResult(true,false,null,null)
    val outerAction = XC_MethodHook.MethodHookParam(null,arrayOf(context,"private id","private reply",false))
    named.beforeHookedMethod(outerAction)
    val regParam = XC_MethodHook.MethodHookParam(com.joaomgcd.autonotification.i(),emptyArray())
    registry.beforeHookedMethod(regParam)
    val replyParam = XC_MethodHook.MethodHookParam(null,emptyArray())
    reply.beforeHookedMethod(replyParam);replyParam.result=nativeResult;reply.afterHookedMethod(replyParam)
    regParam.result=nativeResult;registry.afterHookedMethod(regParam)
    outerAction.result=nativeResult;named.afterHookedMethod(outerAction)
    check(AnFullHooks.health.snapshot().actionCorrelations.single().let { it.registry==AnActionTrace.Evidence.RETURNED_SAME_RESULT && it.reply==AnActionTrace.Evidence.RETURNED_SAME_RESULT })
    val absent = XC_MethodHook.MethodHookParam(null,emptyArray()); named.beforeHookedMethod(absent)
    val missing = ActionFireResult(false,false,"noaction","private message")
    val missingParam = XC_MethodHook.MethodHookParam(com.joaomgcd.autonotification.i(),emptyArray())
    registry.beforeHookedMethod(missingParam);missingParam.result=missing;registry.afterHookedMethod(missingParam)
    absent.result=missing;named.afterHookedMethod(absent)
    check(AnFullHooks.health.snapshot().actionCorrelations.single().let { it.outcome==AnHealth.ActionOutcome.NO_REGISTERED_ACTION && it.registry==AnActionTrace.Evidence.RETURNED_SAME_RESULT && it.reply==AnActionTrace.Evidence.NOT_OBSERVED })
    println("AN_NATIVE_ACTION_CORRELATION_BOUNDARY_PASS")
    println("AN_ACTION_RESULT_BOUNDARY_PASS")
    // Exact R18 callback sequence with distinct original and selected objects.
    fun hook(owner:String, name:String, arity:Int) = allHooks.entries.single { it.key.declaringClass.name == owner && it.key.name == name && it.key.parameterCount == arity }.value
    val np = "com.joaomgcd.autonotification."
    val fire = hook(np+"intent.IntentNotificationQuery","fire",0)
    val choose = hook("w2.s","j",2); val clone = hook("w2.s","h",0)
    val qOwner=IntentNotificationQuery(); val config=w2.m(qOwner)
    val candidate=com.joaomgcd.autonotification.InterceptedNotification(); val removed=com.joaomgcd.autonotification.InterceptedNotification()
    val roster=w2.s().apply { add(candidate);add(removed) }; val chosen=w2.s().apply { add(candidate) }
    fun prepareSelection() {
        val fp=XC_MethodHook.MethodHookParam(qOwner,emptyArray());fire.beforeHookedMethod(fp)
        val sp=XC_MethodHook.MethodHookParam(roster,arrayOf(context,config));choose.beforeHookedMethod(sp)
        clone.afterHookedMethod(XC_MethodHook.MethodHookParam(roster,emptyArray()).apply { result=w2.s().apply { addAll(roster) } })
        hook(np+"InterceptedNotification","k0",1).afterHookedMethod(XC_MethodHook.MethodHookParam(removed,arrayOf(qOwner)).apply { result=false })
        sp.result=chosen;choose.afterHookedMethod(sp);qOwner.fixtureStored(chosen);fp.result=nativeResult;fire.afterHookedMethod(fp)
    }
    prepareSelection()
    val selectedOutput=hashMapOf<String,Any>()
    val fill=XC_MethodHook.MethodHookParam(qOwner,arrayOf(selectedOutput));queryHook.beforeHookedMethod(fill)
    val extract=arrayOf("private extraction")
    source.afterHookedMethod(XC_MethodHook.MethodHookParam(candidate,emptyArray()).apply { result=extract })
    arrayRoute(selectedOutput,"antexts",extract)
    hook(np+"intent.IntentNotificationQuery","U",3).afterHookedMethod(XC_MethodHook.MethodHookParam(qOwner,arrayOf(selectedOutput,arrayListOf("private custom"),extract)))
    queryHook.afterHookedMethod(fill)
    check(AnFullHooks.health.snapshot().querySelection?.let { it.complete && it.boundToOutput && it.candidates==2 && it.selected==1 && it.excluded==1 && it.groupRejected==1 } == true)
    check(AnFullHooks.health.snapshot().queryProvenance!!.routes.single().let { it.selectedSourceCalls==1 && it.customMappingCalls==1 })
    val mappedOutput = hashMapOf<String,Any>(); val mappedFill = XC_MethodHook.MethodHookParam(qOwner,arrayOf(mappedOutput));queryHook.beforeHookedMethod(mappedFill)
    val built = arrayListOf("private action")
    val buildHook = hook(np+"intent.IntentNotificationQuery","u",3)
    buildHook.afterHookedMethod(XC_MethodHook.MethodHookParam(qOwner,arrayOf(built,"private",F2.z0())))
    buildHook.afterHookedMethod(XC_MethodHook.MethodHookParam(qOwner,arrayOf(built,"private",F2.A0())))
    arrayRoute(mappedOutput,"aninternalactions",arrayOf("private action"))
    val listHook = allHooks.entries.single { it.key.name == "addArrayVariable" && it.key.parameterCount == 3 && it.key.parameterTypes[2] == List::class.java }.value
    listHook.afterHookedMethod(XC_MethodHook.MethodHookParam(null,arrayOf(mappedOutput,"aninternalactions",built)))
    queryHook.afterHookedMethod(mappedFill)
    check(AnFullHooks.health.snapshot().queryProvenance!!.internalActionListBound)
    prepareSelection()
    val jsonValue=String(charArrayOf('j','s','o','n')); val jsonOutput=hashMapOf<String,Any>("anjson" to jsonValue)
    val jf=XC_MethodHook.MethodHookParam(qOwner,arrayOf(jsonOutput));queryHook.beforeHookedMethod(jf)
    jsonHook.afterHookedMethod(XC_MethodHook.MethodHookParam(null,arrayOf(context,"an",chosen)).apply { result=jsonValue });queryHook.afterHookedMethod(jf)
    check(AnFullHooks.health.snapshot().queryProvenance!!.jsonSelectionBound)
    // R19 descriptor -> exact selected Android notification -> native output identity.
    candidate.fixtureOrigin(sampleSbn,null,null)
    prepareSelection()
    val fieldOutput=hashMapOf<String,Any>(); val fieldFill=XC_MethodHook.MethodHookParam(qOwner,arrayOf(fieldOutput));queryHook.beforeHookedMethod(fieldFill)
    val tp="com.joaomgcd.common.tasker."
    val scalarHook=hook(tp+"TaskerVariableClass","getValue",1)
    val mapHook=hook(tp+"IntentTaskerPlugin","getLocalVarAndValues",4)
    val titleDescriptor=com.joaomgcd.common.tasker.TaskerVariableClass(candidate.javaClass.getDeclaredMethod("getNotificationTITLE"),"antitle",false,false)
    val mp=XC_MethodHook.MethodHookParam(null,arrayOf(context,"an",chosen,arrayListOf<Any>()));mapHook.beforeHookedMethod(mp)
    val scalar=XC_MethodHook.MethodHookParam(titleDescriptor,arrayOf(candidate));scalarHook.beforeHookedMethod(scalar)
    val title=String(charArrayOf('t','i','t','l','e'));scalar.result=title;scalarHook.afterHookedMethod(scalar)
    val nativeMap=hashMapOf<String,Any>("antitle1" to title,"antitle" to title);mp.result=nativeMap;mapHook.afterHookedMethod(mp);fieldOutput.putAll(nativeMap)
    val textArray=arrayOf(String(charArrayOf('x')));source.afterHookedMethod(XC_MethodHook.MethodHookParam(candidate,emptyArray()).apply { result=textArray })
    fieldOutput["antexts1"]=textArray[0];arrayRoute(fieldOutput,"antexts",textArray)
    fieldOutput["private custom"]=textArray[0];hook(np+"intent.IntentNotificationQuery","U",3).afterHookedMethod(XC_MethodHook.MethodHookParam(qOwner,arrayOf(fieldOutput,arrayListOf("private custom"),textArray)))
    queryHook.afterHookedMethod(fieldFill)
    val fieldResult=AnFullHooks.health.snapshot().queryFields!!
    check(fieldResult.rows.single { it.getter=="getNotificationTITLE" }.let { it.state==AnQueryFieldTrace.State.CONFIRMED && it.assignments==2 }) { fieldResult.toString() }
    check(fieldResult.rows.count { it.state==AnQueryFieldTrace.State.CONFIRMED }==3 && fieldResult.unattributedMapEntries==0)
    check(!fieldResult.toString().contains("private custom"))
    // Real callback wiring: direct cache, direct extras, view identity, and mismatched outputs.
    fun branchCase(getter:String, variable:String, mode:String): AnQueryBranchTrace.Branch {
        val secret=String(charArrayOf('p','r','i','v','a','t','e'))
        candidate.fixtureCache(if(mode=="cache") secret else null,null)
        prepareSelection()
        val output=hashMapOf<String,Any>();val q=XC_MethodHook.MethodHookParam(qOwner,arrayOf(output));queryHook.beforeHookedMethod(q)
        val m=XC_MethodHook.MethodHookParam(null,arrayOf(context,"an",chosen,arrayListOf<Any>()));mapHook.beforeHookedMethod(m)
        val d=com.joaomgcd.common.tasker.TaskerVariableClass(candidate.javaClass.getDeclaredMethod(getter),variable,false,false)
        val read=XC_MethodHook.MethodHookParam(d,arrayOf(candidate));scalarHook.beforeHookedMethod(read)
        val g=hook(np+"InterceptedNotification",getter,0);val gp=XC_MethodHook.MethodHookParam(candidate,emptyArray());g.beforeHookedMethod(gp)
        if(mode=="extra" || mode=="foreign-extra") {
            val b=Bundle();hook(np+"InterceptedNotification","K",0).afterHookedMethod(XC_MethodHook.MethodHookParam(candidate,emptyArray()).apply { result=b })
            hook("android.os.BaseBundle","get",1).afterHookedMethod(XC_MethodHook.MethodHookParam(if(mode=="extra") b else Bundle(),arrayOf("android.text")).apply { result=secret })
        }
        if(mode=="view" || mode=="foreign-view" || mode=="foreign-result") {
            val root=android.view.ViewGroup();val view=android.widget.TextView(context)
            hook(np+"InterceptedNotification","G",0).afterHookedMethod(XC_MethodHook.MethodHookParam(candidate,emptyArray()).apply { result=root })
            hook("android.view.View","findViewById",1).afterHookedMethod(XC_MethodHook.MethodHookParam(root,arrayOf(0x01020016)).apply { result=view })
            hook("android.widget.TextView","getText",0).afterHookedMethod(XC_MethodHook.MethodHookParam(if(mode=="foreign-view") android.widget.TextView(context) else view,emptyArray()).apply { result=secret })
        }
        gp.result=secret;g.afterHookedMethod(gp)
        val actual=if(mode=="foreign-result") String(secret.toCharArray()) else secret
        read.result=actual;scalarHook.afterHookedMethod(read)
        val native=hashMapOf<String,Any>(variable+"1" to actual,variable to actual);m.result=native;mapHook.afterHookedMethod(m);output.putAll(native);queryHook.afterHookedMethod(q)
        val row=AnFullHooks.health.snapshot().queryFields!!.rows.single()
        check(row.state==AnQueryFieldTrace.State.CONFIRMED && "private" !in row.toString())
        return row.branch
    }
    check(branchCase("getNotificationTEXT","antext","cache")==AnQueryBranchTrace.Branch.CACHE_ORIGIN_UNKNOWN)
    check(branchCase("getNotificationTEXT","antext","extra")==AnQueryBranchTrace.Branch.DIRECT_EXTRA)
    check(branchCase("getNotificationTEXT","antext","foreign-extra")==AnQueryBranchTrace.Branch.UNKNOWN)
    check(branchCase("getNotificationTitle","antitle","view")==AnQueryBranchTrace.Branch.VIEW_TEXT_IDENTITY)
    check(branchCase("getNotificationTitle","antitle","foreign-view")==AnQueryBranchTrace.Branch.UNKNOWN)
    check(branchCase("getNotificationTitle","antitle","foreign-result")==AnQueryBranchTrace.Branch.UNKNOWN)
    println("AN_F1B_NATIVE_BRANCH_BOUNDARY_PASS")
    val capture=AnFullHooks.health.queryPreview;val marker=capture.prepare()!!
    val captureEditor=ActivityConfigNotificationQuery();check(capture.arm(captureEditor,marker,true))
    val captureScreen=android.preference.PreferenceScreen(captureEditor)
    val selectorPref=EditTextPreference(captureEditor).apply { key="TextNames";text=marker }
    val captureJson=android.preference.CheckBoxPreference(captureEditor).apply { key="GetAsJson";isChecked=true }
    captureScreen.addPreference(selectorPref);captureScreen.addPreference(captureJson);captureEditor.preferenceScreen=captureScreen
    AnDraftLifecycle.invalidateNativeResult(captureEditor)
    val captureResult=com.joaomgcd.common.tasker.IntentTaskerPlugin()
    val cf=XC_MethodHook.MethodHookParam(captureEditor,emptyArray());finishHook.beforeHookedMethod(cf);check(!cf.returnEarly)
    val cs=XC_MethodHook.MethodHookParam(captureEditor,emptyArray());serializeHook.beforeHookedMethod(cs)
    val cCallback=com.joaomgcd.common.tasker.`PreferenceActivitySingle$10`()
    for(pref in listOf(selectorPref,captureJson)) dispatchHook.afterHookedMethod(XC_MethodHook.MethodHookParam(captureEditor,arrayOf(cCallback,captureResult,pref.key)).apply { result=pref })
    val configBundle=android.os.Bundle().apply { putString("TextNames",marker);putBoolean("GetAsJson",true) }
    captureResult.putExtra("com.twofortyfouram.locale.intent.extra.BUNDLE",configBundle);cs.result=captureResult;serializeHook.afterHookedMethod(cs);finishHook.afterHookedMethod(cf)
    val actualSave=XC_MethodHook.MethodHookParam(captureEditor,arrayOf(captureResult));finalHook.beforeHookedMethod(actualSave);check(!actualSave.returnEarly)
    check(capture.snapshot().state==AnQueryPreviewCapture.State.WAITING_SAVE)
    captureEditor.finishing=true;finalHook.afterHookedMethod(actualSave);check(capture.snapshot().state==AnQueryPreviewCapture.State.ARMED)
    qOwner.putExtra("com.twofortyfouram.locale.intent.extra.BUNDLE",configBundle)
    prepareSelection()
    val jout=hashMapOf<String,Any>();val jfill=XC_MethodHook.MethodHookParam(qOwner,arrayOf(jout));queryHook.beforeHookedMethod(jfill)
    val jp=XC_MethodHook.MethodHookParam(null,arrayOf(context,"an",chosen));jsonHook.beforeHookedMethod(jp)
    val childHook=hook(tp+"IntentTaskerPluginHelper$"+"Companion","getLocalVarAndValuesJSON$"+"getSingleObject",5)
    val child=XC_MethodHook.MethodHookParam(null,arrayOf(context,"an",chosen,arrayListOf<Any>(),candidate));childHook.beforeHookedMethod(child)
    val jread=XC_MethodHook.MethodHookParam(titleDescriptor,arrayOf(candidate));scalarHook.beforeHookedMethod(jread);jread.result=title;scalarHook.afterHookedMethod(jread)
    val obj=org.json.JSONObject().put("antitle",title)
    hook(tp+"IntentTaskerPluginKt","access$"+"set",3).afterHookedMethod(XC_MethodHook.MethodHookParam(null,arrayOf(obj,"antitle",title)))
    val validJson=String("""[{"antitle":"title"}]""".toCharArray())
    child.result=obj;childHook.afterHookedMethod(child);jp.result=validJson;jsonHook.afterHookedMethod(jp);jout["anjson"]=validJson;queryHook.afterHookedMethod(jfill)
    check(AnFullHooks.health.queryPreview.snapshot().let { it.state==AnQueryPreviewCapture.State.READY && it.shape?.root?.children?.single()?.children?.single()?.label=="antitle" })
    AnFullHooks.health.queryPreview.clear()
    check(AnFullHooks.health.snapshot().queryFields?.rows?.single()?.state==AnQueryFieldTrace.State.CONFIRMED)
    println("AN_R19_QUERY_FIELD_BOUNDARIES_PASS")
    fun nestedCase(mode: String): AnNestedExtrasTrace.Result? {
    prepareSelection()
    val nestedOutput=hashMapOf<String,Any>();val nf=XC_MethodHook.MethodHookParam(qOwner,arrayOf(nestedOutput));queryHook.beforeHookedMethod(nf)
    val nm=XC_MethodHook.MethodHookParam(null,arrayOf(context,"an",chosen,arrayListOf<Any>()));mapHook.beforeHookedMethod(nm)
    val extrasDescriptor=com.joaomgcd.common.tasker.TaskerVariableClass(candidate.javaClass.getDeclaredMethod("getExtrasJson"),"anextras",false,true)
    val nr=XC_MethodHook.MethodHookParam(extrasDescriptor,arrayOf(candidate));scalarHook.beforeHookedMethod(nr)
    val extras=android.os.Bundle();val innerExtras=android.os.Bundle();val secret=String(charArrayOf('s','e','c','r','e','t'));innerExtras.putString("private leaf",secret);extras.putBundle("private parent",innerExtras);extras.putString("excluded",secret)
    hook(np+"InterceptedNotification","K",0).afterHookedMethod(XC_MethodHook.MethodHookParam(candidate,emptyArray()).apply { result=extras })
    val convert=hook("com.joaomgcd.common.i1","Y0",2);val read=hook("android.os.BaseBundle","get",1);val encode=hook("com.joaomgcd.common.Q0","b",1)
    val conv=XC_MethodHook.MethodHookParam(null,arrayOf(extras,emptyArray<Class<*>>()));convert.beforeHookedMethod(conv)
    read.afterHookedMethod(XC_MethodHook.MethodHookParam(extras,arrayOf("private parent")).apply { result=innerExtras })
    val innerConv=XC_MethodHook.MethodHookParam(null,arrayOf(innerExtras,emptyArray<Class<*>>()));convert.beforeHookedMethod(innerConv)
    read.afterHookedMethod(XC_MethodHook.MethodHookParam(innerExtras,arrayOf("private leaf")).apply { result=secret })
    val childMap=hashMapOf<String,Any>("private leaf" to secret);innerConv.result=childMap;convert.afterHookedMethod(innerConv)
    read.afterHookedMethod(XC_MethodHook.MethodHookParam(extras,arrayOf("excluded")).apply { result=secret })
    val rootMap=hashMapOf<String,Any>("private parent" to childMap,"excluded" to secret);conv.result=rootMap;convert.afterHookedMethod(conv);rootMap.remove("excluded");if(mode=="mutated") childMap["private leaf"]="changed"
    val nativeEncoding=XC_MethodHook.MethodHookParam(null,arrayOf(rootMap));encode.beforeHookedMethod(nativeEncoding)
    val extraJson=String((if(mode=="transformed") """{"private parent":{"private leaf":"changed"}}""" else """{"private parent":{"private leaf":"secret"}}""").toCharArray());nativeEncoding.result=extraJson;encode.afterHookedMethod(nativeEncoding)
    val actualExtra=if(mode=="foreign") String(extraJson.toCharArray()) else extraJson;nr.result=actualExtra;scalarHook.afterHookedMethod(nr)
    val extrasMap=hashMapOf<String,Any>("anextras1" to actualExtra,"anextras" to actualExtra);nm.result=extrasMap;mapHook.afterHookedMethod(nm);nestedOutput.putAll(extrasMap);queryHook.afterHookedMethod(nf)
    return AnFullHooks.health.snapshot().queryFields!!.rows.single().nested
    }
    val nestedReport=nestedCase("exact")!!
    check(nestedReport.excludedRootEntries==1 && nestedReport.leaves.single().confirmed && !nestedReport.toString().contains("private") && !nestedReport.toString().contains("secret")) { nestedReport.toString() }
    check(nestedCase("mutated")==null && nestedCase("foreign")==null)
    check(nestedCase("transformed")!!.leaves.single().confirmed==false)
    println("AN_R22_NESTED_NATIVE_BOUNDARY_PASS")

    val staleFill=XC_MethodHook.MethodHookParam(qOwner,arrayOf(hashMapOf<String,Any>()));queryHook.beforeHookedMethod(staleFill);queryHook.afterHookedMethod(staleFill)
    check(AnFullHooks.health.snapshot().querySelection==null)
    val selectedAction=com.joaomgcd.autonotification.f().apply { fixtureId("private action id") }
    candidate.fixtureOrigin(sampleSbn,selectedAction,null)
    hook(np+"InterceptedNotification","getNotificationButton1Action",0).afterHookedMethod(XC_MethodHook.MethodHookParam(candidate,emptyArray()).apply { result=selectedAction.c() })
    val actionWrapper=hook(np+"InterceptedNotification","h",2);val sel=hook(np+"f","e",2);val pending=android.app.PendingIntent()
    val aw=XC_MethodHook.MethodHookParam(null,arrayOf(context,selectedAction.c()));actionWrapper.beforeHookedMethod(aw)
    val ar=XC_MethodHook.MethodHookParam(com.joaomgcd.autonotification.i(),arrayOf(context,selectedAction.c(),com.joaomgcd.autonotification.g.a()));registry.beforeHookedMethod(ar)
    hook(np+"g","c",0).afterHookedMethod(XC_MethodHook.MethodHookParam(selectedAction,emptyArray()).apply { result=selectedAction.c() })
    val se=XC_MethodHook.MethodHookParam(selectedAction,arrayOf(context,com.joaomgcd.autonotification.f.b()));sel.beforeHookedMethod(se)
    hook(np+"f","f",0).afterHookedMethod(XC_MethodHook.MethodHookParam(selectedAction,emptyArray()).apply { result=pending })
    val helper=hook("com.joaomgcd.common.i1","G0",1);val hp=XC_MethodHook.MethodHookParam(null,arrayOf(pending));helper.beforeHookedMethod(hp)
    val send=hook("android.app.PendingIntent","send",0);val ps=XC_MethodHook.MethodHookParam(pending,emptyArray());send.beforeHookedMethod(ps);send.afterHookedMethod(ps);helper.afterHookedMethod(hp)
    se.result=nativeResult;sel.afterHookedMethod(se);ar.result=nativeResult;registry.afterHookedMethod(ar);aw.result=nativeResult;actionWrapper.afterHookedMethod(aw)
    check(AnFullHooks.health.snapshot().actionCorrelations.single { it.boundary==AnHealth.ActionBoundary.ACTION }.let { it.dispatchBound && it.dispatch==AnActionTrace.Dispatch.RETURNED && it.origin.slot==AnActionTrace.OriginSlot.BUTTON_1 && it.registeredIdentifier==AnActionTrace.Identity.SAME })
    val direct=hook(np+"InterceptedNotification","g0",2); val input=p3.b();val fillIntent=android.content.Intent("private")
    val dp=XC_MethodHook.MethodHookParam(candidate,arrayOf("private reply",false));direct.beforeHookedMethod(dp)
    hook(np+"InterceptedNotification","W",0).afterHookedMethod(XC_MethodHook.MethodHookParam(candidate,emptyArray()).apply { result=input })
    val rp=XC_MethodHook.MethodHookParam(null,arrayOf(context,input,"private reply",false,null));reply.beforeHookedMethod(rp)
    hook("p3.b","d",0).afterHookedMethod(XC_MethodHook.MethodHookParam(input,emptyArray()).apply { result=pending })
    hook("android.app.RemoteInput","addResultsToIntent",3).afterHookedMethod(XC_MethodHook.MethodHookParam(null,arrayOf(emptyArray<android.app.RemoteInput>(),fillIntent,Bundle())))
    val sendReply=hook("android.app.PendingIntent","send",3);val sr=XC_MethodHook.MethodHookParam(pending,arrayOf(context,0,fillIntent));sendReply.beforeHookedMethod(sr);sendReply.afterHookedMethod(sr)
    rp.result=nativeResult;reply.afterHookedMethod(rp);dp.result=nativeResult;direct.afterHookedMethod(dp)
    check(AnFullHooks.health.snapshot().actionCorrelations.single { it.boundary==AnHealth.ActionBoundary.DIRECT_REPLY }.let { it.dispatchBound && it.remoteInput==AnActionTrace.Identity.SAME && it.directReply==AnActionTrace.Identity.SAME })
    check("private action id" !in AnFullHooks.health.snapshot().toString() && "private reply" !in AnFullHooks.health.snapshot().toString())
    println("AN_R18_QUERY_SELECTION_AND_ACTION_DISPATCH_BOUNDARY_PASS")
    println("AN_FULL_HOOK_BOUNDARY_PASS")
}
