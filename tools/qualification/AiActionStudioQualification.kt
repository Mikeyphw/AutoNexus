import android.app.AlertDialog
import android.preference.*
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.*
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.mikeyphw.autonexus.autoinput.AiActionDraft
import io.github.mikeyphw.autonexus.autoinput.AiActionStudio
import io.github.mikeyphw.autonexus.autoinput.AiEditorHooks

internal fun runAiActionStudioQualification() {
    val raw = "click(text,\"a,b\")\n\nwait(%delay),back()"
    val draft = AiActionDraft.open(raw)!!
    check(draft.steps.size == 3 && draft.proposed() == raw && !draft.dirty)
    check(draft.move(2, 0) && draft.steps.first() == "back()")
    check(draft.duplicate(1) && draft.steps.size == 4)
    check(draft.undo() && draft.steps.size == 3 && draft.undo() && draft.proposed() == raw)
    check(draft.replace(0, "click(%target)") && draft.steps[1] == "wait(%delay)")
    check(!draft.insert("back(),back()") && !draft.insert("click(\"bad)") && !draft.move(-1, 0))
    check(AiActionDraft.open("x(".repeat(17)+")".repeat(17)) == null)
    check(AiActionDraft.open("x".repeat(8193)) == null)
    check(AiActionDraft.open((1..65).joinToString(","){"back()"}) == null)
    println("AI_F1B_DRAFT_ORDER_UNDO_OPAQUE_SPANS_PASS")
    val type = Class.forName(AiActionStudio.OWNER)
    val parser = Class.forName("com.joaomgcd.common.D")
    val base = Class.forName("com.joaomgcd.common.tasker.PreferenceActivitySingle")
    val billing = Class.forName("com.joaomgcd.common.billing.PreferenceActivitySingleInAppFullVersion")
    val create = XposedBridge.hooks.getValue(billing.getDeclaredMethod("onCreateOptionsMenu", Menu::class.java))
    val choose = XposedBridge.hooks.getValue(billing.getDeclaredMethod("onOptionsItemSelected", MenuItem::class.java))
    val resume = XposedBridge.hooks.getValue(base.getDeclaredMethod("onResume"))
    val pause = XposedBridge.hooks.getValue(base.getDeclaredMethod("onPause"))
    fun descendants(v:View):List<View> = listOf(v)+(if(v is LinearLayout)v.children.flatMap(::descendants) else emptyList())
    fun button(d:AlertDialog,n:String)=descendants(d.content!!).filterIsInstance<Button>().single{it.text.toString()==n}
    fun labels(d:AlertDialog)=descendants(d.content!!).filterIsInstance<TextView>().map{it.text.toString()}
    fun input(d:AlertDialog)=descendants(d.content!!).filterIsInstance<EditText>().single()
    val a = type.getConstructor().newInstance() as PreferenceActivity
    val original = EditTextPreference().apply { key="Action"; text=raw }
    val timing = EditTextPreference().apply { key="CheckMs" }; val root = PreferenceScreen().apply { children.add(original); children.add(timing) }; a.preferenceScreen=root
    type.getField("action").set(a,original)
    resume.afterHookedMethod(XC_MethodHook.MethodHookParam(a,emptyArray()))
    val menu=Menu()
    create.afterHookedMethod(XC_MethodHook.MethodHookParam(a,arrayOf(menu)).apply{result=true})
    fun open():AlertDialog {
        choose.beforeHookedMethod(XC_MethodHook.MethodHookParam(a,arrayOf(menu.findItem(AiEditorHooks.MENU_ID)!!)))
        val first=AlertDialog.history.last();button(first,"Action Studio").performClick();check(!first.isShowing)
        return AlertDialog.history.last().also{check(it.isShowing && it.title=="AutoInput · Action Studio")}
    }
    choose.beforeHookedMethod(XC_MethodHook.MethodHookParam(a,arrayOf(menu.findItem(AiEditorHooks.MENU_ID)!!)))
    button(AlertDialog.history.last(),"Action Studio · Timing · checkMs").performClick();check(timing.clicks==1 && !AlertDialog.history.last().isShowing)
    var d=open();check(labels(d).none{"a,b" in it || "%delay" in it});check(labels(d).any{"runtime variables" in it})
    button(d,"Move step 3 up").performClick();button(d,"Duplicate step 2").performClick();button(d,"Undo last sequence change").performClick()
    check(original.text==raw && original.changeCalls==0)
    button(d,"Choose native action kind").performClick();button(d,"click · minimum 2 parameters").performClick();button(d,"Target mode: id").performClick();check(input(d).text.toString()=="click(id,)")
    button(d,"Add step to draft").performClick();check(labels(d).any{"Enter one reviewed" in it});check(original.text==raw)
    button(d,"Choose native action kind").performClick();button(d,"wait · minimum 1 parameters").performClick();check(input(d).text.toString()=="wait()")
    button(d,"Add step to draft").performClick();check(labels(d).any{"Enter one reviewed" in it});check(original.text==raw)
    input(d).text="wait(%more)";button(d,"Add step to draft").performClick()
    button(d,"Review draft before applying").performClick();button(d,"Apply reviewed sequence to original editor").performClick()
    check(!d.isShowing && original.changeCalls==1 && original.writes==2 && original.text=="click(text,\"a,b\"),back(),wait(%delay),wait(%more)")
    println("AI_F1B_NATIVE_FIELD_SINGLE_REVIEWED_WRITE_PASS")
    println("AI_F1B_NATIVE_TARGET_AND_TIMING_CONTROLS_PASS")
    val after=original.text
    d=open();button(d,"Remove step 1").performClick();d.dismiss();check(original.text==after && original.changeCalls==1)
    d=open();button(d,"Remove step 1").performClick();button(d,"Review draft before applying").performClick();original.acceptChange=false
    button(d,"Apply reviewed sequence to original editor").performClick();check(original.text==after && original.changeCalls==2 && original.writes==2);d.dismiss();original.acceptChange=true
    println("AI_F1B_DISCARD_AND_NATIVE_VETO_PASS")
    d=open();button(d,"Remove step 1").performClick();button(d,"Review draft before applying").performClick();val stale=button(d,"Apply reviewed sequence to original editor")
    val replacement=EditTextPreference().apply{key="Action";text=after};root.children.clear();root.children.add(replacement);type.getField("action").set(a,replacement)
    stale.performClick();check(original.changeCalls==2 && replacement.changeCalls==0 && replacement.text==after);d.dismiss()
    d=open();button(d,"Remove step 1").performClick();button(d,"Review draft before applying").performClick();val paused=button(d,"Apply reviewed sequence to original editor")
    pause.beforeHookedMethod(XC_MethodHook.MethodHookParam(a,emptyArray()));paused.performClick();check(!d.isShowing && replacement.changeCalls==0)
    resume.afterHookedMethod(XC_MethodHook.MethodHookParam(a,emptyArray()))
    println("AI_F1B_STALE_FIELD_AND_LIFECYCLE_REFUSAL_PASS")
    replacement.text="unknown(payload)";d=open();check(labels(d).any{"Native parser did not confirm" in it});check(descendants(d.content!!).none{it is Button});d.dismiss()
    replacement.text="click(text,one),back()";parser.getField("mismatch").setBoolean(null,true);d=open();check(labels(d).any{"Native parser did not confirm" in it});d.dismiss();parser.getField("mismatch").setBoolean(null,false)
    parser.getField("fail").setBoolean(null,true);d=open();check(labels(d).any{"Native parser did not confirm" in it});d.dismiss();parser.getField("fail").setBoolean(null,false)
    check(replacement.changeCalls==0)
    println("AI_F1B_UNKNOWN_PARSER_MISMATCH_AND_EXCEPTION_REFUSAL_PASS")
    println("AI_F1B_COMPILED_ACTION_STUDIO_PASS")
}
