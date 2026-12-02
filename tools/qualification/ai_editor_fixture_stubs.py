"""Deliberately limited JVM platform doubles for the real AI-F1A UI/hook source."""
UI = {
    'ai_views.kt': '''package android.view
open class View { var isSaveEnabled=true;var id=0;var labelFor=0;private var listener: ((View)->Unit)?=null;fun setOnClickListener(l:(View)->Unit){listener=l};fun performClick(){listener?.invoke(this)};companion object {private var next=0;fun generateViewId()=++next} }
class MenuItem(val itemId:Int)
class Menu { private val items=HashMap<Int,MenuItem>();fun findItem(id:Int)=items[id];fun add(group:Int,id:Int,order:Int,title:CharSequence)=MenuItem(id).also{items[id]=it};fun replace(id:Int)=MenuItem(id).also{items[id]=it};companion object {const val NONE=0} }
''',
    'ai_widgets.kt': '''package android.widget
import android.content.Context
import android.view.View
import android.text.*
open class TextView(c:Context):View(){open var text:CharSequence=""}
class Button(c:Context):TextView(c){fun setAllCaps(v:Boolean){}}
open class LinearLayout(c:Context):View(){var orientation=0;val children=ArrayList<View>();fun addView(v:View){children.add(v)};fun removeAllViews(){children.clear()};companion object {const val VERTICAL=1}}
class ScrollView(c:Context):LinearLayout(c)
class EditText(c:Context):TextView(c){var hint:CharSequence="";var filters:Array<InputFilter> = emptyArray();private val watchers=ArrayList<TextWatcher>();override var text:CharSequence="";set(value){field=value;watchers.forEach{it.afterTextChanged(Editable(value.toString()))}};fun append(v:CharSequence){text=text.toString()+v};fun setSingleLine(v:Boolean){};fun addTextChangedListener(w:TextWatcher){watchers.add(w)}}
''',
    'ai_text.kt': '''package android.text
class Editable(val value:String):CharSequence by value { override fun toString()=value }
interface InputFilter { class LengthFilter(val limit:Int):InputFilter }
interface TextWatcher {fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int);fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int);fun afterTextChanged(s:Editable?)}
''',
    'ai_preferences.kt': '''package android.preference
import android.content.Context
open class Preference {var key:String?=null;var isEnabled=true;var isSelectable=true;var clicks=0;var acceptChange=true;var changeCalls=0;var onChange: (() -> Unit)?=null;protected fun callChangeListener(value:Any?):Boolean { changeCalls++;onChange?.invoke();return acceptChange };fun performClick(screen:PreferenceScreen){if(isEnabled && isSelectable){clicks++;onClick()}};protected open fun onClick(){} }
open class PreferenceGroup:Preference(){val children=ArrayList<Preference>();val preferenceCount get()=children.size;fun getPreference(i:Int):Preference?=children.getOrNull(i)}
class PreferenceScreen:PreferenceGroup()
open class EditTextPreference:Preference(){var stored="SECRET_NOT_LOGGED";var writes=0;var text:String?=null;set(value){field=value;writes++}}
class ListPreference:Preference()
class MultiSelectListPreference:Preference()
class CheckBoxPreference:Preference(){var checked=false;override fun onClick(){checked=!checked}}
class SwitchPreference:Preference()
open class PreferenceActivity:Context(){var preferenceScreen:PreferenceScreen?=null;var isFinishing=false;var isDestroyed=false}
''',
    'ai_dialog.kt': '''package android.app
import android.content.Context
import android.view.View
class AlertDialog private constructor(val title:CharSequence?,val content:View?) {var isShowing=false;private set;fun show(){isShowing=true;history.add(this)};fun dismiss(){isShowing=false};fun setCanceledOnTouchOutside(v:Boolean){};companion object {val history=ArrayList<AlertDialog>()};class Builder(c:Context){private var title:CharSequence?=null;private var content:View?=null;fun setTitle(v:CharSequence)=apply{title=v};fun setView(v:View)=apply{content=v};fun setPositiveButton(v:CharSequence,l:Any?)=this;fun create()=AlertDialog(title,content)}}
''',
}
