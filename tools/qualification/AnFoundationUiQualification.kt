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
private fun specializedEditors(app: Application) {
    val composer=ActivityConfigNotify(); val (ct,cb)=configure(composer); val composerHealth=AnHealth { 0L }
    AnEnhancedEditor.open(composer,composerHealth);press(AlertDialog.latest(),"Compose · Content")
    val composerDialog=AlertDialog.latest();val composeInputs=views(composerDialog.content).filterIsInstance<EditText>()
    check(composeInputs.size==2);composeInputs[0].setText("new %title");composeInputs[1].setText("body <b>raw</b>")
    check(AnDraftLifecycle.existing(composer)?.form()?.scope=="Content")
    check(ct.text==null && cb.text=="old body")
    val composerState=Bundle();app.callbacks.onActivitySaveInstanceState(composer,composerState);fencedDraftState(composerState)
    composer.changing=true;app.callbacks.onActivityDestroyed(composer)
    val composerAfter=ActivityConfigNotify();val (cat,cab)=configure(composerAfter);app.callbacks.onActivityCreated(composerAfter,composerState)
    check(AnEnhancedEditor.guardSave(composerAfter));AnEnhancedEditor.open(composerAfter,composerHealth)
    press(AlertDialog.latest(),"Continue unfinished structured form"); val composeRestored=AlertDialog.latest()
    check(views(composeRestored.content).filterIsInstance<EditText>().map{it.text.toString()}==listOf("new %title","body <b>raw</b>"))
    cab.text="external"; composeRestored.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(composerAfter)?.snapshot()?.isEmpty()==true && AnDraftLifecycle.existing(composerAfter)?.form()!=null)
    cab.text="old body";composeRestored.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(composerAfter)?.snapshot()?.associate{it.key to it.draft}==mapOf("config_notification_title" to "new %title","config_notification_text" to "body <b>raw</b>"))
    check(cat.text==null && cab.text=="old body");app.callbacks.onActivityDestroyed(composerAfter)
    println("AN_NOTIFY_COMPOSER_BOUNDARY_PASS")
    val nativeOwner=ActivityConfigNotify();val (nativeTitle,_)=configure(nativeOwner)
    val nativeHtml=android.preference.CheckBoxPreference(nativeOwner).apply { key="UseHTML";this.title="Use HTML" }
    val disabled=android.preference.CheckBoxPreference(nativeOwner).apply { key="AppendTexts";this.title="Append texts";isEnabled=false }
    val wrong=EditTextPreference(nativeOwner).apply { key="UpdateNotification";this.title="Wrong widget" }
    nativeOwner.preferenceScreen.addPreference(nativeHtml);nativeOwner.preferenceScreen.addPreference(disabled);nativeOwner.preferenceScreen.addPreference(wrong)
    AnEnhancedEditor.open(nativeOwner,composerHealth);press(AlertDialog.latest(),"Native controls · Content")
    val nativePanel=AlertDialog.latest();check(views(nativePanel.content).filterIsInstance<Button>().size==2)
    check(!views(nativePanel.content).filterIsInstance<Button>().single{it.text=="Original · Append texts"}.isEnabled)
    press(nativePanel,"Original · Use HTML");check(!nativeHtml.isChecked && nativeHtml.clicks==0)
    AlertDialog.latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();check(nativeHtml.clicks==0)
    press(nativePanel,"Original · Use HTML");nativeHtml.isChecked=true
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick();check(nativeHtml.clicks==0 && nativeHtml.isChecked)
    nativeHtml.isChecked=false;press(nativePanel,"Original · Use HTML");AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(nativeHtml.clicks==1 && nativeHtml.isChecked && !nativePanel.isShowing)
    AnEnhancedEditor.open(nativeOwner,composerHealth);val stagedEditor=AlertDialog.latest()
    press(stagedEditor,"Notification title");field(AlertDialog.latest()).setText("draft");AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    press(stagedEditor,"Native controls · Content");check(AlertDialog.latest().message.toString().contains("outstanding drafts"))
    check(nativeHtml.clicks==1 && nativeTitle.text==null)
    nativeTitle.text="draft"
    AnEnhancedEditor.open(nativeOwner,composerHealth)
    val readyEditor=AlertDialog.latest(); press(readyEditor,"Continue from confirmed native values")
    AlertDialog.latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
    check(AnDraftLifecycle.existing(nativeOwner)?.linkedPlan()!=null)
    press(readyEditor,"Continue from confirmed native values");AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(nativeOwner)?.hasChanges()==false)
    android.content.res.Resources.fixtureUiMode=android.content.res.Configuration.UI_MODE_NIGHT_YES
    AnEnhancedEditor.open(nativeOwner,composerHealth); val darkEditor=AlertDialog.latest()
    check(darkEditor.theme==android.R.style.Theme_Material_Dialog_Alert && !darkEditor.fixtureOutside())
    press(darkEditor,"Notification title");val typing=AlertDialog.latest();field(typing).setText("back draft")
    check(!typing.fixtureOutside());typing.cancel();check(!typing.isShowing)
    check(AnDraftLifecycle.existing(nativeOwner)?.scratch()!=null && nativeTitle.text=="draft")
    android.content.res.Resources.fixtureUiMode=0
    app.callbacks.onActivityDestroyed(nativeOwner)
    println("AN_NOTIFY_NATIVE_CONTROLS_BOUNDARY_PASS")
    val indexed = ActivityConfigNotify(); configure(indexed)
    val label = EditTextPreference(indexed).apply { key="config_notification_action_label1"; this.title="First label"; text="old" }
    val command = EditTextPreference(indexed).apply { key="config_notification_action_button1"; this.title="First command"; text="old command" }
    indexed.preferenceScreen.addPreference(label);indexed.preferenceScreen.addPreference(command)
    AnEnhancedEditor.open(indexed,composerHealth); val indexedEditor=AlertDialog.latest();press(indexedEditor,"Browse original sections")
    press(AlertDialog.latest(),"Actions (");press(indexedEditor,"Button / action rows")
    val indexedDialog=AlertDialog.latest(); val indexedInputs=views(indexedDialog.content).filterIsInstance<EditText>()
    check(indexedInputs.size==2 && indexedInputs.all { input -> input.id != 0 && views(indexedDialog.content).filterIsInstance<android.widget.TextView>().any { it.labelFor==input.id } })
    indexedInputs[0].setText("new label");indexedInputs[1].setText("%command")
    val indexedState=Bundle();app.callbacks.onActivitySaveInstanceState(indexed,indexedState);indexed.changing=true;app.callbacks.onActivityDestroyed(indexed)
    val indexedAfter=ActivityConfigNotify();configure(indexedAfter)
    val restoredLabel=EditTextPreference(indexedAfter).apply { key=label.key;this.title=label.title;text="old" }
    val restoredCommand=EditTextPreference(indexedAfter).apply { key=command.key;this.title=command.title;text="old command" }
    indexedAfter.preferenceScreen.addPreference(restoredLabel);indexedAfter.preferenceScreen.addPreference(restoredCommand)
    app.callbacks.onActivityCreated(indexedAfter,indexedState);AnEnhancedEditor.open(indexedAfter,composerHealth)
    val recoveredEditor=AlertDialog.latest();check(views(recoveredEditor.content).filterIsInstance<android.widget.TextView>().any { it.text=="Original fields · Actions" })
    press(recoveredEditor,"Continue unfinished structured form");val recoveredRows=AlertDialog.latest()
    check(views(recoveredRows.content).filterIsInstance<EditText>().map { it.text.toString() }==listOf("new label","%command"))
    recoveredRows.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(restoredLabel.text=="old" && restoredCommand.text=="old command" && AnDraftLifecycle.existing(indexedAfter)?.snapshot()?.size==2)
    app.callbacks.onActivityDestroyed(indexedAfter)
    val buttonsOwner=ActivityConfigNotifyButtons();val buttonsRoot=PreferenceScreen(buttonsOwner)
    val buttonTexts=EditTextPreference(buttonsOwner).apply { key="Texts";this.title="Texts";text="old" }
    buttonsRoot.addPreference(buttonTexts);buttonsOwner.preferenceScreen=buttonsRoot
    AnEnhancedEditor.open(buttonsOwner,composerHealth);press(AlertDialog.latest(),"Buttons · layout, content and commands")
    val buttonsForm=AlertDialog.latest();field(buttonsForm).setText("new")
    buttonsForm.getButton(AlertDialog.BUTTON_POSITIVE).performClick();check(buttonTexts.text=="old" && AnDraftLifecycle.existing(buttonsOwner)?.snapshot()?.single()?.draft=="new")
    app.callbacks.onActivityDestroyed(buttonsOwner)
    println("AN_INDEXED_AND_DYNAMIC_BUTTON_EDITOR_PASS")
    fun dynamic(a: android.preference.PreferenceActivity, fields: List<Triple<Int,String,String?>>): List<EditTextPreference> {
        val root = PreferenceScreen(a)
        val configured = fields.map { (id,k,v) -> EditTextPreference(a).apply { key=k; this.title=a.getString(id); text=v; root.addPreference(this) } }
        a.preferenceScreen=root; return configured
    }
    fun tableSpec(texts: String = "a,b;c,d", row: String = ";", commands: String = "one,two;three,four", update: String = "") = listOf(
        Triple(2131755941,"cells",texts),Triple(2131755948,"separator",","),Triple(2131755946,"row_separator",row),
        Triple(2131755932,"columns","2"),Triple(2131755873,"commands",commands),Triple(2131755969,"update",update))
    fun textCells(d: AlertDialog) = views(d.content).filterIsInstance<EditText>().filter { it.hint.toString().endsWith("text or image") }
    fun commandCells(d: AlertDialog) = views(d.content).filterIsInstance<EditText>().filter { it.hint.toString().endsWith("command (optional)") }
    // Appearance controls are resolved only from exact resource titles and native text controls.
    val styleSpec = listOf(Triple(2131755852,"height","50"), Triple(2131755854,"width","100"),
        Triple(2131755839,"bg","#112233"), Triple(2131755943,"fg","#ffffff"), Triple(2131755944,"size","16"),
        Triple(2131755885,"image","https://example.invalid/image"))
    val styleActivity = ActivityConfigNotificationTable(); val styleFields = dynamic(styleActivity, styleSpec)
    val styleHealth = AnHealth { 0L }
    AnEnhancedEditor.open(styleActivity,styleHealth); press(AlertDialog.latest(),"Open original Table asset and channel controls")
    press(AlertDialog.latest(),"Original · ")
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(styleFields.last().text == "https://example.invalid/image")
    AlertDialog.latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
    AnEnhancedEditor.open(styleActivity,styleHealth); press(AlertDialog.latest(),"Table layout, colors and assets")
    val styleDialog = AlertDialog.latest()
    val styleInputs = views(styleDialog.content).filterIsInstance<EditText>()
    check(styleInputs.size == 6)
    styleInputs[0].setText("25,40"); styleInputs[2].setText("20"); styleInputs[3].setText("#445566")
    val styleSession = AnDraftLifecycle.existing(styleActivity)!!
    check(styleSession.form()?.kind == AnDraftSession.FormKind.TABLE_STYLE)
    check(styleSession.snapshot().isEmpty() && styleFields[0].text == "50")
    val styleState = Bundle(); app.callbacks.onActivitySaveInstanceState(styleActivity,styleState)
    fencedDraftState(styleState); styleActivity.changing=true; app.callbacks.onActivityDestroyed(styleActivity)
    val styleAfter = ActivityConfigNotificationTable(); val styleAfterFields = dynamic(styleAfter,styleSpec)
    app.callbacks.onActivityCreated(styleAfter,styleState); check(AnEnhancedEditor.guardSave(styleAfter))
    AnEnhancedEditor.open(styleAfter,styleHealth); press(AlertDialog.latest(),"Continue unfinished structured form")
    val restoredStyle = AlertDialog.latest(); check(views(restoredStyle.content).filterIsInstance<EditText>()[0].text.toString()=="25,40")
    styleAfterFields[1].text = "200"; restoredStyle.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(styleAfter)?.snapshot()?.isEmpty()==true && AnDraftLifecycle.existing(styleAfter)?.form()!=null)
    styleAfterFields[1].text = "100"; restoredStyle.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(styleAfter)?.snapshot()?.associate { it.key to it.draft } == mapOf("height" to "25,40", "size" to "20", "bg" to "#445566"))
    check(styleAfterFields[0].text == "50" && styleAfterFields[2].text == "#112233")
    app.callbacks.onActivityDestroyed(styleAfter)
    println("AN_TABLE_STYLE_BOUNDARY_PASS")
    val table=ActivityConfigNotificationTable()
    val tableFields=dynamic(table,tableSpec())
    val h=AnHealth { 0L }
    AnEnhancedEditor.open(table,h); press(AlertDialog.latest(), "Table grid designer")
    val designer=AlertDialog.latest(); press(designer,"Add column")
    val cells=textCells(designer); val commands=commandCells(designer); check(cells.size==6 && commands.size==6)
    check(commands.map{it.text.toString()}==listOf("one","two","","three","four",""))
    cells[2].setText("e"); cells[5].setText("f"); commands[2].setText("new")
    check(designer.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
    val linked=AnDraftLifecycle.existing(table)!!
    check(linked.snapshot().associate { it.key to it.draft } == mapOf("cells" to "a,b,e;c,d,f","commands" to "one,two,new,three,four"))
    check(tableFields[0].text=="a,b;c,d" && tableFields[3].text=="2" && tableFields[4].text=="one,two;three,four")
    fun confirmFirst(a: ActivityConfigNotificationTable, accept: Boolean) {
        AnEnhancedEditor.open(a,h); press(AlertDialog.latest(),"Review / confirm drafts")
        val review=AlertDialog.latest(); views(review.content).filterIsInstance<Button>().first { it.text=="Confirm in native field" }.performClick()
        AlertDialog.latest().getButton(if(accept) AlertDialog.BUTTON_POSITIVE else AlertDialog.BUTTON_NEGATIVE).performClick()
    }
    confirmFirst(table,false); check(tableFields[0].text=="a,b;c,d")
    confirmFirst(table,true); check(tableFields[0].text=="a,b,e;c,d,f")
    check(AnEnhancedEditor.guardSave(table)); AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(linked.linkedPlan()!=null && linked.snapshot().single().key=="commands")
    // Rotate after only one linked member has been confirmed. Native values are recreated by the target fixture.
    val partialState=Bundle(); app.callbacks.onActivitySaveInstanceState(table,partialState)
    table.changing=true;app.callbacks.onActivityDestroyed(table)
    val partial=ActivityConfigNotificationTable();val partialFields=dynamic(partial,tableSpec(texts="a,b,e;c,d,f"))
    app.callbacks.onActivityCreated(partial,partialState);check(AnEnhancedEditor.guardSave(partial))
    confirmFirst(partial,true); check(partialFields[4].text=="one,two,new,three,four")
    partialFields[1].text=":";check(AnEnhancedEditor.guardSave(partial)) // unchanged dependency is stale
    partialFields[1].text=",";check(!AnEnhancedEditor.guardSave(partial))
    // Original Save may return true while showing a warning, then the user can cancel it.
    // The plan must not be lost on admission; a changed witness on the next attempt is still guarded.
    check(AnDraftLifecycle.existing(partial)?.hasChanges()==true)
    partialFields[1].text=":";check(AnEnhancedEditor.guardSave(partial))
    partialFields[1].text=",";check(!AnEnhancedEditor.guardSave(partial))
    app.callbacks.onActivityDestroyed(partial)
    val fixed=ActivityConfigNotificationTable()
    dynamic(fixed,tableSpec(texts="a,b,c,d",row="",commands=""))
    AnEnhancedEditor.open(fixed,h); press(AlertDialog.latest(),"Table grid designer")
    val fixedGrid=AlertDialog.latest(); press(fixedGrid,"Add column")
    fixedGrid.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(fixed)?.snapshot()?.isEmpty()==true) // native split would drop final empty
    textCells(fixedGrid).last().setText("f")
    fixedGrid.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(fixed)?.snapshot()?.associate { it.key to it.draft }==mapOf("cells" to "a,b,,c,d,f","columns" to "3"))
    app.callbacks.onActivityDestroyed(fixed)
    val rotatingTable=ActivityConfigNotificationTable()
    val rotatingSpec=tableSpec()
    dynamic(rotatingTable,rotatingSpec)
    AnEnhancedEditor.open(rotatingTable,h); press(AlertDialog.latest(),"Table grid designer")
    val gridBefore=AlertDialog.latest(); press(gridBefore,"Add column")
    textCells(gridBefore)[2].setText("invalid,cell");commandCells(gridBefore)[2].setText("draft command")
    check(AnDraftLifecycle.existing(rotatingTable)?.form()?.columns==3)
    val tableState=Bundle(); app.callbacks.onActivitySaveInstanceState(rotatingTable,tableState)
    fencedDraftState(tableState)
    rotatingTable.changing=true; app.callbacks.onActivityDestroyed(rotatingTable)
    val tableAfter=ActivityConfigNotificationTable(); val afterFields=dynamic(tableAfter,rotatingSpec)
    app.callbacks.onActivityCreated(tableAfter,tableState)
    check(AnEnhancedEditor.guardSave(tableAfter))
    AnEnhancedEditor.open(tableAfter,h); press(AlertDialog.latest(),"Continue unfinished structured form")
    val gridAfter=AlertDialog.latest(); val restoredCells=textCells(gridAfter)
    check(restoredCells.size==6 && restoredCells[2].text.toString()=="invalid,cell")
    check(commandCells(gridAfter)[2].text.toString()=="draft command")
    gridAfter.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(tableAfter)?.snapshot()?.isEmpty()==true && AnDraftLifecycle.existing(tableAfter)?.form()!=null)
    restoredCells[2].setText("e");restoredCells[5].setText("f");gridAfter.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(tableAfter)?.form()==null)
    check(AnDraftLifecycle.existing(tableAfter)?.snapshot()?.associate{it.key to it.draft}==mapOf("cells" to "a,b,e;c,d,f","commands" to "one,two,draft command,three,four"))
    check(afterFields[0].text=="a,b;c,d")
    confirmFirst(tableAfter,true)
    AnEnhancedEditor.open(tableAfter,h); press(AlertDialog.latest(),"Review / confirm drafts")
    press(AlertDialog.latest(),"Restore original value in native field")
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(afterFields[0].text=="a,b;c,d")
    check(AnEnhancedEditor.guardSave(tableAfter));AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(!AnEnhancedEditor.guardSave(tableAfter))
    app.callbacks.onActivityDestroyed(tableAfter)
    for (bad in listOf(tableSpec(texts="a,b|c,d",row="|"),tableSpec(update="new"),tableSpec(commands="one,two,three,four,five"))) {
        val refused=ActivityConfigNotificationTable();dynamic(refused,bad)
        AnEnhancedEditor.open(refused,h);press(AlertDialog.latest(),"Table grid designer")
        check(AlertDialog.latest().message!=null && textCells(AlertDialog.latest()).isEmpty())
        check(AnDraftLifecycle.existing(refused)?.hasChanges()==false)
        app.callbacks.onActivityDestroyed(refused)
    }
    println("AN_LINKED_TABLE_UI_PASS")
    val rotatingRule=ActivityConfigBlock(); val ruleSpec=listOf(Triple(2131755842,"app",null),Triple(2131755850,"title","old"))
    dynamic(rotatingRule,ruleSpec)
    AnEnhancedEditor.open(rotatingRule,AnHealth { 0L }); press(AlertDialog.latest(),"Rule scope / overlap preview")
    views(AlertDialog.latest().content).filterIsInstance<EditText>()[0].setText("Mail")
    val ruleState=Bundle(); app.callbacks.onActivitySaveInstanceState(rotatingRule,ruleState)
    rotatingRule.changing=true; app.callbacks.onActivityDestroyed(rotatingRule)
    val ruleAfter=ActivityConfigBlock(); dynamic(ruleAfter,ruleSpec)
    app.callbacks.onActivityCreated(ruleAfter,ruleState)
    AnEnhancedEditor.open(ruleAfter,AnHealth { 0L }); press(AlertDialog.latest(),"Continue unfinished structured form")
    check(views(AlertDialog.latest().content).filterIsInstance<EditText>()[0].text.toString()=="Mail")
    AlertDialog.latest().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
    check(AnDraftLifecycle.existing(ruleAfter)?.hasChanges()==false)
    app.callbacks.onActivityDestroyed(ruleAfter)
    val staleRule=ActivityConfigBlock(); val staleFields=dynamic(staleRule,ruleSpec)
    AnEnhancedEditor.open(staleRule,AnHealth { 0L }); press(AlertDialog.latest(),"Rule scope / overlap preview")
    val staleDialog=AlertDialog.latest(); views(staleDialog.content).filterIsInstance<EditText>()[0].setText("Mail")
    staleFields.last().text="changed outside the form"
    staleDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(staleRule)?.snapshot()?.isEmpty()==true && AnDraftLifecycle.existing(staleRule)?.form()!=null)
    staleDialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
    check(AnDraftLifecycle.existing(staleRule)?.hasChanges()==false)
    app.callbacks.onActivityDestroyed(staleRule)
    println("AN_STRUCTURED_ROTATION_BOUNDARY_PASS")
    val tile=ActivityConfigTile(); val tileField=dynamic(tile,listOf(Triple(2131755952,"manual",null))).single()
    AnEnhancedEditor.open(tile, AnHealth { 0L }); press(AlertDialog.latest(),"Select original tile")
    val selector=AlertDialog.latest(); press(selector,"Tile 40 ·")
    check(tileField.text==null && AnDraftLifecycle.existing(tile)?.snapshot()?.single()?.draft=="40")
    app.callbacks.onActivityDestroyed(tile)
    val channelSpec = listOf(Triple(2131755858,"group",null), Triple(2131755860,"channel","existing"), Triple(2131755862,"name","Original"))
    val channelOwner = ActivityConfigChannels(); val channelFields = dynamic(channelOwner, channelSpec)
    val channelFlag = android.preference.CheckBoxPreference(channelOwner).apply { key="delete"; title=channelOwner.getString(2131755864) }
    channelOwner.preferenceScreen.addPreference(channelFlag)
    AnEnhancedEditor.open(channelOwner,h); press(AlertDialog.latest(),"Channels · visual fields")
    val channelForm = AlertDialog.latest(); val channelInputs = views(channelForm.content).filterIsInstance<EditText>()
    check(channelInputs.size == 3); channelInputs[1].setText("%channel"); channelInputs[2].setText("Changed")
    val channelState = Bundle(); app.callbacks.onActivitySaveInstanceState(channelOwner, channelState); fencedDraftState(channelState)
    channelOwner.changing=true; app.callbacks.onActivityDestroyed(channelOwner)
    // A stale dialog after destruction may not stage or mutate anything.
    channelForm.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(channelFields[1].text == "existing" && channelFields[2].text == "Original")
    val channelAfter = ActivityConfigChannels(); val afterChannelFields = dynamic(channelAfter,channelSpec)
    app.callbacks.onActivityCreated(channelAfter,channelState); AnEnhancedEditor.open(channelAfter,h)
    press(AlertDialog.latest(),"Continue unfinished structured form"); val channelRestored=AlertDialog.latest()
    check(views(channelRestored.content).filterIsInstance<EditText>().map { it.text.toString() } == listOf("","%channel","Changed"))
    val duplicate = android.preference.CheckBoxPreference(channelAfter).apply { key="ambiguous"; title=channelAfter.getString(2131755860) }
    channelAfter.preferenceScreen.addPreference(duplicate)
    channelRestored.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(channelAfter)?.snapshot()?.isEmpty()==true && AnDraftLifecycle.existing(channelAfter)?.form()!=null)
    channelAfter.preferenceScreen.removePreference(duplicate)
    afterChannelFields[2].isEnabled=false; channelRestored.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(channelAfter)?.snapshot()?.isEmpty()==true)
    afterChannelFields[2].isEnabled=true; channelRestored.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(channelAfter)?.snapshot()?.associate { it.key to it.draft } == mapOf("channel" to "%channel", "name" to "Changed"))
    check(afterChannelFields[1].text=="existing" && afterChannelFields[2].text=="Original")
    app.callbacks.onActivityDestroyed(channelAfter)
    val tileEditor=ActivityConfigTile(); val tileFields=dynamic(tileEditor,listOf(Triple(2131755952,"number","1"),Triple(2131755956,"command",null),Triple(2131755961,"label","Old"),Triple(2131755965,"subtitle",null)))
    AnEnhancedEditor.open(tileEditor,h);press(AlertDialog.latest(),"Quick Settings · visual fields")
    val tileForm=AlertDialog.latest(); val tileInputs=views(tileForm.content).filterIsInstance<EditText>()
    check(tileInputs.size==4);tileInputs[1].setText("%action");tileInputs[2].setText("New")
    tileForm.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(tileEditor)?.snapshot()?.associate { it.key to it.draft } == mapOf("command" to "%action", "label" to "New"))
    check(tileFields[1].text==null && tileFields[2].text=="Old")
    app.callbacks.onActivityDestroyed(tileEditor)
    val toastOwner=ActivityConfigInterceptToastEvent(); val toastFields=dynamic(toastOwner,listOf(Triple(2131755858,"App","Mail"),Triple(2131755862,"Text","old")))
    AnEnhancedEditor.open(toastOwner,h);press(AlertDialog.latest(),"Toasts · visual criteria and fields")
    val toastForm=AlertDialog.latest();val toastInputs=views(toastForm.content).filterIsInstance<EditText>()
    check(toastInputs.size==2);toastInputs[1].setText("%text");toastForm.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(toastFields.last().text=="old" && AnDraftLifecycle.existing(toastOwner)?.snapshot()?.single()?.draft=="%text")
    app.callbacks.onActivityDestroyed(toastOwner)
    println("AN_CHANNEL_TILE_TOAST_EDITOR_BOUNDARIES_PASS")
    val block=ActivityConfigBlock(); val blockFields=dynamic(block,listOf(Triple(2131755842,"app",null),Triple(2131755850,"title","old")))
    AnEnhancedEditor.open(block, AnHealth { 0L }); press(AlertDialog.latest(),"Rule scope / overlap preview")
    val rules=AlertDialog.latest(); val inputs=views(rules.content).filterIsInstance<EditText>(); check(inputs.size==3)
    inputs[0].setText("Mail"); inputs[1].setText("%title"); inputs[2].setText("mail")
    press(rules,"Inspect possible overlap"); check(views(rules.content).filterIsInstance<android.widget.TextView>().any { it.text.toString().contains("same literal app name") })
    check(rules.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
    check(blockFields.first().text==null && blockFields.last().text=="old")
    check(AnDraftLifecycle.existing(block)?.snapshot()?.associate { it.key to it.draft }==mapOf("app" to "Mail","title" to "%title"))
    app.callbacks.onActivityDestroyed(block)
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
    specializedEditors(app)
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
    check(views(screen.content).filterIsInstance<Button>().any { it.text=="Native transaction ownership / review" })
    check(views(screen.content).filterIsInstance<Button>().none { it.text.toString().contains("fixture",true) })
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
    val typedUi=ActivityConfigNotify();configure(typedUi)
    val typedToggle=android.preference.CheckBoxPreference(typedUi).apply { key="typed_ui_flag"; this.title="Typed option"; isChecked=false }
    typedUi.preferenceScreen.addPreference(typedToggle)
    app.callbacks.onActivityResumed(typedUi)
    AnEnhancedEditor.open(typedUi);press(AlertDialog.latest(),"Native transaction ownership / review")
    val expired=AlertDialog.latest();app.callbacks.onActivityPaused(typedUi)
    expired.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    check(AnDraftLifecycle.existing(typedUi)?.nativeTransaction()==null)
    app.callbacks.onActivityResumed(typedUi)
    AnEnhancedEditor.open(typedUi);press(AlertDialog.latest(),"Native transaction ownership / review")
    AlertDialog.latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    val typedSession=AnDraftLifecycle.existing(typedUi)!!;val journal=typedSession.nativeTransaction()!!
    check(!typedSession.stage("config_notification_title",null,"conflicting draft"))
    press(AlertDialog.latest(),"Typed option");check(typedToggle.isChecked && journal.pendingKey()==typedToggle.key)
    check(AnEnhancedEditor.guardSave(typedUi) && AnEnhancedEditor.guardNativeCancel(typedUi))
    AnEnhancedEditor.open(typedUi);press(AlertDialog.latest(),"Native transaction ownership / review")
    press(AlertDialog.latest(),"Confirm reviewed native change")
    check(!AnEnhancedEditor.guardSave(typedUi) && AnEnhancedEditor.guardNativeCancel(typedUi))
    AnEnhancedEditor.open(typedUi);press(AlertDialog.latest(),"Native transaction ownership / review")
    press(AlertDialog.latest(),"Begin original-value restoration")
    AnEnhancedEditor.open(typedUi);press(AlertDialog.latest(),"Native transaction ownership / review")
    press(AlertDialog.latest(),"Restore Typed option in native control")
    check(!typedToggle.isChecked && journal.pendingKey()==typedToggle.key)
    AnEnhancedEditor.open(typedUi);press(AlertDialog.latest(),"Native transaction ownership / review")
    press(AlertDialog.latest(),"Confirm reviewed native change")
    AnEnhancedEditor.open(typedUi);press(AlertDialog.latest(),"Native transaction ownership / review")
    press(AlertDialog.latest(),"Finish verified native restoration")
    check(typedSession.nativeTransaction()==null && !AnEnhancedEditor.guardNativeCancel(typedUi))
    app.callbacks.onActivityDestroyed(typedUi)
    println("AN_F1D_TYPED_TRANSACTION_UI_PASS")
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
