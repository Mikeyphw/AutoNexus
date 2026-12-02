package io.github.mikeyphw.autonexus.autoinput

import android.app.AlertDialog
import android.preference.Preference
import android.preference.PreferenceActivity
import android.preference.PreferenceGroup
import android.preference.PreferenceScreen
import android.preference.EditTextPreference
import android.preference.ListPreference
import android.preference.MultiSelectListPreference
import android.preference.CheckBoxPreference
import android.preference.SwitchPreference
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import de.robv.android.xposed.XC_MethodHook
import io.github.mikeyphw.autonexus.termuxtasker.ScopedHookSet
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import java.util.WeakHashMap

/** Independent editor-only group installed only after AI-F0's exact APK attestation. */
@Suppress("DEPRECATION")
internal object AiEditorHooks {
    internal const val MENU_ID = 0x41494631
    private const val BASE = "com.joaomgcd.common.tasker.PreferenceActivitySingle"
    private const val OWNER = "com.joaomgcd.common.billing.PreferenceActivitySingleInAppFullVersion"
    private val group = ScopedHookSet()
    private var reviewed: Set<Class<*>> = emptySet()
    private var studio: AiActionStudio? = null
    private class State {
        var resumed = false
        var menu: WeakReference<Menu>? = null
        var item: WeakReference<MenuItem>? = null
        var dialog: WeakReference<AlertDialog>? = null
    }
    // Only activity-thread hooks/clicks access this map. No strongly retained Activity or Preference.
    private val states = WeakHashMap<PreferenceActivity, State>()
    private fun activity(value: Any?): PreferenceActivity? =
        (value as? PreferenceActivity)?.takeIf { it.javaClass in reviewed }
    private fun live(a: PreferenceActivity, state: State): Boolean =
        states[a] === state && state.resumed && !a.isFinishing && !a.isDestroyed

