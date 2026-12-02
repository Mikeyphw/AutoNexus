package io.github.mikeyphw.autonexus.autoinput

import android.app.AlertDialog
import android.preference.EditTextPreference
import android.preference.Preference
import android.preference.PreferenceActivity
import android.preference.PreferenceGroup
import android.preference.PreferenceScreen
import android.preference.CheckBoxPreference
import android.preference.SwitchPreference
import android.text.InputFilter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

/** Only the exact, attested Actions v2 editor. Native parser and descriptor metadata remain authoritative. */
@Suppress("DEPRECATION")
internal class AiActionStudio private constructor(
    private val activityType: Class<*>, private val field: Method, private val parser: Method,
    private val parsedType: Class<*>, private val name: Method, private val args: Method,
    private val canonical: Method, private val registry: Method, private val actionType: Class<*>,
    private val identifier: Method, private val minimum: Method, private val change: Method,
    private val targets: Method, private val targetType: Class<*>, private val defaultTarget: Method,
    private val optionLookup: Method
) {
    companion object {
        const val OWNER = "com.joaomgcd.autoinput.activity.ActivityConfigActionv2"
        private const val API = "com.joaomgcd.autoinput.util.extensionsaccessibility."
        fun resolve(loader: ClassLoader): AiActionStudio? = try {
            fun cls(n: String) = Class.forName(n, false, loader).also { check(it.classLoader === loader) }
            fun exact(c: Class<*>, n: String, ret: Class<*>, flags: Int, vararg params: Class<*>) =
                c.getDeclaredMethod(n, *params).also { check(it.returnType === ret && it.modifiers == flags && it.declaringClass === c) }
            val a = cls(OWNER)
            val parsed = cls("com.joaomgcd.common.A")
            val actions = cls(API + "s")
            val common = cls(API + "e0")
            val list = cls(API + "L0")
            val targetList = cls(API + "e1")
            val targetType = cls(API + "f0")
            val dynamic = cls("com.joaomgcd.common.tasker.dynamic.ActivityConfigDynamic")
            check(dynamic.isAssignableFrom(a) && List::class.java.isAssignableFrom(targetList) && common.isAssignableFrom(targetType))
            check(PreferenceActivity::class.java.isAssignableFrom(a) && List::class.java.isAssignableFrom(list) && common.isAssignableFrom(actions))
            val callback = Preference::class.java.getDeclaredMethod("callChangeListener", Any::class.java).apply {
                check(returnType == Boolean::class.javaPrimitiveType && !Modifier.isStatic(modifiers))
                isAccessible = true
            }
            AiActionStudio(a, exact(a, "z", EditTextPreference::class.java, 0x11),
                exact(cls("com.joaomgcd.common.D"), "i", List::class.java, 0x19, String::class.java), parsed,
                exact(parsed, "i", String::class.java, 0x11), exact(parsed, "j", Array<String>::class.java, 0x11),
                exact(parsed, "h", String::class.java, 0x11), exact(cls(API + "r"), "d", list, 0x19), actions,
                exact(common, "a", String::class.java, 0x401), exact(actions, "j", Int::class.javaPrimitiveType!!, 0x401), callback,
                exact(cls(API + "r"), "e", targetList, 0x19), targetType, exact(actions, "b", targetType, 0x401),
                exact(dynamic, "getInputPreference", Preference::class.java, 0x1, String::class.java, Class::class.java))
        } catch (_: Throwable) { null }
    }

    private data class Kind(val name: String, val minimum: Int, val default: String?)
    private data class Registry(val kinds: Map<String, Kind>, val targetNames: Set<String>)
    // This object is never logged, stringified for a diagnostic report, or persisted.
    private class Decoded(val kind: String, val argumentCount: Int, val canonical: String, val arguments: List<String?>) {
        fun same(other: Decoded): Boolean = kind == other.kind && canonical == other.canonical && arguments == other.arguments
    }
    private fun identifierOf(entry: Any): String? = (identifier.invoke(entry) as? String)?.takeIf {
        it.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,63}"))
    }
    private fun kinds(): Registry? {
        val getters = targets.invoke(null) as? List<*> ?: return null
        if (getters.size !in 1..128) return null
        val targetNames = linkedSetOf<String>()
        for (getter in getters) {
            if (getter == null || !targetType.isInstance(getter) || getter.javaClass.classLoader !== activityType.classLoader) return null
            val id = identifierOf(getter) ?: continue
            if (!targetNames.add(id)) return null
        }
        if (targetNames.isEmpty()) return null
        val list = registry.invoke(null) as? List<*> ?: return null
        if (list.size !in 1..256) return null
        val out = linkedMapOf<String, Kind>()
        for (entry in list) {
            if (entry == null || !actionType.isInstance(entry) || entry.javaClass.classLoader !== activityType.classLoader) return null
            val id = identifierOf(entry) ?: continue
            val min = minimum.invoke(entry) as? Int ?: return null
            val getter = defaultTarget.invoke(entry)
            val default = if (getter == null) null else {
                if (!targetType.isInstance(getter) || getter.javaClass.classLoader !== activityType.classLoader) return null
                identifierOf(getter) ?: continue
            }
            if (min !in 0..64 || out.put(id, Kind(id, min, default)) != null) return null
        }
        return Registry(out, targetNames).takeIf { out.isNotEmpty() }
    }
    private fun decode(text: String, registry: Registry): List<Decoded>? {
        if (text.length > AiActionDraft.MAX_TEXT) return null
        // The original model converts depth-zero line feeds to commas. We admit only spans
        // independently confirmed by the native parser, not a replacement action grammar.
        if (AiActionDraft.spans(text) == null) return null
        var depth = 0
        val normalized = buildString(text.length) {
            for (c in text) {
                if (c == '(') depth++
                if (c == ')') depth--
                append(if (c == '\n' && depth == 0) ',' else c)
            }
        }
        val raw = parser.invoke(null, normalized) as? List<*> ?: return null
        if (raw.size > AiActionDraft.MAX_STEPS) return null
        return raw.map { entry ->
            if (entry == null || entry.javaClass !== parsedType) return null
            val kind = name.invoke(entry) as? String ?: return null
            val parameters = (args.invoke(entry) as? Array<*>) ?: return null
            val descriptor = registry.kinds[kind] ?: return null
            if (parameters.size !in descriptor.minimum..64 || parameters.any { it != null && (it !is String || it.length > AiActionDraft.MAX_STEP) }) return null
            if (descriptor.default == null && (parameters.size < 2 || parameters[0] !in registry.targetNames || (parameters[1] as? String).isNullOrBlank())) return null
            val rendered = canonical.invoke(entry) as? String ?: return null
            if (rendered.length > AiActionDraft.MAX_STEP) return null
            Decoded(kind, parameters.size, rendered, parameters.map { it as String? })
        }
    }
    private fun verified(draft: AiActionDraft, registry: Registry): List<Decoded>? {
        val all = decode(draft.proposed(), registry) ?: return null
        val separate = draft.steps.map { decode(it, registry)?.singleOrNull() ?: return null }
        return all.takeIf { it.size == separate.size && it.zip(separate).all { (a, b) -> a.same(b) } }
    }
    private fun nativeField(activity: PreferenceActivity, root: PreferenceScreen): EditTextPreference? {
        if (activity.javaClass !== activityType || activity.preferenceScreen !== root) return null
        val pref = field.invoke(activity) as? EditTextPreference ?: return null
        if (pref.javaClass !== EditTextPreference::class.java || !pref.isEnabled || !pref.isSelectable || pref.key.isNullOrEmpty()) return null
        val seen = IdentityHashMap<Preference, Boolean>()
        var matches = 0
        var sameKey = 0
        fun visit(p: Preference, depth: Int): Boolean {
            if (depth > 16 || seen.size >= 256 || seen.put(p, true) != null) return false
            if (p === pref) matches++
            if (p.key == pref.key) sameKey++
            if (p is PreferenceGroup) {
                if (p.preferenceCount > 256) return false
                for (i in 0 until p.preferenceCount) if (!visit(p.getPreference(i) ?: return false, depth + 1)) return false
            }
            return true
        }
        return pref.takeIf { visit(root, 0) && matches == 1 && sameKey == 1 }
    }

    internal data class Option(val preference: Preference, val screen: PreferenceScreen, val key: String, val section: String, val widget: String)
    private data class OptionSpec(val name: String, val section: String, val boolean: Boolean = false)
    private val options = listOf(
        OptionSpec("checkMs", "Action Studio · Timing"), OptionSpec("preActionDelay", "Action Studio · Timing"),
        OptionSpec("separator", "Action Studio · Output"), OptionSpec("withCoordinates", "Action Studio · Output", true),
        OptionSpec("currentApp", "Action Studio · Conditions"), OptionSpec("textMustBePresent", "Action Studio · Conditions"),
        OptionSpec("notInAutoInput", "Action Studio · Conditions", true), OptionSpec("notInTasker", "Action Studio · Conditions", true),
    )
    /** Native dynamic lookup, exact standard widget, same unique object in the current hierarchy. */
    fun options(activity: PreferenceActivity, root: PreferenceScreen): List<Option> {
        if (!available(activity) || activity.preferenceScreen !== root) return emptyList()
        val seen = IdentityHashMap<Preference, PreferenceScreen>()
        val counts = HashMap<String, Int>()
        fun visit(p: Preference, owner: PreferenceScreen, depth: Int): Boolean {
            if (depth > 16 || seen.size >= 256 || seen.put(p, owner) != null) return false
            p.key?.let { counts[it] = (counts[it] ?: 0) + 1 }
            if (p is PreferenceGroup) {
                if (p.preferenceCount > 256) return false
                for (i in 0 until p.preferenceCount) if (!visit(p.getPreference(i) ?: return false, if (p is PreferenceScreen) p else owner, depth + 1)) return false
            }
            return true
        }
        if (!visit(root, root, 0)) return emptyList()
        return options.mapNotNull { spec ->
            try {
                val type = if (spec.boolean) CheckBoxPreference::class.java else EditTextPreference::class.java
                val pref = optionLookup.invoke(activity, spec.name, type) as? Preference ?: return@mapNotNull null
                val screen = seen[pref] ?: return@mapNotNull null
                val key = pref.key ?: return@mapNotNull null
                val widget = when (pref.javaClass) {
                    EditTextPreference::class.java -> if (!spec.boolean) "EditTextPreference" else return@mapNotNull null
                    CheckBoxPreference::class.java -> if (spec.boolean) "CheckBoxPreference" else return@mapNotNull null
                    SwitchPreference::class.java -> if (spec.boolean) "SwitchPreference" else return@mapNotNull null
                    else -> return@mapNotNull null
                }
                if (key != spec.name.replaceFirstChar { it.uppercaseChar() } || counts[key] != 1 || !pref.isEnabled || !pref.isSelectable) null
                else Option(pref, screen, spec.name, spec.section, widget)
            } catch (_: Throwable) { null }
        }
    }

    fun available(activity: PreferenceActivity): Boolean = activity.javaClass === activityType

    /** Build a user-visible, local-only draft editor. No action execution, capture or background inspection. */
    fun open(activity: PreferenceActivity, owned: (AlertDialog) -> Boolean, show: (AlertDialog) -> Unit) {
        val root = activity.preferenceScreen ?: return
        val original = nativeField(activity, root)
        val originalText = original?.text
        val draft = original?.let { AiActionDraft.open(originalText.orEmpty()) }
        val kinds = try { kinds() } catch (_: Throwable) { null }
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(activity).apply { addView(column) }
        val dialog = AlertDialog.Builder(activity).setTitle("AutoInput · Action Studio")
            .setView(scroll).setPositiveButton("Discard draft / original editor", null).create()
        fun valid(): Boolean = owned(dialog) && dialog.isShowing && original != null &&
            nativeField(activity, root) === original && original.text == originalText
        fun label(text: String) { column.addView(TextView(activity).apply { this.text = text }) }
        var generation = 0
        var selected: Int? = null
        var page = 0
        var pickPage: Int? = null
        var chosenKind: String? = null
        var targetPage: Int? = null
        var input: EditText? = null
        var pending = ""
        var status = ""
        var reviewed = false
        fun button(title: String, version: Int, action: () -> Unit) {
            column.addView(Button(activity).apply {
                text = title; setAllCaps(false)
                setOnClickListener {
                    if (version != generation || !owned(dialog) || !dialog.isShowing) return@setOnClickListener
                    try { if (valid()) action() else { generation++; column.removeAllViews(); label("Original editor changed. Discard and reopen; no draft was applied.") } }
                    catch (_: Throwable) { generation++; column.removeAllViews(); label("Original field or parser unavailable. Return to the original editor and review its current value.") }
                }
            })
        }
        fun checkedUpdate(draft: AiActionDraft, registry: Registry, update: () -> Boolean): Boolean {
            if (!update()) return false
            if ((try { verified(draft, registry) } catch (_: Throwable) { null }) == null) {
                draft.undo()
                status = "Candidate differs from native parser; draft unchanged."
                return false
            }
            return true
        }
        fun render() {
            val version = ++generation
            column.removeAllViews()
            label("Local draft only. No actions are run. Review step order and side effects before applying; then use the original Tasker Save or Cancel. Returning without applying discards this draft.")
            if (draft == null || kinds == null || original == null) { label("Native field, sequence or descriptor registry unavailable. Use the original editor."); return }
            val decoded = try { verified(draft, kinds) } catch (_: Throwable) { null }
            if (decoded == null) { label("Native parser did not confirm every step. Unknown or ambiguous expressions are left unchanged; use the original editor."); return }
            if (status.isNotEmpty()) label(status)
            label("${decoded.size} steps · ${if (draft.dirty) "Unapplied changes" else "Original sequence"}")
            val maxPage = ((decoded.size - 1).coerceAtLeast(0)) / 8
            page = page.coerceIn(0, maxPage)
            for (i in (page * 8) until minOf(decoded.size, page * 8 + 8)) {
                val step = decoded[i]
                val descriptor = kinds.kinds.getValue(step.kind)
                val target = descriptor.default ?: step.arguments.firstOrNull().orEmpty()
                label("${i + 1}. ${step.kind} · ${step.argumentCount} parameters · target mode: $target${if ('%' in draft.steps[i]) " · runtime variables" else ""}")
                button("Edit step ${i + 1}", version) { selected = i; pending = draft.steps[i]; pickPage = null; chosenKind = null; targetPage = null; reviewed = false; render() }
                button("Duplicate step ${i + 1}", version) { if (checkedUpdate(draft, kinds) { draft.duplicate(i) }) { selected = null; pending = "" }; reviewed = false; render() }
                if (i > 0) button("Move step ${i + 1} up", version) { if (checkedUpdate(draft, kinds) { draft.move(i, i - 1) }) { selected = null; pending = "" }; reviewed = false; render() }
                if (i + 1 < decoded.size) button("Move step ${i + 1} down", version) { if (checkedUpdate(draft, kinds) { draft.move(i, i + 1) }) { selected = null; pending = "" }; reviewed = false; render() }
                button("Remove step ${i + 1}", version) { if (checkedUpdate(draft, kinds) { draft.remove(i) }) { selected = null; pending = "" }; reviewed = false; render() }
            }
            if (page > 0) button("Previous steps", version) { pending = input?.text?.toString().orEmpty(); page--; render() }
            if (page < maxPage) button("Next steps", version) { pending = input?.text?.toString().orEmpty(); page++; render() }
            if (draft.canUndo) button("Undo last sequence change", version) { draft.undo(); selected = null; pending = ""; reviewed = false; render() }
            label(if (selected == null) "Add a native step" else "Edit native step ${selected!! + 1}")
            val editor = EditText(activity).apply { hint = "Native action expression"; setSingleLine(false); filters = arrayOf(InputFilter.LengthFilter(AiActionDraft.MAX_STEP)); isSaveEnabled = false; append(pending) }
            input = editor
            column.addView(editor)
            button("Choose native action kind", version) { pending = editor.text.toString(); pickPage = 0; reviewed = false; render() }
            pickPage?.let { p ->
                val options = kinds.kinds.values.sortedBy { it.name }; val last = (options.size - 1) / 8
                for (kind in options.drop(p * 8).take(8)) button("${kind.name} · minimum ${kind.minimum} parameters", version) {
                    pending = "${kind.name}()"; pickPage = null; chosenKind = kind.name; targetPage = if (kind.default == null) 0 else null; reviewed = false; render()
                }
                if (p > 0) button("Previous action kinds", version) { pending = editor.text.toString(); pickPage = p - 1; render() }
                if (p < last) button("Next action kinds", version) { pending = editor.text.toString(); pickPage = p + 1; render() }
            }
            targetPage?.let { p ->
                val selectedKind = chosenKind?.let { kinds.kinds[it] }
                if (selectedKind != null && selectedKind.default == null) {
                    label("Choose an original target mode, then complete its argument in the native expression.")
                    val choices = kinds.targetNames.sorted(); val last = (choices.size - 1) / 8
                    for (target in choices.drop(p * 8).take(8)) button("Target mode: $target", version) {
                        pending = "${selectedKind.name}($target,)"; targetPage = null; reviewed = false; render()
                    }
                    if (p > 0) button("Previous target modes", version) { pending = editor.text.toString(); targetPage = p - 1; render() }
                    if (p < last) button("Next target modes", version) { pending = editor.text.toString(); targetPage = p + 1; render() }
                }
            }
            button(if (selected == null) "Add step to draft" else "Replace step in draft", version) {
                val raw = editor.text.toString(); pending = raw
                val one = try { decode(raw, kinds)?.singleOrNull() } catch (_: Throwable) { null }
                val changed = one != null && if (selected == null) draft.insert(raw) else draft.replace(selected!!, raw)
                if (changed && (try { verified(draft, kinds) } catch (_: Throwable) { null }) == null) { draft.undo(); status = "Candidate differs from native parser; draft unchanged." }
                else if (changed) { selected = null; pending = ""; pickPage = null; chosenKind = null; targetPage = null; status = "Step accepted by native parser." }
                else status = "Enter one reviewed native expression with valid parameters. Unknown forms remain in the original editor."
                reviewed = false; render()
            }
            button("Discard unsubmitted expression", version) { selected = null; pending = ""; pickPage = null; chosenKind = null; targetPage = null; reviewed = false; render() }
            if (draft.dirty && decoded.isNotEmpty()) {
                button("Review draft before applying", version) { reviewed = true; pending = editor.text.toString(); status = "Review: ${decoded.size} steps. Reordering or repeating actions can change device behavior when Tasker runs them. No test was executed."; render() }
                if (reviewed) button("Apply reviewed sequence to original editor", version) {
                    val candidate = draft.proposed()
                    if (editor.text.toString() != pending || pending.isNotBlank() || verified(draft, kinds) == null || !valid()) { status = "Finish or discard the unsubmitted expression and review again."; reviewed = false; render(); return@button }
                    if (change.invoke(original, candidate) != true || !valid()) { status = "Original change listener refused or changed the field. No second write attempted."; reviewed = false; render(); return@button }
                    // Exactly the standard preference's native change callback and setter.
                    original.text = candidate
                    generation++
                    if (nativeField(activity, root) === original && original.text == candidate) dialog.dismiss()
                    else { column.removeAllViews(); label("Original field did not verify the expected value. Review the original editor; no automatic retry or rollback was attempted.") }
                }
            }
        }
        render(); show(dialog)
    }
}
