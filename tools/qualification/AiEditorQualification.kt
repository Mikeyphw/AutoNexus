import android.app.AlertDialog
import android.preference.*
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.*
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import io.github.mikeyphw.autonexus.autoinput.AiEditorCatalog
import io.github.mikeyphw.autonexus.autoinput.AiEditorHooks
import io.github.mikeyphw.autonexus.autoinput.AiIdentity

/** Real injected source against platform/target doubles, not actual Android or Tasker serialization acceptance. */
internal fun runAiEditorQualification() {
    val billing = Class.forName("com.joaomgcd.common.billing.PreferenceActivitySingleInAppFullVersion")
    val base = Class.forName("com.joaomgcd.common.tasker.PreferenceActivitySingle")
    val create = XposedBridge.hooks.getValue(billing.getDeclaredMethod("onCreateOptionsMenu", Menu::class.java))
    val select = XposedBridge.hooks.getValue(billing.getDeclaredMethod("onOptionsItemSelected", MenuItem::class.java))
    val resume = XposedBridge.hooks.getValue(base.getDeclaredMethod("onResume"))
    val pause = XposedBridge.hooks.getValue(base.getDeclaredMethod("onPause"))
    fun activity(suffix:String):PreferenceActivity = Class.forName("com.joaomgcd.autoinput.activity.ActivityConfig$suffix").getConstructor().newInstance() as PreferenceActivity
    fun resumed(a:PreferenceActivity){resume.afterHookedMethod(XC_MethodHook.MethodHookParam(a, emptyArray()))}
    fun paused(a:PreferenceActivity){pause.beforeHookedMethod(XC_MethodHook.MethodHookParam(a, emptyArray()))}
    fun menu(a:PreferenceActivity,m:Menu=Menu(),ok:Boolean=true):Menu {
        create.afterHookedMethod(XC_MethodHook.MethodHookParam(a,arrayOf(m)).apply{result=ok});return m
    }
    fun choose(a:PreferenceActivity,i:MenuItem):Any?=XC_MethodHook.MethodHookParam(a,arrayOf(i)).also { select.beforeHookedMethod(it) }.result
    fun descendants(v:View):List<View> = listOf(v)+(if(v is LinearLayout)v.children.flatMap(::descendants)else emptyList())
    fun last()=AlertDialog.history.last()
    fun button(d:AlertDialog,name:String):Button=descendants(d.content!!).filterIsInstance<Button>().single{it.text.toString().endsWith(name)}
    fun labels(d:AlertDialog)=descendants(d.content!!).filterIsInstance<TextView>().map{it.text.toString()}
    fun search(d:AlertDialog,q:String){descendants(d.content!!).filterIsInstance<EditText>().single().text=q}
    fun <T:Preference> field(p:T,key:String):T=p.apply{this.key=key}
    fun open(a:PreferenceActivity,m:Menu):AlertDialog {
        val before=AlertDialog.history.size;check(choose(a,m.findItem(AiEditorHooks.MENU_ID)!!)==true)
        check(AlertDialog.history.size==before+1);return last()
    }
    check(AiEditorCatalog.fields.size==48)
    for (name in AiIdentity.editors) {
        val a=Class.forName(name).getConstructor().newInstance() as PreferenceActivity
        a.preferenceScreen=PreferenceScreen();resumed(a)
        val m=menu(a);val d=open(a,m);check(d.isShowing);check(labels(d).any { "No reviewed controls" in it });d.dismiss()
    }
    println("AI_F1A_ALL_18_EDITOR_ROUTES_PASS")
    val a=activity("PerformAction")
    val root=PreferenceScreen();a.preferenceScreen=root
    val text=field(EditTextPreference(),"ActionId");val list=field(ListPreference(),"ActionType")
    val toggle=field(CheckBoxPreference(),"IsTaskerAction")
    val secret=field(EditTextPreference(),"Password")
    val custom=field(object:EditTextPreference(){},"TextToWrite")
    val wrong=field(EditTextPreference(),"StoredAction")
    val dupe1=field(EditTextPreference(),"RepeatTimes");val dupe2=field(EditTextPreference(),"RepeatTimes")
    val disabled=field(EditTextPreference(),"NearbyText").apply{isEnabled=false}
    root.children.addAll(listOf(text,list,toggle,secret,custom,wrong,dupe1,dupe2,disabled))
    resumed(a);val m=menu(a);var d=open(a,m)
    check(labels(d).any { it.endsWith("ActionId") });check(labels(d).any { it.endsWith("ActionType") });check(labels(d).any { it.endsWith("IsTaskerAction") })
    for (unlisted in listOf("Password","TextToWrite","StoredAction","RepeatTimes","NearbyText","SECRET_NOT_LOGGED")) check(labels(d).none { unlisted in it })
    button(d,"ActionId").performClick();check(text.clicks==1 && text.stored=="SECRET_NOT_LOGGED" && !d.isShowing)
    d=open(a,m);button(d,"ActionType").performClick();check(list.clicks==1)
    d=open(a,m);button(d,"IsTaskerAction").performClick();check(toggle.clicks==1 && toggle.checked)
    println("AI_F1A_NATIVE_CONTROLS_AND_SENSITIVE_REFUSAL_PASS")
    val event=activity("InputActionEvent");val er=PreferenceScreen();event.preferenceScreen=er
    val multi=field(MultiSelectListPreference(),"ActionTypes");er.children.add(multi);resumed(event);val em=menu(event)
    button(open(event,em),"ActionTypes").performClick();check(multi.clicks==1)
    println("AI_F1A_MULTICHOICE_PASS")
    d=open(a,m);val stale=button(d,"ActionId");root.children.remove(text);val replacement=field(EditTextPreference(),"ActionId");root.children.add(replacement)
    stale.performClick();check(text.clicks==1 && replacement.clicks==0 && labels(d).any { "changed" in it });d.dismiss()
    d=open(a,m);val disabledButton=button(d,"ActionId");replacement.isEnabled=false;disabledButton.performClick();check(replacement.clicks==0);d.dismiss();replacement.isEnabled=true
    d=open(a,m);val rootButton=button(d,"ActionId");a.preferenceScreen=PreferenceScreen();rootButton.performClick();check(replacement.clicks==0);d.dismiss();a.preferenceScreen=root
    println("AI_F1A_REPLACED_DISABLED_ROOT_REFUSAL_PASS")
    val many=activity("PerformAction");val mr=PreferenceScreen();many.preferenceScreen=mr
    AiEditorCatalog.fields.values.filter { it.section in setOf("Action and target","Timing and execution") }.forEach { f ->
        val p=when(f.widget){"EditTextPreference"->EditTextPreference();"ListPreference"->ListPreference();"MultiSelectListPreference"->MultiSelectListPreference();"CheckBoxPreference"->CheckBoxPreference();else->error("fixture widget")};mr.children.add(field(p,f.key))
    }
    resumed(many);val mm=menu(many);d=open(many,mm);val first=button(d,"ActionId");button(d,"Next page").performClick();check(labels(d).any { "page 2/" in it });first.performClick();check(mr.children.all{it.clicks==0});button(d,"Previous page").performClick()
    search(d,"RepeatTimes");check(labels(d).any{it.endsWith("RepeatTimes")} && labels(d).none{it.endsWith("ActionId")});button(d,"RepeatTimes").performClick();check(mr.children.single{it.key=="RepeatTimes"}.clicks==1)
    println("AI_F1A_PAGINATION_SEARCH_STALE_CALLBACK_PASS")
    val foreign=PreferenceActivity().apply{preferenceScreen=PreferenceScreen()};resumed(foreign);check(menu(foreign).findItem(AiEditorHooks.MENU_ID)==null)
    val original=Menu().apply{add(0,AiEditorHooks.MENU_ID,0,"original item")};menu(a,original);check(choose(a,original.findItem(AiEditorHooks.MENU_ID)!!)==null)
    val fresh=menu(a);val own=fresh.findItem(AiEditorHooks.MENU_ID)!!;menu(a,fresh);check(fresh.findItem(AiEditorHooks.MENU_ID)===own)
    d=open(a,fresh);val oldField=button(d,"ActionId");fresh.replace(AiEditorHooks.MENU_ID);check(choose(a,own)==null);oldField.performClick();check(replacement.clicks==0);d.dismiss()
    println("AI_F1A_MENU_COLLISION_IDENTITY_REFUSAL_PASS")
    val m2=menu(a);d=open(a,m2);val old=button(d,"ActionId");paused(a);check(!d.isShowing);old.performClick();check(replacement.clicks==0)
    val count=AlertDialog.history.size;check(choose(a,m2.findItem(AiEditorHooks.MENU_ID)!!)==true);check(AlertDialog.history.size==count)
    resumed(a);d=open(a,m2);a.isDestroyed=true;button(d,"ActionId").performClick();check(replacement.clicks==0);d.dismiss()
    println("AI_F1A_PAUSE_DESTROY_REFUSAL_PASS")
    val oversized=activity("PerformAction");val big=PreferenceScreen();oversized.preferenceScreen=big;repeat(260){big.children.add(Preference())};resumed(oversized);d=open(oversized,menu(oversized));check(labels(d).any{"exceeds the safe limit" in it});d.dismiss()
    val cyclic=activity("PerformAction");val cr=PreferenceScreen();cr.children.add(cr);cyclic.preferenceScreen=cr;resumed(cyclic);d=open(cyclic,menu(cyclic));check(labels(d).any{"exceeds the safe limit" in it});d.dismiss()
    println("AI_F1A_BOUNDED_HIERARCHY_PASS")
    println("AI_F1A_COMPILED_EDITOR_FIXTURE_PASS")
}