    fun install(loader: ClassLoader): Boolean {
        if (group.active.get()) return true
        try {
            fun cls(name: String) = Class.forName(name, false, loader).also { check(it.classLoader === loader) }
            val base = cls(BASE)
            val owner = cls(OWNER)
            val types = AiIdentity.editors.map(::cls).toSet()
            check(base.isAssignableFrom(owner) && PreferenceActivity::class.java.isAssignableFrom(base))
            check(types.size == 18 && types.all(owner::isAssignableFrom))
            fun method(type: Class<*>, name: String, ret: Class<*>, flags: Int, vararg args: Class<*>): Method =
                type.getDeclaredMethod(name, *args).also { check(it.returnType == ret && it.modifiers == flags && it.declaringClass === type) }
            val click = Preference::class.java.getDeclaredMethod("performClick", PreferenceScreen::class.java).apply {
                check(returnType == Void.TYPE && !Modifier.isStatic(modifiers))
                isAccessible = true
            }
            val bool = Boolean::class.javaPrimitiveType!!
            reviewed = types
            studio = AiActionStudio.resolve(loader)
            group.install(listOf(
                method(base, "onResume", Void.TYPE, Modifier.PROTECTED) to object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!group.active.get() || param.hasThrowable()) return
                        try { activity(param.thisObject)?.let { states.getOrPut(it) { State() }.resumed = true } }
                        catch (_: Throwable) { }
                    }
                },
                method(base, "onPause", Void.TYPE, Modifier.PROTECTED) to object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!group.active.get()) return
                        try {
                            val a = activity(param.thisObject) ?: return
                            val state = states[a] ?: return
                            state.resumed = false
                            state.dialog?.get()?.dismiss()
                            state.dialog = null
                        } catch (_: Throwable) { }
                    }
                },
                method(owner, "onCreateOptionsMenu", bool, Modifier.PUBLIC, Menu::class.java) to object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!group.active.get() || param.hasThrowable() || param.result != true) return
                        try {
                            val a = activity(param.thisObject) ?: return
                            if (a.isFinishing || a.isDestroyed || a.preferenceScreen == null) return
                            val menu = param.args.getOrNull(0) as? Menu ?: return
                            val state = states.getOrPut(a) { State() }
                            val existing = menu.findItem(MENU_ID)
                            if (existing != null) {
                                if (state.menu?.get() !== menu || state.item?.get() !== existing) {
                                    state.dialog?.get()?.dismiss()
                                    state.dialog = null
                                    state.menu = null
                                    state.item = null
                                }
                                return
                            }
                            state.dialog?.get()?.dismiss()
                            state.dialog = null
                            val item = menu.add(Menu.NONE, MENU_ID, Menu.NONE, "AutoNexus · Enhanced editor")
                            state.menu = WeakReference(menu)
                            state.item = WeakReference(item)
                        } catch (_: Throwable) { }
                    }
                },
                method(owner, "onOptionsItemSelected", bool, Modifier.PUBLIC, MenuItem::class.java) to object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!group.active.get()) return
                        try {
                            val a = activity(param.thisObject) ?: return
                            val state = states[a] ?: return
                            val item = param.args.getOrNull(0) as? MenuItem ?: return
                            if (item.itemId != MENU_ID || state.item?.get() !== item || state.menu?.get()?.findItem(MENU_ID) !== item) return
                            // Consume exactly the module-owned item; every original item and result stays untouched.
                            param.result = true
                            if (!live(a, state) || state.dialog?.get()?.isShowing == true) return
                            open(a, state, click)
                        } catch (_: Throwable) { }
                    }
                }
            ))
            return true
        } catch (_: Throwable) {
            // Atomic registration removes partial hooks. Native editor remains available.
            reviewed = emptySet()
            studio = null
            return false
        }
    }

    private data class Entry(val preference: Preference, val screen: PreferenceScreen, val field: AiEditorCatalog.Field)
    private fun widget(p: Preference): String = when (p.javaClass) {
        EditTextPreference::class.java -> "EditTextPreference"
        ListPreference::class.java -> "ListPreference"
        MultiSelectListPreference::class.java -> "MultiSelectListPreference"
        CheckBoxPreference::class.java -> "CheckBoxPreference"
        SwitchPreference::class.java -> "SwitchPreference"
        else -> ""
    }
    private fun entries(root: PreferenceScreen, family: AiEditorCatalog.Family): List<Entry>? {
        val seen = IdentityHashMap<Preference, Boolean>()
        val counts = HashMap<String, Int>()
        val result = ArrayList<Entry>()
        fun visit(pref: Preference, screen: PreferenceScreen, depth: Int): Boolean {
            if (depth > 16 || seen.size >= AiEditorCatalog.MAX_NODES || seen.put(pref, true) != null) return false
            val key = pref.key
            if (key != null) counts[key] = (counts[key] ?: 0) + 1
            if (pref is PreferenceGroup) {
                if (pref.preferenceCount > AiEditorCatalog.MAX_NODES) return false
                for (index in 0 until pref.preferenceCount) {
                    val child = pref.getPreference(index) ?: return false
                    if (!visit(child, if (pref is PreferenceScreen) pref else screen, depth + 1)) return false
                }
            } else {
                val field = AiEditorCatalog.admitted(family, key, widget(pref))
                if (field != null && pref.isEnabled && pref.isSelectable) result += Entry(pref, screen, field)
            }
            return true
        }
        if (!visit(root, root, 0)) return null
        return result.filter { counts[it.field.key] == 1 }.sortedWith(compareBy({ it.field.section }, { it.field.key }))
    }

    private fun open(a: PreferenceActivity, state: State, click: Method) {
        val root = a.preferenceScreen ?: return
        val family = AiEditorCatalog.family(a.javaClass.name) ?: return
        fun currentEntries(): List<Entry>? {
            val base = entries(root, family) ?: return null
            val dynamic = studio?.options(a, root).orEmpty().map { option ->
                Entry(option.preference, option.screen, AiEditorCatalog.Field(option.key, option.widget, option.section))
            }
            return base + dynamic
        }
        val original = currentEntries()
        val column = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val query = EditText(a).apply {
            id = View.generateViewId()
            hint = "Search reviewed field names"
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(AiEditorCatalog.MAX_QUERY))
        }
        val label = TextView(a).apply { text = "Search fields"; labelFor = query.id }
        val explanation = TextView(a).apply {
            text = "Only reviewed, currently enabled standard controls are listed. Native controls may update their configuration immediately. Use the original editor to Save or Cancel. Unsupported or sensitive controls remain in the original editor. No field values are copied."
        }
        column.addView(explanation)
        column.addView(label)
        column.addView(query)
        val rows = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        column.addView(rows)
        val scroll = ScrollView(a).apply { addView(column) }
        val dialog = AlertDialog.Builder(a).setTitle("AutoInput · ${family.label}")
            .setView(scroll).setPositiveButton("Original editor", null).create()
        var page = 0
        var generation = 0
        fun stillOpen(): Boolean = live(a, state) && state.dialog?.get() === dialog && dialog.isShowing &&
            state.item?.get()?.let { state.menu?.get()?.findItem(MENU_ID) === it } == true
        fun render() {
            val version = ++generation
            rows.removeAllViews()
            val candidates = original.orEmpty().filter { AiEditorCatalog.matches(it.field, query.text.toString()) }
            val lastPage = ((candidates.size - 1).coerceAtLeast(0)) / AiEditorCatalog.PAGE_SIZE
            page = page.coerceIn(0, lastPage)
            rows.addView(TextView(a).apply {
                text = if (original == null) "Original hierarchy is unavailable or exceeds the safe limit."
                    else if (candidates.isEmpty()) "No reviewed controls here. Use the original editor."
                    else "${candidates.size} reviewed controls · page ${page + 1}/${lastPage + 1}"
            })
            fun addButton(title: String, action: () -> Unit) {
                rows.addView(Button(a).apply { text = title; setAllCaps(false); setOnClickListener {
                    try { if (version == generation && stillOpen()) action() } catch (_: Throwable) { dialog.dismiss() }
                } })
            }
            val actionStudio = studio
            if (actionStudio != null && actionStudio.available(a)) addButton("Action Studio") {
                dialog.dismiss()
                actionStudio.open(a, { current ->
                    live(a, state) && state.dialog?.get() === current &&
                        state.item?.get()?.let { state.menu?.get()?.findItem(MENU_ID) === it } == true
                }, { current ->
                    state.dialog = WeakReference(current)
                    current.show()
                    current.setCanceledOnTouchOutside(false)
                })
            }
            for (entry in candidates.drop(page * AiEditorCatalog.PAGE_SIZE).take(AiEditorCatalog.PAGE_SIZE)) {
                addButton("${entry.field.section} · ${entry.field.key}") {
                    val current = if (a.preferenceScreen === root) currentEntries() else null
                    val verified = current?.any { it.preference === entry.preference && it.screen === entry.screen && it.field == entry.field } == true
                    if (!verified) {
                        rows.removeAllViews()
                        rows.addView(TextView(a).apply { text = "Original field changed or is no longer enabled. Close and reopen the editor." })
                        generation++
                        return@addButton
                    }
                    dialog.dismiss()
                    if (live(a, state)) click.invoke(entry.preference, entry.screen)
                }
            }
            if (page > 0) addButton("Previous page") { page--; render() }
            if (page < lastPage) addButton("Next page") { page++; render() }
        }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { if (stillOpen()) { page = 0; render() } }
        })
        render()
        state.dialog = WeakReference(dialog)
        dialog.show()
        dialog.setCanceledOnTouchOutside(false)
    }
}
