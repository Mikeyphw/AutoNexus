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
private fun ui() {
    presetStoreFixture()
    val app=Application();AnDraftLifecycle.observe(app)
    val earlyOwner=ActivityConfigNotify();configure(earlyOwner)
    val earlyBundle=Bundle().apply { putString("io.github.mikeyphw.autonexus.AN_DRAFT_TOKEN.v1","00000000-0000-4000-8000-000000000010");putString("unrelated-native-value","private fixture") }
    app.callbacks.onActivityCreated(earlyOwner,earlyBundle);app.callbacks.onActivityResumed(earlyOwner)
    check(!AnDraftLifecycle.lostDraft(earlyOwner) && earlyOwner.menuRefresh==0)
    val passiveState=Bundle();app.callbacks.onActivitySaveInstanceState(earlyOwner,passiveState);check(passiveState.keySet().isEmpty())
    AnDraftLifecycle.install(app)
    check(AnDraftLifecycle.lostDraft(earlyOwner) && earlyOwner.menuRefresh==1 && AnDraftLifecycle.isResumed(earlyOwner))
    app.callbacks.onActivityDestroyed(earlyOwner)
    println("AN_PASSIVE_STARTUP_RECOVERY_BOUNDARY_PASS")
    val a = ActivityConfigNotify(); val (title, body) = configure(a)
    AnEnhancedEditor.open(a)
    val editor = AlertDialog.latest()
    press(editor, "Notification title"); val d = AlertDialog.latest(); field(d).setText("%title")
    check(d.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
    press(editor, "Notification body"); val b = AlertDialog.latest(); field(b).setText("<b>%body</b>")
    check(b.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
    check(title.text == null && body.text == "old body")
    check(AnDraftLifecycle.existing(a)?.snapshot()?.size == 2)
    press(editor,"Recent and favorite fields");val navigation=AlertDialog.latest()
    press(navigation,"Add favorite · config_notification_title")
    check(AnDraftLifecycle.existing(a)?.favoriteFields()==listOf("config_notification_title"))
    navigation.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(a)?.snapshot()?.size==2)
    android.os.SystemClock.time += 31 * 60_000L
    check(AnDraftLifecycle.existing(a)?.snapshot()?.size == 2) // active drafts cannot expire
    val saved = Bundle(); app.callbacks.onActivitySaveInstanceState(a, saved)
    fencedDraftState(saved)
    a.changing = true; app.callbacks.onActivityDestroyed(a)
    val recreated = ActivityConfigNotify(); val (rt, rb) = configure(recreated)
    app.callbacks.onActivityCreated(recreated, saved)
    check(AnDraftLifecycle.existing(recreated)?.snapshot()?.size == 2)
    check(AnEnhancedEditor.guardSave(recreated))
    AlertDialog.latest().getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
    val reopened = AlertDialog.history.last { it.isShowing && views(it.content).filterIsInstance<Button>().any { b -> b.text == "Review / confirm drafts" } }
    press(reopened, "Review / confirm drafts"); val review = AlertDialog.latest()
    val confirms = views(review.content).filterIsInstance<Button>().filter { it.text == "Confirm in native field" }
    check(confirms.size == 2 && confirms.first().performClick())
    val original = AlertDialog.latest()
    check(rt.text == null && rt.editText.text.toString() == "%title")
    original.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
    check(rt.text == null && AnDraftLifecycle.existing(recreated)?.snapshot()?.size == 2)
    AnEnhancedEditor.open(recreated); press(AlertDialog.latest(), "Review / confirm drafts")
    val review2 = AlertDialog.latest(); views(review2.content).filterIsInstance<Button>().first { it.text == "Confirm in native field" }.performClick()
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(rt.text == "%title" && rb.text == "old body")
    check(AnEnhancedEditor.guardSave(recreated))
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnEnhancedEditor.guardSave(recreated))
    check(rb.text == "old body")
    check(AnDraftLifecycle.existing(recreated)?.linkedPlan()?.changes?.size == 2)
    AnEnhancedEditor.open(recreated); press(AlertDialog.latest(), "Review / confirm drafts")
    press(AlertDialog.latest(), "Confirm in native field")
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(rb.text == "<b>%body</b>" && !AnEnhancedEditor.guardSave(recreated))
    // The pinned serializer reads default SharedPreferences, not the widget's text property.
    val persisted = android.preference.PreferenceManager.getDefaultSharedPreferences(recreated)
    persisted.edit().putString(rb.key,"storage-only drift").commit()
    check(rb.text == "<b>%body</b>" && AnEnhancedEditor.guardSave(recreated))
    AnEnhancedEditor.open(recreated);press(AlertDialog.latest(),"Review / confirm drafts")
    press(AlertDialog.latest(),"Reconfirm in native field")
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(persisted.getString(rb.key,null)=="<b>%body</b>" && !AnEnhancedEditor.guardSave(recreated))
    // Native Save may defer completion. A later native edit must re-arm the same guard.
    rb.text = "external"
    check(AnEnhancedEditor.guardSave(recreated))
    rb.text = "<b>%body</b>"
    check(!AnEnhancedEditor.guardSave(recreated))
    app.callbacks.onActivityDestroyed(recreated)
    check(AnDraftLifecycle.existing(recreated) == null)
    println("AN_EDITOR_BOUNDARY_UI_PASS")
    val generic=ActivityConfigNotify();val (genericTitle,_)=configure(generic)
    val option=android.preference.CheckBoxPreference(generic).apply { key="UseHTML";this.title="Use HTML" }
    val unavailable=android.preference.CheckBoxPreference(generic).apply { key="AppendTexts";this.title="Disabled option";isEnabled=false }
    generic.preferenceScreen.addPreference(option);generic.preferenceScreen.addPreference(unavailable)
    AnEnhancedEditor.open(generic);val screen=AlertDialog.latest()
    check(screen.theme==android.R.style.Theme_Material_Light_Dialog_Alert)
    check(views(screen.content).filterIsInstance<Button>().none { it.text.toString().contains("fixture",true) || it.text.toString().contains("native transaction",true) })
    check(!views(screen.content).filterIsInstance<Button>().single{it.text=="Disabled option"}.isEnabled)
    val search=views(screen.content).filterIsInstance<EditText>().single();search.setText("Use HTML")
    check(views(screen.content).filterIsInstance<Button>().none{it.text=="Notification title"})
    press(screen,"Use HTML");check(option.clicks==1 && option.isChecked)
    AnEnhancedEditor.open(generic);val staged=AlertDialog.latest();press(staged,"Notification title")
    val typed=AlertDialog.latest();field(typed).setText("draft");typed.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    press(staged,"Use HTML");check(option.clicks==1 && genericTitle.text==null)
    android.content.res.Resources.fixtureUiMode=android.content.res.Configuration.UI_MODE_NIGHT_YES
    AnEnhancedEditor.open(generic);val dark=AlertDialog.latest();check(dark.theme==android.R.style.Theme_Material_Dialog_Alert && !dark.fixtureOutside())
    android.content.res.Resources.fixtureUiMode=0
    app.callbacks.onActivityDestroyed(generic)
    println("AN_FOUNDATION_GENERIC_CONTROLS_AND_THEME_PASS")
    val restoreOwner=ActivityConfigNotify();val (restoreTitle,restoreBody)=configure(restoreOwner);restoreTitle.text="original title"
    val restoreSession=AnDraftLifecycle.session(restoreOwner)!!
    check(restoreSession.stage("config_notification_title","original title","draft title"))
    check(restoreSession.stage("config_notification_text","old body","draft body"))
    restoreSession.protectStagedGroup();restoreTitle.text="draft title"

    AnEnhancedEditor.open(restoreOwner);press(AlertDialog.latest(),"Review / confirm drafts");press(AlertDialog.latest(),"Restore group and discard")
    press(AlertDialog.latest(),"Review / confirm drafts")
    check(views(AlertDialog.latest().content).filterIsInstance<Button>().none { it.text=="Confirm in native field" })
    press(AlertDialog.latest(),"Restore Notification title in native field");AlertDialog.latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
    check(restoreTitle.text=="draft title" && restoreSession.restoringBaseline())
    val restoreState=Bundle();app.callbacks.onActivitySaveInstanceState(restoreOwner,restoreState);restoreOwner.changing=true;app.callbacks.onActivityDestroyed(restoreOwner)
    val restoredOwner=ActivityConfigNotify();val (restoredTitle,restoredBody)=configure(restoredOwner);restoredTitle.text="draft title"
    app.callbacks.onActivityCreated(restoredOwner,restoreState)
    check(AnDraftLifecycle.existing(restoredOwner)===restoreSession && restoreSession.restoringBaseline())
    AnEnhancedEditor.open(restoredOwner);press(AlertDialog.latest(),"Review / confirm drafts");press(AlertDialog.latest(),"Restore Notification title in native field")
    check(restoredTitle.editText.text.toString()=="original title");AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(restoredTitle.text=="original title" && restoredBody.text=="old body" && AnEnhancedEditor.guardSave(restoredOwner))
    AnEnhancedEditor.open(restoredOwner);press(AlertDialog.latest(),"Review / confirm drafts");press(AlertDialog.latest(),"Finish discard after restoration")
    check(!restoreSession.hasChanges() && !AnEnhancedEditor.guardSave(restoredOwner))
    app.callbacks.onActivityDestroyed(restoredOwner)
    println("AN_EXPLICIT_NATIVE_RESTORATION_BOUNDARY_PASS")
    val importOwner=ActivityConfigNotify();val (ititle,ibody)=configure(importOwner)
    AnEnhancedEditor.open(importOwner);press(AlertDialog.latest(),"Notify text presets / import")
    val importDialog=AlertDialog.latest();press(importDialog,"Template · Tasker title and message")
    val rawImport=field(importDialog).text.toString();check(rawImport==AnEditorModel.notifyPresets.values.first())
    check(ititle.text==null && ibody.text=="old body")
    check(AnDraftLifecycle.existing(importOwner)?.importDraft()?.raw==rawImport)
    press(importDialog,"Template · HTML example");AlertDialog.latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
    check(field(importDialog).text.toString()==rawImport)
    field(importDialog).setText("${AnEditorModel.IMPORT_HEADER}\nUseHTML=true")
    importDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(importOwner)?.snapshot()?.isEmpty()==true && importDialog.isShowing)
    field(importDialog).setText(rawImport)
    val importState=Bundle();app.callbacks.onActivitySaveInstanceState(importOwner,importState)
    fencedDraftState(importState)
    importOwner.changing=true;app.callbacks.onActivityDestroyed(importOwner)
    val importAfter=ActivityConfigNotify();val (iat,iab)=configure(importAfter);app.callbacks.onActivityCreated(importAfter,importState)
    check(AnEnhancedEditor.guardSave(importAfter));AnEnhancedEditor.open(importAfter)
    press(AlertDialog.latest(),"Notify text presets / import");val importRestored=AlertDialog.latest();check(field(importRestored).text.toString()==rawImport)
    iab.text="changed externally";importRestored.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(importAfter)?.snapshot()?.isEmpty()==true && importRestored.isShowing)
    iab.text="old body";importRestored.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(importAfter)?.importDraft()==null && !importRestored.isShowing)
    check(AnDraftLifecycle.existing(importAfter)?.snapshot()?.associate{it.key to it.draft}==mapOf("config_notification_title" to "%title","config_notification_text" to "%message"))
    check(iat.text==null && iab.text=="old body");check(AnEnhancedEditor.guardSave(importAfter))
    app.callbacks.onActivityDestroyed(importAfter)
    println("AN_NOTIFY_IMPORT_BOUNDARY_PASS")
    AnPresetTransfer.enable()
    val docOwner=ActivityConfigNotify();val (docTitle,docBody)=configure(docOwner);app.callbacks.onActivityResumed(docOwner)
    AnEnhancedEditor.open(docOwner);val docEditor=AlertDialog.latest();press(docEditor,"Browse original sections")
    val sectionDialog=AlertDialog.latest();press(sectionDialog,"Content (");check(!sectionDialog.isShowing && docEditor.isShowing)
    press(docEditor,"Choose preset document")
    android.content.ContentResolver.document = rawImport.toByteArray(Charsets.UTF_8)
    check(AnPresetTransfer.result(docOwner,docOwner.documentRequest,-1,android.content.Intent("fixture").setData(android.net.Uri.parse("content://fixture/ui"))))
    repeat(100) { if (AnPresetTransfer.state(docOwner) == AnPresetTransfer.State.READING) Thread.sleep(10) }
    AnEnhancedEditor.open(docOwner);press(AlertDialog.latest(),"Review selected preset document")
    val reviewedDocument=AlertDialog.latest()
    check(field(reviewedDocument).text.toString()==rawImport && docTitle.text==null && docBody.text=="old body")
    check(AnDraftLifecycle.existing(docOwner)?.importDraft()?.raw==rawImport && AnPresetTransfer.raw(docOwner)==null)
    reviewedDocument.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(docOwner)?.snapshot()?.size==2 && docTitle.text==null && docBody.text=="old body")
    app.callbacks.onActivityDestroyed(docOwner)
    println("AN_FOUNDATION_DOCUMENT_UI_PASS")
    // Simulate the same saved token arriving after the process-local record was destroyed.
    val lostOwner=ActivityConfigNotify(); configure(lostOwner)
    AnEnhancedEditor.open(lostOwner); press(AlertDialog.latest(),"Notification title")
    field(AlertDialog.latest()).setText("private unfinished")
    val lostState=Bundle(); app.callbacks.onActivitySaveInstanceState(lostOwner,lostState)
    app.callbacks.onActivityDestroyed(lostOwner) // process-local record unavailable
    val lostAfter=ActivityConfigNotify(); configure(lostAfter); app.callbacks.onActivityCreated(lostAfter,lostState)
    check(AnDraftLifecycle.lostDraft(lostAfter) && AnDraftLifecycle.session(lostAfter)==null)
    check(AnEnhancedEditor.guardSave(lostAfter))
    val again=Bundle(); app.callbacks.onActivitySaveInstanceState(lostAfter,again)
    fencedDraftState(again);check(opaqueDraftToken(again)==opaqueDraftToken(lostState))
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(!AnEnhancedEditor.guardSave(lostAfter) && AnDraftLifecycle.session(lostAfter)!=null)
    app.callbacks.onActivityDestroyed(lostAfter)
    println("AN_LOST_DRAFT_WITNESS_BOUNDARY_PASS")
    // JVM-only AndroidKeyStore double: simulate OS process death by dropping only in-memory lifecycle state.
    // No AndroidKeyStore, ART, OS saved-state retention or device acceptance is claimed.
    val keyProvider=fixture.DraftKeyStoreProvider()
    java.security.Security.addProvider(keyProvider)
    fun waitFor(predicate:()->Boolean) { repeat(200) { if(predicate()) return;Thread.sleep(10) }; check(predicate()) }
    val secureOwner=ActivityConfigNotify();val (secureTitle,secureBody)=configure(secureOwner)
    app.callbacks.onActivityResumed(secureOwner)
    val secureDraft=AnDraftLifecycle.session(secureOwner)!!; check(secureDraft.stage("config_notification_title",null,"fixture secret %title"))
    val defaultState=Bundle(); app.callbacks.onActivitySaveInstanceState(secureOwner,defaultState)
    fencedDraftState(defaultState)
    check(AnDraftLifecycle.enableRecovery(secureOwner));waitFor { AnDraftLifecycle.recoveryStatus(secureOwner)!=AnDraftLifecycle.RecoveryStatus.PREPARING }
    check(AnDraftLifecycle.recoveryStatus(secureOwner)==AnDraftLifecycle.RecoveryStatus.ENABLED)
    val state=Bundle();app.callbacks.onActivitySaveInstanceState(secureOwner,state)
    val tokenKey=state.keySet().single{state.get(it) is String};val encryptedKey=state.keySet().single{state.get(it) is ByteArray}
    val token=state.getString(tokenKey);val encrypted=state.getByteArray(encryptedKey)
    check(encrypted.size in 1..AnDraftKeys.MAX_STATE_BYTES && !String(encrypted,Charsets.ISO_8859_1).contains("fixture secret"))
    check(secureTitle.text==null && secureBody.text=="old body")
    fun simulateProcessDeath() {
        for(name in listOf("records","activities","lost","saves","resumed","refreshedMenus","retired","pendingRecovery","encryptedLost")) {
            val f=AnDraftLifecycle.javaClass.getDeclaredField(name);f.isAccessible=true
            @Suppress("UNCHECKED_CAST") val map=f.get(AnDraftLifecycle) as MutableMap<Any,Any>;map.clear()
        }
    }
    simulateProcessDeath()
    // Wrong family cannot restore and its acknowledgement cannot retire the legitimate key.
    val foreignRecovery=ActivityConfigNotificationTable();app.callbacks.onActivityCreated(foreignRecovery,state)
    waitFor { !AnDraftLifecycle.recoveryInProgress(foreignRecovery) };check(AnDraftLifecycle.lostDraft(foreignRecovery))
    // A copied/foreign state is untrusted; remove that Activity before retrying the correct owner.
    app.callbacks.onActivityDestroyed(foreignRecovery)
    simulateProcessDeath()
    check(fixture.DraftKeyStoreProvider.keys.keys.any { it.endsWith(token) })
    val recoveredOwner=ActivityConfigNotify();val (recoveredTitle,recoveredBody)=configure(recoveredOwner)
    app.callbacks.onActivityCreated(recoveredOwner,state)
    waitFor { !AnDraftLifecycle.recoveryInProgress(recoveredOwner) }
    check(!AnDraftLifecycle.lostDraft(recoveredOwner) && AnDraftLifecycle.recoveryReviewRequired(recoveredOwner))
    check(AnDraftLifecycle.existing(recoveredOwner)?.snapshot()?.single()?.draft=="fixture secret %title")
    check(recoveredTitle.text==null && recoveredBody.text=="old body" && AnEnhancedEditor.guardSave(recoveredOwner))
    AnDraftLifecycle.acknowledgeRecoveryReview(recoveredOwner)
    check(AnEnhancedEditor.guardSave(recoveredOwner))
    // Opt-out stops new encrypted state immediately and verifies removal of only its own key.
    check(AnDraftLifecycle.disableRecovery(recoveredOwner));waitFor { AnDraftLifecycle.recoveryStatus(recoveredOwner)!=AnDraftLifecycle.RecoveryStatus.REVOKING }
    check(AnDraftLifecycle.recoveryStatus(recoveredOwner)==AnDraftLifecycle.RecoveryStatus.OFF)
    check(fixture.DraftKeyStoreProvider.keys.keys.none { it.endsWith(token) })
    val afterDisable=Bundle();app.callbacks.onActivitySaveInstanceState(recoveredOwner,afterDisable)
    check(afterDisable.keySet().none { afterDisable.get(it) is ByteArray })
    app.callbacks.onActivityDestroyed(recoveredOwner);simulateProcessDeath()
    val revokedOwner=ActivityConfigNotify();configure(revokedOwner);app.callbacks.onActivityCreated(revokedOwner,state)
    waitFor { !AnDraftLifecycle.recoveryInProgress(revokedOwner) };check(AnDraftLifecycle.lostDraft(revokedOwner) && AnDraftLifecycle.existing(revokedOwner)==null)
    app.callbacks.onActivityDestroyed(revokedOwner)
    java.security.Security.removeProvider("AndroidKeyStore")
    println("AN_OPT_IN_ENCRYPTED_RECOVERY_BOUNDARY_PASS")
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
    val mode=args[2]
    val fault=mode.removePrefix("editor-rollback-").toIntOrNull()
    if(fault!=null) XposedBridge.failAt=fault
    if(mode=="preset-rollback") XposedBridge.failAt=44
    XposedBridge.hooks.getValue(Application::class.java.getDeclaredMethod("attach", Context::class.java)).afterHookedMethod(XC_MethodHook.MethodHookParam(app, arrayOf(context)))
    if(mode in setOf("wrong-version","policy-disabled")) {
        Thread.sleep(300);check(XposedBridge.hooks.size==1 && app.callbacks==null);println("AN_FOUNDATION_ADMISSION_REFUSED $mode");return
    }
    val expected=if(fault!=null) fault else 44
    repeat(200) { if(XposedBridge.registrations.get()<expected) Thread.sleep(10) }
    Thread.sleep(50)
    val hooks=XposedBridge.hooks.toMap().filterKeys { it.declaringClass == Application::class.java || it.declaringClass.name in setOf("com.joaomgcd.common.tasker.PreferenceActivitySingle", "com.joaomgcd.common.billing.PreferenceActivitySingleInAppFullVersion", "com.joaomgcd.autonotification.activity.ActivityConfigNotify") }
    val names=setOf("attach","finishWithTaskerIntent","doForPref","getTaskerIntentFromValues","cancelAndFinish","setResultOkAndFinish","onCreateOptionsMenu","onOptionsItemSelected","onActivityResult")
    if(fault!=null) { check(hooks.keys.map{it.name}.toSet()==setOf("attach"));check(!AnPresetTransfer.available);println("AN_FOUNDATION_EDITOR_ROLLBACK_PASS $fault");return }
    if(mode=="preset-rollback") { check(hooks.keys.map{it.name}.toSet()==names-"onActivityResult");check(!AnPresetTransfer.available);println("AN_FOUNDATION_PRESET_ROLLBACK_PASS");return }
    check(mode=="supported" && hooks.size==9 && hooks.keys.map{it.name}.toSet()==names && AnPresetTransfer.available)
    val menuHook=hooks.entries.single { it.key.name=="onCreateOptionsMenu" }.value
    val selectHook=hooks.entries.single { it.key.name=="onOptionsItemSelected" }.value
    for(name in AnEditorModel.families.keys) {
        val owner=Class.forName(AnEditorModel.PREFIX+name).getDeclaredConstructor().newInstance() as android.preference.PreferenceActivity
        val screen=PreferenceScreen(owner);screen.addPreference(EditTextPreference(owner).apply{key="fixture";title="Fixture field";text="original"});owner.preferenceScreen=screen
        val menu=Menu();val menuParam=XC_MethodHook.MethodHookParam(owner,arrayOf(menu)).apply{result=true};menuHook.afterHookedMethod(menuParam)
        val item=menu.findItem(0x00a90101);check(item!=null)
        val forged=XC_MethodHook.MethodHookParam(owner,arrayOf(android.view.MenuItem(0x00a90101)));selectHook.beforeHookedMethod(forged);check(!forged.returnEarly)
        val real=XC_MethodHook.MethodHookParam(owner,arrayOf(item));selectHook.beforeHookedMethod(real);check(real.returnEarly && real.result==true)
        check(views(AlertDialog.latest().content).filterIsInstance<Button>().any{it.text=="Fixture field"})
        app.callbacks.onActivityDestroyed(owner)
    }
    val foreign=android.preference.PreferenceActivity();foreign.preferenceScreen=PreferenceScreen(foreign)
    val foreignMenu=Menu();menuHook.afterHookedMethod(XC_MethodHook.MethodHookParam(foreign,arrayOf(foreignMenu)).apply{result=true});check(foreignMenu.findItem(0x00a90101)==null)
    println("AN_FOUNDATION_20_ACTIVITY_MENU_ROSTER_PASS")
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
    AnEnhancedEditor.open(cancelUi)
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
    println("AN_FOUNDATION_NATIVE_BOUNDARY_PASS")
}
