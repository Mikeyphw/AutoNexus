package io.github.mikeyphw.autonexus.autonotification

import android.app.AlertDialog
import android.os.Build
import android.content.Intent
import android.preference.CheckBoxPreference
import android.preference.EditTextPreference
import android.preference.ListPreference
import android.preference.MultiSelectListPreference
import android.preference.Preference
import android.preference.PreferenceActivity
import android.preference.PreferenceGroup
import android.preference.PreferenceManager
import android.preference.RingtonePreference
import android.preference.PreferenceScreen
import android.text.Editable
import android.text.Html
import android.text.TextWatcher
import android.text.Spannable
import android.text.style.ForegroundColorSpan
import android.graphics.Color
import android.text.InputFilter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.view.View
import android.view.ContextThemeWrapper
import android.content.res.Configuration
import java.lang.reflect.Method
import java.util.IdentityHashMap
import org.json.JSONObject
import android.app.NotificationManager
import android.content.ComponentName
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityManager

/** In-process UI; no new Tasker bundle or sidecar. Native preference dialogs retain all target callbacks. */
@Suppress("DEPRECATION")
internal object AnEnhancedEditor {
    private data class Entry(val preference: Preference, val screen: PreferenceScreen, val path: String) {
        val key get() = preference.key.orEmpty()
        val label get() = preference.title?.toString()?.take(160)?.ifBlank { key } ?: key
    }
    private fun entries(root: PreferenceScreen): List<Entry>? {
        val result = ArrayList<Entry>()
        val seen = IdentityHashMap<Preference, Boolean>()
        fun visit(group: PreferenceGroup, screen: PreferenceScreen, path: String, depth: Int): Boolean {
            if (depth > 20 || group.preferenceCount > AnEditorModel.MAX_FIELDS || seen.put(group, true) != null) return false
            for (i in 0 until group.preferenceCount) {
                val pref = group.getPreference(i) ?: return false
                if (pref is PreferenceGroup) {
                    val nextPath = (path + " / " + (pref.title?.toString() ?: pref.key.orEmpty()).take(160)).take(1024)
                    // A clickable nested PreferenceScreen may have native help/side effects; keep an original entry too.
                    if (pref is PreferenceScreen) result += Entry(pref, screen, path)
                    if (!visit(pref, if (pref is PreferenceScreen) pref else screen, nextPath, depth + 1)) return false
                } else {
                    if (seen.put(pref, true) != null) return false
                    result += Entry(pref, screen, path)
                }
                if (result.size > AnEditorModel.MAX_FIELDS) return false
            }
            return true
        }
        return result.takeIf { visit(root, root, "", 0) }
    }
    private fun value(pref: Preference): String? = when (pref) {
        is EditTextPreference -> pref.text
        is CheckBoxPreference -> pref.isChecked.toString()
        is ListPreference -> pref.entry?.toString() ?: pref.value
        is MultiSelectListPreference -> "${pref.values?.size ?: 0} selected"
        else -> null
    }
    private fun px(a: PreferenceActivity, dp: Int) = (dp * a.resources.displayMetrics.density + .5f).toInt()
    // Only injected views use this Material dialog theme. Original native controls keep their own theme.
    private fun editorTheme(a: PreferenceActivity): Int =
        if ((a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES)
            android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
    private fun themed(a: PreferenceActivity) = ContextThemeWrapper(a, editorTheme(a))
    private fun builder(a: PreferenceActivity) = AlertDialog.Builder(a, editorTheme(a))
    private fun column(a: PreferenceActivity) = LinearLayout(themed(a)).apply { orientation = LinearLayout.VERTICAL; setPadding(px(a, 16), px(a, 8), px(a, 16), px(a, 12)) }
    private fun text(a: PreferenceActivity, container: LinearLayout, body: CharSequence, large: Boolean = false): TextView =
        TextView(themed(a)).apply { this.text = body; textSize = if (large) 19f else 15f; if (large && Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true; setPadding(0, px(a, 6), 0, px(a, 6)); container.addView(this) }
    private fun button(a: PreferenceActivity, container: LinearLayout, label: String, action: () -> Unit): Button =
        Button(themed(a)).apply { text = label; setAllCaps(false); minimumHeight = px(a, 48); setOnClickListener { try { action() } catch (_: Throwable) { message(a, "Original editor remains available. Enhanced operation unavailable.") } }; container.addView(this) }
    private fun labelInput(label: TextView, input: EditText) {
        input.id = View.generateViewId()
        label.labelFor = input.id
    }
    private fun message(a: PreferenceActivity, body: String) {
        if (!a.isFinishing && !a.isDestroyed) builder(a).setMessage(body).setPositiveButton("OK", null).show()
    }
    /** Back keeps in-memory drafts; only explicit discard callbacks remove them. Outside touch is disabled. */
    private fun preserveOnBack(dialog: AlertDialog, refreshed: () -> Unit = {}) {
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener { refreshed() }
    }
    private fun scroll(a: PreferenceActivity, content: LinearLayout) = ScrollView(themed(a)).apply { isFillViewport = true; addView(content) }
    private fun watcher(change: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) { change() }
    }
    private fun originalClick(method: Method, activity: PreferenceActivity, entry: Entry, draft: String? = null) {
        // Use the original Preference.performClick: it runs original onClick, change listeners, dialogs and hierarchy callbacks.
        if (activity.isFinishing || activity.isDestroyed) return
        val live = entries(activity.preferenceScreen ?: return) ?: return
        if (live.none { it.preference === entry.preference && it.screen === entry.screen } || !entry.preference.isEnabled || !entry.preference.isSelectable) {
            message(activity, "The original field changed or is disabled. Reopen the enhanced editor."); return
        }
        val transaction = AnDraftLifecycle.existing(activity)?.nativeTransaction()
        if (transaction != null && (!AnDraftLifecycle.isResumed(activity) || !transaction.begin(entry.key, nativeTransactionSnapshot(activity)))) {
            message(activity,"Native transaction ownership unavailable for this control. Review the pending field or restore the original transaction; no native click was dispatched.")
            return
        }
        // Native specialized controls and original-dialog entry can change the effective result
        // without staging text. Retire any deferred result before dispatch, even on cancellation.
        AnDraftLifecycle.invalidateNativeResult(activity)
        method.invoke(entry.preference, entry.screen)
        if (draft != null) {
            val preference = entry.preference as? EditTextPreference ?: return
            // Fill the live original dialog, never set a stored preference. The user must press its native OK.
            val originalDialog = preference.dialog
            if (originalDialog?.isShowing == true && preference.editText.isShown) preference.editText.setText(draft)
            else message(activity, "The original field did not open a text dialog; draft was not applied.")
        }
    }
    private fun currentText(activity: PreferenceActivity): Map<String, String?> {
        val root = activity.preferenceScreen ?: return emptyMap()
        return (entries(root) ?: return emptyMap()).filter { it.key.isNotBlank() }
            .groupBy { it.key }.mapNotNull { (key, candidates) ->
                val pref = candidates.singleOrNull()?.preference as? EditTextPreference ?: return@mapNotNull null
                key to pref.text
            }.toMap()
    }
    private fun warnLost(activity: PreferenceActivity) {
        val recovering=AnDraftLifecycle.recoveryInProgress(activity)
        builder(activity).setTitle(if(recovering) "Encrypted draft recovery in progress" else "Unconfirmed drafts unavailable")
            .setMessage(if(recovering) "The opted-in encrypted draft is being authenticated. Native Save remains blocked; close this warning and reopen Enhanced editor to check recovery. Acknowledge only to abandon recovery." else "An earlier enhanced draft no longer exists in memory, or encrypted recovery was unavailable, invalid or expired. No values were restored. Original saved settings remain authoritative. Review the original editor before saving.")
            .setNegativeButton("Keep warning", null)
            .setPositiveButton("Acknowledge lost drafts") { _, _ -> AnDraftLifecycle.acknowledgeLoss(activity) }.show()
    }
    /** A native Save must never silently discard a staged change. No original result is constructed here. */
    fun guardSave(activity: PreferenceActivity): Boolean {
        if (AnDraftLifecycle.isNativeEditorRetired(activity)) return true
        if (AnDraftLifecycle.lostDraft(activity)) {
            try { warnLost(activity) } catch (_: Exception) { /* Known lost draft: native Save must remain guarded. */ }
            return true
        }
        val drafts = AnDraftLifecycle.existing(activity) ?: return false
        if (AnDraftLifecycle.recoveryReviewRequired(activity)) {
            try { builder(activity).setTitle("Recovered draft requires review")
                .setMessage("An encrypted draft was restored, not applied. Review the original values and staged fields before returning to original Save.")
                .setNegativeButton("Close",null).setPositiveButton("Review recovered draft") { _,_ -> open(activity) }.show() } catch (_: Exception) { }
            return true
        }
        drafts.nativeTransaction()?.let { transaction ->
            if (!transaction.readySave(nativeTransactionSnapshot(activity))) {
                message(activity,"Native transaction is pending, restoring, or no longer matches the reviewed values. Reopen Enhanced editor and review native transaction before Save.")
                return true
            }
        }
        if (!drafts.hasChanges()) {
            val plan = drafts.confirmedPlan() ?: return false
            if (plan.ready(currentText(activity)) && storedLinkedText(activity, plan)?.let(plan::ready) == true) return false
            message(activity, "A previously confirmed field or dependency changed. Review the transaction before Save; no Tasker result was returned.")
            return true
        }
        try {
            val current = currentText(activity)
            drafts.reconcile(current)
            if (!drafts.hasChanges()) return false
            if (linkedReady(activity, drafts, current)) return false
            if (drafts.linkedReadyForNativeSave(current)) {
                message(activity, "The displayed original values and the native serializer storage disagree. Reopen and confirm the original fields before Save. No configuration was returned.")
                return true
            }
            builder(activity).setTitle("Unconfirmed enhanced drafts")
                .setMessage("Original Save has not run. Review and confirm the drafts, or discard them and press the original Save again.")
                .setNegativeButton("Continue editing", null)
                .setNeutralButton("Review drafts") { _, _ -> open(activity) }
                .setPositiveButton("Discard unconfirmed drafts") { _, _ ->
                    if (!discardDrafts(activity, drafts, currentText(activity))) message(activity, "A linked change has already been confirmed in the original editor. Complete the linked plan or restore the original fields before discarding it.")
                }.show()
        } catch (_: Exception) { /* A broken hierarchy or dialog must not authorize silent draft loss. */ }
        return true
    }
    // Exact APK serializer $10 reads these six types via common.L's default SharedPreferences
    // helpers, not the preference widget values. No getAll(), arbitrary key scan or writes.
    private fun storedLinkedText(activity: PreferenceActivity, plan: AnDraftSession.LinkedPlan): Map<String, String?>? = try {
        val inventory = entries(activity.preferenceScreen ?: error("missing hierarchy")) ?: error("invalid hierarchy")
        val keys = plan.changes.map { it.key } + plan.witnesses.keys
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        keys.associateWith { key ->
            val pref = inventory.singleOrNull { it.key == key }?.preference ?: error("missing or ambiguous field")
            check(pref.javaClass == EditTextPreference::class.java)
            prefs.getString(key, null)
        }
    } catch (_: Exception) { null }
    private fun linkedReady(activity: PreferenceActivity, drafts: AnDraftSession, current: Map<String, String?>): Boolean {
        val plan = drafts.transactionPlan() ?: return false
        return drafts.linkedReadyForNativeSave(current) && plan.ready(current) && storedLinkedText(activity, plan)?.let(plan::ready) == true
    }
    private fun linkedRestored(activity: PreferenceActivity, drafts: AnDraftSession, current: Map<String, String?>): Boolean {
        val plan = drafts.linkedPlan() ?: return true
        return plan.unchanged(current) && storedLinkedText(activity, plan)?.let(plan::unchanged) == true
    }
    private fun discardDrafts(activity: PreferenceActivity, drafts: AnDraftSession, current: Map<String, String?>): Boolean {
        if (!linkedRestored(activity, drafts, current) || !drafts.clear(current)) return false
        AnDraftLifecycle.invalidateNativeResult(activity)
        return true
    }
    private fun nativeControlsAllowed(activity: PreferenceActivity, drafts: AnDraftSession, current: Map<String, String?>): Boolean {
        drafts.reconcile(current)
        return !drafts.hasChanges() || linkedReady(activity, drafts, current)
    }
    /** Observe only the six exact native serializer control classes; absence is distinct
     * from a present empty value, false or empty set. Opaque native picker widgets are
     * storage-only. No extra settings are read or written by this transaction. */
    internal fun nativeTransactionSnapshot(activity: PreferenceActivity): Map<String, AnNativeTransaction.Field>? = try {
        val inventory = entries(activity.preferenceScreen ?: error("missing native hierarchy")) ?: error("invalid hierarchy")
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val result = linkedMapOf<String, AnNativeTransaction.Field>()
        fun string(value: String?) = value?.let { AnNativeTransaction.Value.Text(it) } ?: AnNativeTransaction.Value.Absent
        for (entry in inventory) {
            val p = entry.preference
            val kind = when (serializedType(p)) {
                SerializedType.STRING -> AnNativeTransaction.Kind.STRING
                SerializedType.BOOLEAN -> AnNativeTransaction.Kind.BOOLEAN
                SerializedType.SET -> AnNativeTransaction.Kind.SET
                null -> continue
            }
            check(inventory.count { it.key == entry.key } == 1 && entry.key.isNotBlank())
            val stored = if (!prefs.contains(entry.key)) AnNativeTransaction.Value.Absent else when(kind) {
                AnNativeTransaction.Kind.STRING -> AnNativeTransaction.Value.Text(requireNotNull(prefs.getString(entry.key,null)))
                AnNativeTransaction.Kind.BOOLEAN -> AnNativeTransaction.Value.Flag(prefs.getBoolean(entry.key,false))
                AnNativeTransaction.Kind.SET -> AnNativeTransaction.Value.Items(requireNotNull(prefs.getStringSet(entry.key,emptySet())).toSet())
            }
            val widget = when(p.javaClass) {
                EditTextPreference::class.java -> string((p as EditTextPreference).text)
                ListPreference::class.java -> string((p as ListPreference).value)
                CheckBoxPreference::class.java -> AnNativeTransaction.Value.Flag((p as CheckBoxPreference).isChecked)
                MultiSelectListPreference::class.java -> AnNativeTransaction.Value.Items(requireNotNull((p as MultiSelectListPreference).values).toSet())
                else -> null
            }
            result[entry.key] = AnNativeTransaction.Field(kind,stored,widget)
        }
        result.takeIf { AnNativeTransaction.valid(it) }
    } catch (_: Exception) { null }
    fun guardNativeCancel(activity: PreferenceActivity): Boolean {
        val transaction = AnDraftLifecycle.existing(activity)?.nativeTransaction() ?: return false
        if (AnDraftLifecycle.recoveryReviewRequired(activity)) {
            try { message(activity, "Recovered native transaction requires review before cancellation.") } catch (_: Exception) { }
            return true
        }
        if (transaction.readyDiscard(nativeTransactionSnapshot(activity))) return false
        try { message(activity,"Native Cancel does not roll back stored values. Restore the reviewed native transaction first, or explicitly leave without rollback in Enhanced editor.") } catch (_: Exception) { }
        return true
    }
    /** Compare native widget and exact serializer input values before/after serialization and at
     * result handoff. Bounded length-framed UTF-16 preserves even unpaired code units. No preference
     * values, digest, native result contents or unrelated default-preference keys are exported. */
    fun nativeSaveFingerprint(activity: PreferenceActivity): String? {
        val inventory = entries(activity.preferenceScreen ?: return null) ?: return null
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val valueKeys = HashSet<String>()
        var total = 0L
        fun add(value: String?): Boolean {
            if (value != null && value.length > AnEditorModel.MAX_TEXT) return false
            total += (value?.length ?: 0) * 2L + 4L
            if (total > 1_048_576) return false
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(value?.length ?: -1).array())
            if (value != null) for (c in value) {
                digest.update((c.code ushr 8).toByte()); digest.update(c.code.toByte())
            }
            return true
        }
        fun addSet(values: Set<String>?): Boolean {
            if (values == null || values.size > 256 || !add(values.size.toString())) return false
            return values.sorted().all(::add)
        }
        for (entry in inventory) {
            val p = entry.preference
            if (!add(entry.key) || !add(p.javaClass.name)) return null
            // Original doForPref uses exact class equality, not instanceof.
            val kind = when (p.javaClass) {
                EditTextPreference::class.java, ListPreference::class.java, RingtonePreference::class.java -> "string"
                CheckBoxPreference::class.java -> "boolean"
                MultiSelectListPreference::class.java -> "set"
                else -> if (p.javaClass.name == "com.joaomgcd.systemicons.SystemIconPreference") "string" else continue
            }
            if (entry.key.isBlank() || !valueKeys.add(entry.key) || !add(kind) || !add(prefs.contains(entry.key).toString())) return null
            when (p.javaClass) {
                EditTextPreference::class.java -> if (!add((p as EditTextPreference).text)) return null
                ListPreference::class.java -> if (!add((p as ListPreference).value)) return null
                CheckBoxPreference::class.java -> if (!add((p as CheckBoxPreference).isChecked.toString())) return null
                MultiSelectListPreference::class.java -> if (!addSet((p as MultiSelectListPreference).values)) return null
            }
            when (kind) {
                "string" -> if (!add(prefs.getString(entry.key, null))) return null
                "boolean" -> if (!add(prefs.getBoolean(entry.key, false).toString())) return null
                "set" -> if (!addSet(prefs.getStringSet(entry.key, emptySet()))) return null
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    private enum class SerializedType { STRING, BOOLEAN, SET }
    private fun serializedType(p: Preference): SerializedType? = when (p.javaClass) {
        EditTextPreference::class.java, ListPreference::class.java, RingtonePreference::class.java -> SerializedType.STRING
        CheckBoxPreference::class.java -> SerializedType.BOOLEAN
        MultiSelectListPreference::class.java -> SerializedType.SET
        else -> if (p.javaClass.name == "com.joaomgcd.systemicons.SystemIconPreference") SerializedType.STRING else null
    }
    fun isSerializedType(p: Preference): Boolean = serializedType(p) != null

    /** The exact native dispatch roster (not all visible preferences) is authoritative. Validate
     * each observed field against the original storage and typed output. Ordered array bytes
     * participate in the handoff witness even though the original input is an unordered Set.
     * Only a bounded digest is retained, and no unknown bundle keys or metadata are read. */
    fun nativeOutputFingerprint(activity: PreferenceActivity, result: Any?): String? = try {
        val roster = AnDraftLifecycle.nativeOutputFields(activity, result) ?: error("unobserved serializer roster")
        val inventory = entries(activity.preferenceScreen ?: error("missing hierarchy")) ?: error("invalid hierarchy")
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val bundle = (result as? Intent)?.getBundleExtra("com.twofortyfouram.locale.intent.extra.BUNDLE") ?: error("missing result bundle")
        val draft = AnDraftLifecycle.existing(activity)
        val linked = draft?.linkedPlan()
        draft?.nativeTransaction()?.let { transaction ->
            check(transaction.readySave(nativeTransactionSnapshot(activity)) && transaction.changedKeys().all(roster::containsKey))
        }
        check(linked == null || (linked.changes.map { it.key } + linked.witnesses.keys).all(roster::containsKey))
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        var size = 0L
        fun add(value: String?) {
            check(value == null || value.length <= AnEditorModel.MAX_TEXT)
            size += (value?.length ?: 0) * 2L + 4L
            check(size <= 1_048_576)
            digest.update(java.nio.ByteBuffer.allocate(4).putInt(value?.length ?: -1).array())
            if (value != null) for (c in value) { digest.update((c.code ushr 8).toByte()); digest.update(c.code.toByte()) }
        }
        for ((key, identity) in roster.toSortedMap()) {
            val pref = inventory.singleOrNull { it.key == key }?.preference ?: error("ambiguous or missing field")
            check(identity.get() === pref)
            val kind = serializedType(pref) ?: error("unsupported field")
            check(bundle.containsKey(key))
            val actual = bundle.get(key)
            add(key); add(kind.name)
            when (kind) {
                SerializedType.STRING -> {
                    val expected = prefs.getString(key, null)
                    check((actual == null || actual is String) && actual == expected)
                    add(expected)
                }
                SerializedType.BOOLEAN -> {
                    check(actual is Boolean && actual == prefs.getBoolean(key, false))
                    add(actual.toString())
                }
                SerializedType.SET -> {
                    val expected = prefs.getStringSet(key, emptySet()) ?: error("missing set")
                    check(actual is Array<*> && actual.javaClass == Array<String>::class.java && actual.size <= 256 && expected.size <= 256)
                    val values = actual.map { it as? String ?: error("invalid array item") }
                    check(values.size == expected.size && values.toSet() == expected)
                    add(values.size.toString()); values.forEach(::add)
                }
            }
        }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    } catch (_: Exception) { null }

    /** Read only the exact linked text keys in the original Locale plugin bundle. Never invoke
     * the native lazy bundle creator, inspect unrelated output keys, or rewrite the result. */
    fun nativeResultMatchesPlan(activity: PreferenceActivity, result: Any?): Boolean {
        val drafts = AnDraftLifecycle.existing(activity) ?: return true
        if (!drafts.transactionConsistent() || drafts.nativeTransaction()?.readySave(nativeTransactionSnapshot(activity)) == false) return false
        val plan = drafts.transactionPlan() ?: return true
        return try {
            val bundle = (result as? Intent)?.getBundleExtra("com.twofortyfouram.locale.intent.extra.BUNDLE") ?: return false
            val expected = plan.changes.associate { it.key to it.draft } + plan.witnesses
            if (expected.size > AnEditorModel.MAX_FIELDS) return false
            expected.all { (key, value) ->
                if (!bundle.containsKey(key)) false else {
                    val actual = bundle.get(key)
                    (actual == null || actual is String) && value == actual
                }
            }
        } catch (_: Exception) { false }
    }
    /** Guard the final native result, including a permission or warning callback deferred after Save.
     * Result identity, current input fingerprint and linked output fields must all agree. */
    fun guardNativeResult(activity: PreferenceActivity, result: Any?): Boolean {
        if (guardSave(activity)) {
            if (AnDraftLifecycle.needsResultFence(activity)) AnDraftLifecycle.invalidateNativeResult(activity)
            return true
        }
        if (!AnDraftLifecycle.needsResultFence(activity)) return false
        if (!AnDraftLifecycle.resultAllowed(activity, result, nativeSaveFingerprint(activity), nativeOutputFingerprint(activity, result)) || !nativeResultMatchesPlan(activity, result)) {
            AnDraftLifecycle.rejectNativeResult(activity, result)
            message(activity, "An earlier original Save result is no longer current. Review the editor and press original Save again. No Tasker result was returned.")
            return true
        }
        // Final handoff is single-use. A retry requires a fresh original Save, not an old callback.
        AnDraftLifecycle.invalidateNativeResult(activity)
        return false
    }
    fun open(activity: PreferenceActivity, health: AnHealth = AnFullHooks.health) {
        val family = AnEditorModel.family(activity.javaClass.name) ?: return
        if (AnDraftLifecycle.lostDraft(activity)) return warnLost(activity)
        val root = activity.preferenceScreen ?: return
        val inventory = entries(root) ?: return message(activity, "Preference hierarchy not supported; use original editor.")
        // Resolve native click API before displaying the enhanced UI; no mutation through guessed APIs.
        val click = try { Preference::class.java.getDeclaredMethod("performClick", PreferenceScreen::class.java).apply { isAccessible = true } }
            catch (_: Throwable) { return message(activity, "Native preference click API unavailable; use original editor.") }
        val cancel = try {
            val base = Class.forName("com.joaomgcd.common.tasker.PreferenceActivitySingle", false, activity.javaClass.classLoader)
            base.getDeclaredMethod("cancelAndFinish").also {
                check(base.isInstance(activity) && it.returnType == Void.TYPE && !java.lang.reflect.Modifier.isStatic(it.modifiers))
                it.isAccessible = true
            }
        } catch (_: Exception) { null }
        val drafts = AnDraftLifecycle.session(activity) ?: return message(activity, "Draft session unavailable; use original editor.")
        fun liveText() = currentText(activity)
        drafts.reconcile(liveText())
        val content = column(activity)
        text(activity, content, "$family · Enhanced editor", true)
        text(activity, content, "Stage multiple text drafts without changing original fields. Review and confirm each in its native dialog, then use original Save. Starting confirmation locks a multi-field group until every field is confirmed or its original value restored. Staged drafts survive rotation in this process. Optional encrypted process-restart recovery is off by default. Detached drafts expire after 30 minutes; active drafts do not expire. No action is executed here.")
        if (AnDraftLifecycle.recoveryReviewRequired(activity)) {
            text(activity,content,"Encrypted draft recovered. Original native values may have changed; nothing has been written. Review all staged or unfinished values before native Save.",true)
            button(activity,content,"Acknowledge recovered draft review") {
                builder(activity).setMessage("Keep the recovered draft for native review? This does not apply any values or bypass the draft Save guard.")
                    .setNegativeButton("Continue review",null).setPositiveButton("Keep recovered draft") { _,_ -> AnDraftLifecycle.acknowledgeRecoveryReview(activity) }.show()
            }
        }
        val recoveryStatus=text(activity,content,"Process restart recovery · ${AnDraftLifecycle.recoveryStatus(activity).name.lowercase(java.util.Locale.ROOT).replace('_',' ')}")
        button(activity,content,"Refresh recovery status") { recoveryStatus.text="Process restart recovery · ${AnDraftLifecycle.recoveryStatus(activity).name.lowercase(java.util.Locale.ROOT).replace('_',' ')}" }
        button(activity,content,"Enable encrypted draft recovery") {
            builder(activity).setTitle("Opt in to encrypted draft recovery?")
                .setMessage("Android saved instance state may contain up to 48 KiB of your staged configuration encrypted with a key bound to this app on this device. No raw values are saved, exported or logged. Recovery is limited to 30 minutes after Android saves state; force-stop, missing state or unavailable keys may still lose drafts. You can disable recovery to retire its key.")
                .setNegativeButton("Keep memory only",null).setPositiveButton("Enable") { _,_ ->
                    if(AnDraftLifecycle.enableRecovery(activity)) recoveryStatus.text="Preparing device-bound draft key · refresh status"
                    else message(activity,"Recovery key setup unavailable or already enabled. No raw draft was persisted.")
                }.show()
        }
        button(activity,content,"Disable encrypted draft recovery") {
            builder(activity).setMessage("Stop saving encrypted draft contents and retire this draft's recovery key? Current in-memory edits remain. Key removal is verified asynchronously; earlier Android saved state expires after 30 minutes even if key removal is unavailable.")
                .setNegativeButton("Keep recovery",null).setPositiveButton("Disable") { _,_ ->
                    if(AnDraftLifecycle.disableRecovery(activity)) recoveryStatus.text="Recovery disabled · key retirement pending; refresh status"
                    else recoveryStatus.text="Recovery status · ${AnDraftLifecycle.recoveryStatus(activity).name}"
                }.show()
        }
        val searchLabel = text(activity, content, "Search original fields")
        val search = EditText(themed(activity)).apply { hint = "Search title, key or section"; setSingleLine(true); filters = arrayOf(InputFilter.LengthFilter(128)); content.addView(this) }
        labelInput(searchLabel, search)
        var selectedSection: String? = drafts.navigation().first?.takeIf { section -> inventory.any { AnEditorModel.section(family, it.key) == section } }
        val sectionControl = text(activity, content, "Original fields · ${selectedSection ?: "all sections"}")
        val draftStatus = text(activity, content, "")
        val sectionPicker = button(activity, content, "Browse original sections") {}
        val list = column(activity).apply { setPadding(0, 0, 0, 0); content.addView(this) }
        var page = drafts.navigation().second
        lateinit var dialog: AlertDialog
        fun native(entry: Entry, draft: String? = null) {
            dialog.dismiss()
            originalClick(click, activity, entry, draft)
        }
        button(activity, content, "Native transaction ownership / review") {
            if (!liveDraftOwner(activity, drafts) || !AnDraftLifecycle.isResumed(activity) || !dialog.isShowing)
                return@button message(activity, "Original editor changed. Reopen the enhanced editor.")
            val active = drafts.nativeTransaction()
            if (active == null) {
                builder(activity).setTitle("Review all typed native preferences?")
                    .setMessage("Capture the current typed native settings and track one original control at a time. Confirm each change in the review. Original Save will be guarded until the full reviewed state agrees. Restoration uses native dialogs; shared scratch storage has no exclusive transaction or compare-and-swap. Start before changing fields. No configuration will be written here.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Start transaction") { _,_ ->
                        if (!liveDraftOwner(activity, drafts) || !AnDraftLifecycle.isResumed(activity) || !dialog.isShowing)
                            return@setPositiveButton message(activity, "Original editor changed. Nothing was started.")
                        val snapshot=nativeTransactionSnapshot(activity)
                        if(snapshot==null || !drafts.startNativeTransaction(snapshot)) message(activity,"Complete existing drafts or resolve unavailable/ambiguous native fields first.")
                        else { AnDraftLifecycle.invalidateNativeResult(activity); dialog.dismiss(); open(activity,health) }
                    }.show()
            } else {
                val panel=column(activity)
                val current=nativeTransactionSnapshot(activity)
                val pending=active.pendingKey()
                text(activity,panel,"${active.changedKeys().size} reviewed changes · ${if(active.restoring()) "Restoring" else if(active.readySave(current)) "Ready for original Save" else "Review required"}",true)
                text(activity,panel,"Original native dialogs remain the sole writers. Unset differs from empty, false and an empty set. External or unsupported changes are not automatically adopted or overwritten.")
                lateinit var review: AlertDialog
                fun reviewOwner() = liveDraftOwner(activity, drafts) && AnDraftLifecycle.isResumed(activity) &&
                    drafts.nativeTransaction() === active && review.isShowing && dialog.isShowing
                fun reopen() { review.dismiss(); dialog.dismiss(); open(activity,health) }
                if(pending!=null) {
                    text(activity,panel,"Pending native control: ${inventory.singleOrNull { it.key==pending }?.label ?: "unavailable"}")
                    button(activity,panel,"Confirm reviewed native change") reviewAction@ {
                        if (!reviewOwner()) return@reviewAction message(activity, "Transaction review expired. Reopen the editor.")
                        if(active.confirm(nativeTransactionSnapshot(activity))) { AnDraftLifecycle.invalidateNativeResult(activity); reopen() }
                        else message(activity,"Other fields changed, the native value is unavailable, or restoration did not reproduce its original value. No change adopted.")
                    }
                }
                if(!active.restoring() && pending==null) button(activity,panel,"Begin original-value restoration") reviewAction@ {
                    if (!reviewOwner()) return@reviewAction message(activity, "Transaction review expired. Reopen the editor.")
                    if(active.beginRestore(nativeTransactionSnapshot(activity))) { AnDraftLifecycle.invalidateNativeResult(activity); reopen() }
                    else message(activity,"Current native values differ from the reviewed transaction. Restore them manually before continuing; no overwrite attempted.")
                }
                if(active.restoring()) for(key in active.changedKeys()) {
                    val entry=inventory.singleOrNull { it.key==key } ?: continue
                    val original=active.original(key) ?: continue
                    val label=when(val stored=original.stored) {
                        AnNativeTransaction.Value.Absent -> "(unset)"
                        is AnNativeTransaction.Value.Text -> stored.text.take(160)
                        is AnNativeTransaction.Value.Flag -> stored.value.toString()
                        is AnNativeTransaction.Value.Items -> stored.values.joinToString(", ").take(160)
                    }
                    text(activity,panel,"${entry.label} · original: $label")
                    button(activity,panel,"Restore ${entry.label} in native control") reviewAction@ {
                        if (!reviewOwner()) return@reviewAction message(activity, "Transaction review expired. Reopen the editor.")
                        review.dismiss(); native(entry,(original.stored as? AnNativeTransaction.Value.Text)?.text.takeIf { entry.preference.javaClass==EditTextPreference::class.java })
                    }
                }
                button(activity,panel,"Verify all original values restored") reviewAction@ {
                    if (!reviewOwner()) return@reviewAction message(activity, "Transaction review expired. Reopen the editor.")
                    if(active.confirmRestored(nativeTransactionSnapshot(activity))) { AnDraftLifecycle.invalidateNativeResult(activity); reopen() }
                    else message(activity,"The complete typed baseline is not restored. No storage was modified.")
                }
                if(active.readyDiscard(current)) button(activity,panel,"Finish verified native restoration") reviewAction@ {
                    if (!reviewOwner()) return@reviewAction message(activity, "Transaction review expired. Reopen the editor.")
                    if(active.readyDiscard(nativeTransactionSnapshot(activity))) { drafts.clearNativeTransaction(); AnDraftLifecycle.invalidateNativeResult(activity); reopen() }
                    else message(activity,"Original values changed again.")
                }
                button(activity,panel,"Leave transaction without rollback") reviewAction@ {
                    if (!reviewOwner()) return@reviewAction message(activity, "Transaction review expired. Reopen the editor.")
                    builder(activity).setTitle("Leave without restoration?").setMessage("Native changes may remain in shared scratch storage. This is NOT Discard or rollback. You can review original values manually. No values are changed by this operation.")
                        .setNegativeButton("Keep review",null).setPositiveButton("Leave without rollback") { _,_ ->
                            if (reviewOwner()) { drafts.clearNativeTransaction(); AnDraftLifecycle.invalidateNativeResult(activity); reopen() }
                            else message(activity, "Transaction review expired. Nothing was abandoned.")
                        }.show()
                }
                review=builder(activity).setTitle("Native transaction review").setView(scroll(activity,panel)).setPositiveButton("Close",null).create(); review.show()
            }
        }
        var renderLater: (() -> Unit)? = null
        fun stage(entry: Entry, raw: String): Boolean {
            val current = liveText()
            if (!current.containsKey(entry.key) || !entry.preference.isEnabled || !entry.preference.isSelectable || entries(activity.preferenceScreen ?: return false)?.singleOrNull { it.key == entry.key }?.preference !== entry.preference) return false
            return drafts.stage(entry.key, current[entry.key], raw)
        }
        fun openField(entry: Entry) {
            val pref = entry.preference
            if (activity.isFinishing || activity.isDestroyed || !pref.isEnabled || !pref.isSelectable ||
                entries(activity.preferenceScreen ?: return)?.none { it.preference === pref && it.screen === entry.screen && it.key == entry.key } != false)
                return message(activity, "Original control changed or is unavailable. Reopen the editor.")
            if (drafts.form() != null || drafts.importDraft() != null) return message(activity, "Continue or discard the unfinished form or import first.")
            if (entry.key.isNotBlank() && inventory.count { it.key == entry.key } == 1) drafts.visitField(entry.key)

            if (drafts.nativeTransaction() != null) { native(entry); return }
            if (pref is EditTextPreference && liveText().containsKey(entry.key) && value(pref).orEmpty().length <= AnEditorModel.MAX_TEXT) {
                val saved = drafts.snapshot().singleOrNull { it.key == entry.key }
                if (saved != null && drafts.state(saved, liveText()) != AnDraftSession.State.PENDING) {
                    message(activity, "Original changed. Review or discard the stale draft before editing.")
                } else fieldDraft(activity, entry, family, drafts, saved?.draft) { raw ->
                    if (stage(entry, raw)) { renderLater?.invoke(); true } else false
                }
            } else if (!nativeControlsAllowed(activity, drafts, liveText()) && pref !is EditTextPreference) message(activity, "Resolve outstanding drafts before opening an original non-text control.")
            else native(entry)
        }
        fun field(entry: Entry) {
            val pref = entry.preference
            val label = entry.label.ifBlank { "Original control" }
            val b = button(activity, list, label + (if (entry.path.isNotBlank()) " · ${entry.path.trimStart(' ', '/')}" else "")) { openField(entry) }
            b.isEnabled = pref.isEnabled && pref.isSelectable
            val raw = value(pref)
            if (raw != null) text(activity, list, raw.take(160) + if (raw.length > 160) "…" else "")
            drafts.snapshot().singleOrNull { it.key == entry.key }?.let { text(activity, list, "Draft: ${it.draft.take(160)}") }
        }
        fun render() {
            list.removeAllViews()
            drafts.reconcile(liveText())
            val pending = drafts.snapshot().size
            draftStatus.text = when {
                drafts.restoringBaseline() -> if ((drafts.restorationComplete(liveText()) && linkedRestored(activity, drafts, liveText()))) "Original values restored · finish discard in review" else "Restoring original values · Save guarded"
                linkedReady(activity, drafts, liveText()) -> "All staged fields confirmed · return to original Save"
                drafts.form() != null || drafts.scratch() != null || drafts.importDraft() != null -> "Unfinished draft · review before Save"
                drafts.linkedPlan() != null -> "$pending pending native field(s) · linked changes protected"
                pending > 0 -> "$pending staged field(s) · review / confirm"
                drafts.confirmedPlan() != null -> "Confirmed groups remain provisional · restore whole transaction or original Save"
                else -> "No pending enhanced drafts · original editor owns current values"
            }
            val query = search.text.toString().take(128)
            val shown = inventory.filter { e -> (selectedSection == null || AnEditorModel.section(family, e.key) == selectedSection) && listOf(e.label, e.key, e.path, AnEditorModel.section(family, e.key)).any { it.contains(query, ignoreCase = true) } }
            val ordered = shown.sortedBy { AnEditorModel.section(family, it.key) }
            val pages = ((ordered.size + 31) / 32).coerceAtLeast(1)
            page = page.coerceIn(0, pages - 1)
            if (query.isBlank()) drafts.navigate(selectedSection, page)
            text(activity, list, "${shown.size} of ${inventory.size} original controls · page ${page + 1}/$pages")
            if (page > 0) button(activity, list, "Previous fields") { page--; render() }
            if (page + 1 < pages) button(activity, list, "More fields") { page++; render() }
            for ((section, rows) in ordered.drop(page * 32).take(32).groupBy { AnEditorModel.section(family, it.key) }) {
                text(activity, list, section, true)
                rows.forEach { field(it) }
            }
        }
        renderLater = { render() }
        sectionPicker.setOnClickListener {
            val sections = column(activity)
            val counts = inventory.groupingBy { AnEditorModel.section(family, it.key) }.eachCount().toSortedMap()
            lateinit var chooser: AlertDialog
            fun select(section: String?) { selectedSection = section; sectionControl.text = "Original fields · ${section ?: "all sections"}"; page = 0; drafts.navigate(section, 0); chooser.dismiss(); render() }
            button(activity, sections, "All sections (${inventory.size})") { select(null) }
            for ((section, count) in counts) button(activity, sections, "$section ($count)") { select(section) }
            chooser = builder(activity).setTitle("Original sections").setView(scroll(activity, sections)).setPositiveButton("Close", null).create(); chooser.show()
        }
        button(activity, content, "Recent and favorite fields") {
            val nav = column(activity)
            text(activity,nav,"Only this editor session's uniquely keyed original controls are listed. No values or navigation history are written to disk. Visit a field before marking it as a favorite.")
            lateinit var panel: AlertDialog
            fun showRows() {
                nav.removeAllViews()
                text(activity,nav,"Favorites and recent original fields",true)
                text(activity,nav,"Process-local only. Opening a field still uses all draft and native control guards.")
                val favorites=drafts.favoriteFields()
                val keys=(favorites + drafts.recentFields()).distinct()
                if(keys.isEmpty()) text(activity,nav,"Visit an original field to add it here.")
                for(key in keys) {
                    val entry=inventory.singleOrNull { it.key == key }
                    if(entry == null) { text(activity,nav,"A previously visited control is unavailable."); continue }
                    text(activity,nav,(if(key in favorites) "Favorite · " else "Recent · ")+entry.label+" · "+key)
                    button(activity,nav,"Open ${entry.label} · $key") { panel.dismiss(); openField(entry) }
                    button(activity,nav,if(key in favorites) "Remove favorite · $key" else "Add favorite · $key") {
                        if(drafts.toggleFavorite(key)) showRows() else message(activity,"Favorite limit or unavailable field.")
                    }
                }
            }
            showRows(); panel=builder(activity).setTitle("Original field navigation").setView(scroll(activity,nav)).setPositiveButton("Close",null).create(); panel.show()
        }
        val unfinished = drafts.scratch()
        if (unfinished != null) {
            text(activity, content, "Unfinished field recovered in memory. It is not staged or saved.")
            button(activity, content, "Continue unfinished field") {
                val recovered = drafts.scratch() ?: return@button message(activity, "No unfinished field remains.")
                val e = inventory.singleOrNull { it.key == recovered.key }
                if (e == null || e.preference !is EditTextPreference || currentText(activity)[e.key] != recovered.original || !currentText(activity).containsKey(e.key))
                    message(activity, "Original field changed; discard the unfinished field before continuing.")
                else fieldDraft(activity, e, family, drafts, drafts.snapshot().singleOrNull { it.key == e.key }?.draft) { raw -> if (stage(e, raw)) { render(); true } else false }
            }
            button(activity, content, "Discard unfinished field") { drafts.scratch()?.let { drafts.discardScratch(it.key) }; dialog.dismiss(); open(activity, health) }
        }
        drafts.form()?.let { recovered ->
            text(activity, content, "Unfinished ${recovered.kind.name.lowercase(java.util.Locale.ROOT)} form recovered in memory. Not staged or saved.")
            button(activity, content, "Continue unfinished structured form") {
                when (recovered.kind) {
                    AnDraftSession.FormKind.TABLE -> if (family == "Table") tableDesigner(activity, inventory, drafts) { render(); dialog.dismiss(); open(activity, health) }
                    AnDraftSession.FormKind.RULE -> if (family in setOf("Block", "Snooze")) ruleDesigner(activity, family, inventory, drafts) { render(); dialog.dismiss(); open(activity, health) }
                    AnDraftSession.FormKind.TABLE_STYLE -> if (family == "Table") tableStyleDesigner(activity, inventory, drafts) { render(); dialog.dismiss(); open(activity, health) }
                    AnDraftSession.FormKind.NOTIFY_SECTION -> if (family == "Compose") recovered.scope?.let { section -> notifySection(activity, inventory, drafts, section) { render(); dialog.dismiss(); open(activity, health) } }
                    AnDraftSession.FormKind.FILTER_SECTION -> if (family == recovered.scope && family in AnEditorModel.filterEditors) filterSection(activity, inventory, drafts, family) { render(); dialog.dismiss(); open(activity, health) }
                    AnDraftSession.FormKind.INDEXED_ACTIONS -> if (family == "Compose" || family == "Public version") indexedActions(activity, inventory, drafts) { render(); dialog.dismiss(); open(activity, health) }
                    AnDraftSession.FormKind.BUTTON_SECTION -> if (family == "Buttons") buttonSection(activity, inventory, drafts) { render(); dialog.dismiss(); open(activity, health) }
                    AnDraftSession.FormKind.DYNAMIC_SECTION -> if (family == recovered.scope && family in AnEditorModel.dynamicEditorResources) dynamicSection(activity, inventory, drafts, family) { render(); dialog.dismiss(); open(activity, health) }
                }
            }
            button(activity, content, "Discard unfinished structured form") {
                drafts.discardForm(recovered.kind); dialog.dismiss(); open(activity, health)
            }
        }
        button(activity, content, "Review / confirm drafts") {
            if (drafts.form() != null || drafts.importDraft() != null || drafts.scratch() != null) return@button message(activity, "Continue or discard the unfinished field, form or import before confirming staged fields.")
            drafts.reconcile(liveText())
            val form = column(activity)
            val pending = drafts.snapshot()
            text(activity, form, "${pending.size} staged changes. Each native field must be confirmed individually. Only original Save completes Tasker configuration.")
            val linked = drafts.linkedPlan()
            if (linked != null) {
                text(activity, form, "Linked native changes · ${if (linkedReady(activity, drafts, liveText())) "all fields confirmed; use original Save" else "native confirmation incomplete"}", true)
                text(activity, form, "These staged fields are linked. Discard is only available while all original values are restored. Original Save is guarded until the complete plan agrees.")
                for ((key, expected) in linked.witnesses) if (!liveText().containsKey(key) || liveText()[key] != expected)
                    text(activity, form, "Original dependency changed: ${inventory.singleOrNull { it.key == key }?.label ?: key}. Restore it in the original editor.")
            }
            lateinit var review: AlertDialog
            if (drafts.restoringBaseline()) {
                val live = liveText()
                val stored = linked?.let { storedLinkedText(activity, it) }
                val outstanding = linked?.changes.orEmpty().filter { change ->
                    !live.containsKey(change.key) || live[change.key] != change.original ||
                        stored == null || !stored.containsKey(change.key) || stored[change.key] != change.original
                }
                text(activity, form, "Restore original values · ${outstanding.size} remaining", true)
                text(activity, form, "Use native dialogs to restore each exact original value. Native Save is blocked, including after all values are restored, until you explicitly finish discard. No bulk write is performed.")
                for (change in outstanding) {
                    val live = liveText()
                    val entry = inventory.singleOrNull { it.key == change.key }
                    val seen = live[change.key]
                    text(activity, form, entry?.label ?: change.key, true)
                    if (entry != null && change.original != null && live.containsKey(change.key) && seen in listOf(change.original,change.draft)) {
                        button(activity, form, "Restore ${entry.label} in native field") {
                            val now = liveText()
                            if (!drafts.restoringBaseline() || !now.containsKey(change.key) || now[change.key] != seen)
                                message(activity, "Original field changed; reopen review.")
                            else { review.dismiss(); native(entry, change.original) }
                        }
                    } else text(activity, form, "Exact original value is unset, the field is unavailable, or it changed outside this transaction. An empty string is not equivalent to unset. Review in the original editor; no substitute write is attempted.")
                }
                if (outstanding.isEmpty()) button(activity, form, "Finish discard after restoration") {
                    val now = liveText()
                    if (drafts.restorationComplete(now) && discardDrafts(activity, drafts, now)) {
                        AnDraftLifecycle.invalidateNativeResult(activity); review.dismiss(); render()
                    } else message(activity, "Original values changed again; reopen review.")
                }
                button(activity, form, "Resume applying drafts") {
                    if (drafts.resumeConfirmation()) { AnDraftLifecycle.invalidateNativeResult(activity); review.dismiss(); render() }
                }
                review = builder(activity).setTitle("Restore original values").setView(scroll(activity, form)).setPositiveButton("Continue editing", null).create()
                review.show(); return@button
            }
            if (linked != null) button(activity, form, "Restore group and discard") {
                if (drafts.requestRestoration()) {
                    AnDraftLifecycle.invalidateNativeResult(activity); review.dismiss(); dialog.dismiss(); open(activity, health)
                } else message(activity, "Restoration unavailable; review unfinished drafts first.")
            }
            for (change in pending) {
                val state = drafts.state(change, liveText())
                val entry = inventory.singleOrNull { it.key == change.key }
                text(activity, form, "${entry?.label ?: change.key} · $state", true)
                text(activity, form, "Original: ${change.original?.take(160) ?: "(unset)"}\nDraft: ${change.draft.take(160)}")
                if (state == AnDraftSession.State.PENDING && entry != null) button(activity, form, "Confirm in native field") {
                    if (drafts.restoringBaseline() || drafts.state(change, liveText()) != AnDraftSession.State.PENDING) message(activity, "Original field changed or restoration is active; no update applied.")
                    else { drafts.protectStagedGroup(); review.dismiss(); native(entry, change.draft) }
                }
                if (state == AnDraftSession.State.STALE && linked?.owns(change.key) == true && entry != null) {
                    text(activity, form, "The native field changed outside this transaction. Review the original value manually; no prefilled restoration will overwrite it.")
                    button(activity, form, "Review changed field in original editor") { review.dismiss(); native(entry) }
                }
                if (linked?.owns(change.key) != true) button(activity, form, "Discard this draft") { drafts.discard(change.key); review.dismiss(); render() }
            }
            linked?.changes?.filter { drafts.state(it, liveText()) == AnDraftSession.State.APPLIED }?.forEach { change ->
                val entry = inventory.singleOrNull { it.key == change.key }
                val stored = linked?.let { storedLinkedText(activity, it) }
                val persisted = stored?.containsKey(change.key) == true && stored[change.key] == change.draft
                text(activity, form, "${entry?.label ?: change.key} · ${if (persisted) "confirmed natively" else "display/storage mismatch"}", true)
                if (!persisted && entry != null) button(activity, form, "Reconfirm in native field") {
                    if (drafts.state(change, liveText()) == AnDraftSession.State.APPLIED) { review.dismiss(); native(entry, change.draft) }
                    else message(activity, "Original field changed again; reopen review.")
                }
                if (entry != null && change.original != null) button(activity, form, "Restore original value in native field") {
                    if (drafts.state(change, liveText()) == AnDraftSession.State.APPLIED) { review.dismiss(); native(entry, change.original) }
                    else message(activity, "Original field changed again; reopen review.")
                } else text(activity, form, "Original value was unset; only the native editor can restore that state exactly.")
            }
            review = builder(activity).setTitle("Draft review").setView(scroll(activity, form)).setPositiveButton("Continue editing", null).create()
            review.show()
        }
        button(activity, content, "Continue from confirmed native values") {
            if (!linkedReady(activity, drafts, liveText())) return@button message(activity, "Confirm every linked field before continuing with a new editing group.")
            builder(activity).setTitle("Keep confirmed original values?")
                .setMessage("These values remain provisional until native Save. Continuing keeps the earliest transaction baseline while permitting another editing group. Use Restore whole transaction to review all previously confirmed groups; original Cancel alone does not restore scratch storage.")
                .setNegativeButton("Keep current review", null)
                .setPositiveButton("Keep values and continue") { _, _ ->
                    if (linkedReady(activity, drafts, liveText()) && drafts.acceptConfirmedBaseline(liveText())) {
                        AnDraftLifecycle.invalidateNativeResult(activity)
                        dialog.dismiss(); open(activity, health)
                    } else message(activity, "Original fields changed; review again before continuing.")
                }.show()
        }
        if (drafts.confirmedPlan() != null) button(activity, content, "Restore whole transaction") {
            if (drafts.requestTransactionRestoration(liveText())) {
                AnDraftLifecycle.invalidateNativeResult(activity); dialog.dismiss(); open(activity, health)
            } else message(activity, "A field, dependency or unfinished draft conflicts with the transaction. Review the original editor; no automatic overwrite was attempted.")
        }
        button(activity, content, "Return to original Save") {
            if (guardSave(activity)) return@button
            // The native activity's own Save (including license, validation and result) is authoritative.
            dialog.dismiss()
        }
        button(activity, content, "Discard all unconfirmed drafts") {
            builder(activity).setMessage("Discard only staged drafts? Previously confirmed original fields are unchanged.")
                .setNegativeButton("Continue editing", null).setPositiveButton("Discard drafts") { _, _ ->
                    if (discardDrafts(activity, drafts, liveText())) render() else message(activity, "Restore confirmed linked fields in the original editor before discarding the group.")
                }.show()
        }
        // Specialized authoring tools are explicit, local-only and never execute a Tasker action.
        if (family == "Compose") {
            text(activity, content, "Notify composer · edit original text fields by section", true)
            for (section in AnEditorModel.notifySections.keys) {
                button(activity, content, "Compose · $section") { notifySection(activity, inventory, drafts, section) { render() } }
                button(activity, content, "Native controls · $section") {
                    notifyNativeControls(activity, section, drafts, click) { dialog.dismiss() }
                }
            }
            text(activity, content, "Native controls use original switches, selectors and pickers. Confirm or discard text drafts first. Preview is simulated; Save remains original.")
            if (drafts.importDraft() != null) text(activity, content, "Unfinished Notify import recovered in memory. Review or discard it before saving.")
            if (AnNativeTest.available) button(activity, content, "Native Notify test fixture") {
                nativeTestPanel(activity, drafts) { raw -> notifyImport(activity, drafts, raw) { dialog.dismiss(); open(activity, health) } }
            }
            button(activity, content, "Notify text presets / import") {
                notifyImport(activity, drafts) { dialog.dismiss(); open(activity, health) }
            }
            if (AnPresetTransfer.available) {
                val state = AnPresetTransfer.state(activity)
                text(activity, content, "Preset document: ${state?.name?.lowercase()?.replace('_', ' ') ?: "not selected"}. Selected files are temporary; reopen Enhanced editor after picking. Nothing is staged before review.")
                if (state == AnPresetTransfer.State.READY) {
                    button(activity, content, "Review selected preset document") {
                        if (drafts.hasChanges()) return@button message(activity, "Confirm or discard outstanding drafts first.")
                        val raw = AnPresetTransfer.raw(activity) ?: return@button
                        notifyImport(activity, drafts, raw) { dialog.dismiss(); open(activity, health) }
                    }
                    button(activity, content, "Discard selected document") { AnPresetTransfer.discard(activity); dialog.dismiss(); open(activity, health) }
                } else button(activity, content, "Choose preset document") {
                    if (drafts.hasChanges()) return@button message(activity, "Confirm or discard outstanding drafts first.")
                    if (AnPresetTransfer.request(activity)) dialog.dismiss()
                    else message(activity, "Document picker unavailable or a request is already pending.")
                }
            }
        }
        button(activity, content, "Simulated preview / field inspector") { preview(activity, family, inventory, drafts) }
        button(activity, content, "Service health / channels / tiles") { diagnostics(activity, health, inventory) }
        if (family in setOf("Compose", "Public version")) button(activity, content, "Button / action rows") {
            indexedActions(activity, inventory, drafts) { render() }
        }
        if (family == "Buttons") {
            button(activity, content, "Buttons · layout, content and commands") { buttonSection(activity, inventory, drafts) { render() } }
            button(activity, content, "Buttons · native selectors and assets") {
                nativeControlPanel(activity, "Buttons", AnEditorModel.buttonNativeControls, drafts, click) { dialog.dismiss() }
            }
        }
        if (family == "Table") {
            if(AnNativeTest.tableAvailable) button(activity,content,"Native Table test fixture") {
                nativeTableTestPanel(activity,inventory,drafts) { dialog.dismiss();open(activity,health) }
            }
            button(activity, content, "Table grid designer") { tableDesigner(activity, inventory, drafts) { render() } }
            button(activity, content, "Table layout, colors and assets") { tableStyleDesigner(activity, inventory, drafts) { render() } }
            button(activity, content, "Open original Table asset and channel controls") {
                val assetEntries = AnAuthoringTools.tableStyleFields.filter { it.kind == AnAuthoringTools.TableStyleKind.REFERENCE }
                    .mapNotNull { dynamicText(activity, inventory, it.id) }
                val channel = inventory.singleOrNull { it.key == "tableChannelId" && it.preference.javaClass == EditTextPreference::class.java }
                val controls = (assetEntries + listOfNotNull(channel)).distinctBy { it.key }
                if (controls.isEmpty()) return@button message(activity, "Original asset/channel text controls unavailable; use original editor.")
                nativeControlPanel(activity, "Table asset and channel fields", controls.map { AnEditorModel.NativeControl(it.key, it.preference.javaClass.name) }, drafts, click) { dialog.dismiss() }
            }
        }
        AnEditorModel.filterEditors[family]?.let { spec ->
            button(activity, content, "$family · visual criteria and fields") { filterSection(activity, inventory, drafts, family) { render() } }
            button(activity, content, "$family · native flags and selectors") { nativeControlPanel(activity, family, spec.controls, drafts, click) { dialog.dismiss() } }
        }
        if (family in setOf("Block", "Snooze")) button(activity, content, "Rule scope / overlap preview") { ruleDesigner(activity, family, inventory, drafts) { render() } }
        if (family in AnEditorModel.dynamicEditorResources) {
            button(activity, content, "$family · visual fields") { dynamicSection(activity, inventory, drafts, family) { render() } }
            button(activity, content, "$family · original selectors and controls") {
                val roster = AnEditorModel.dynamicEditorResources.getValue(family).mapNotNull { id ->
                    val e = dynamicEntry(activity, inventory, id) ?: return@mapNotNull null
                    val widget = e.preference.javaClass.name
                    if (widget !in setOf("android.preference.Preference", "android.preference.CheckBoxPreference", "android.preference.ListPreference", "android.preference.MultiSelectListPreference", "android.preference.RingtonePreference", "com.joaomgcd.systemicons.SystemIconPreference")) return@mapNotNull null
                    AnEditorModel.NativeControl(e.key, widget, id)
                }.distinctBy { it.key }
                if (roster.isEmpty()) return@button message(activity, "No uniquely resolved original selectors; use original editor.")
                nativeControlPanel(activity, family, roster, drafts, click) { dialog.dismiss() }
            }
            button(activity, content, "$family · observed state") { diagnostics(activity, health, inventory) }
        }
        if (family == "Toasts") button(activity, content, "Toasts · accessibility and event observations") { diagnostics(activity, health, inventory) }
        if (family == "Quick Settings") button(activity, content, "Select original tile (1–40)") { tileSelector(activity, inventory, drafts, health) { render() } }
        if (family in setOf("Intercept", "Intercept event", "Actions", "Reply", "Query", "Snooze", "Block", "Cancel", "Toasts")) {
            button(activity, content, "Filter sample and explanation") { filterSample(activity, family, inventory, drafts) }
        }
        if (family in setOf("Block", "Snooze")) button(activity, content, "Stored rule inspection") { storedRules(activity, health) }
        if (family == "Query") {
            button(activity, content, "Native Query variables and provenance") { variableSuggestions(activity, health) }
            button(activity, content, "Redacted native Query JSON tree") { queryPreviewPanel(activity, health) }
        }

        search.addTextChangedListener(watcher { page = 0; render() })
        render()
        val main = builder(activity).setView(scroll(activity, content)).setNegativeButton("Original editor", null)
            .setPositiveButton("Return to Save", null)
        if (cancel != null) main.setNeutralButton("Cancel task", null)
        dialog = main.create()
        preserveOnBack(dialog)
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!guardSave(activity)) dialog.dismiss()
        }
        if (cancel != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val confirmation = builder(activity).setTitle("Cancel this Tasker configuration?")
                .setMessage("Discard this whole configuration without returning a successful Tasker result. This calls the original Cancel action. Native scratch preferences and any side effects from earlier native dialogs are not rolled back; the original saved Tasker task is not replaced.")
                .setNegativeButton("Continue editing", null)
            if (drafts.confirmedPlan() != null) confirmation.setNeutralButton("Review full restoration") { _,_ ->
                if (drafts.requestTransactionRestoration(liveText())) { AnDraftLifecycle.invalidateNativeResult(activity); dialog.dismiss(); open(activity, health) }
                else message(activity,"Transaction has stale or unfinished fields; review before restoring.")
            }
            confirmation.setPositiveButton("Cancel configuration") { _, _ ->
                    if (!activity.isFinishing && !activity.isDestroyed && !AnDraftLifecycle.isNativeEditorRetired(activity)) {
                        if (guardNativeCancel(activity)) return@setPositiveButton
                        // Preserve fail-closed result fencing before calling the original cancellation entry.
                        // Do not rewrite shared preferences or manufacture a Tasker result.
                        AnDraftLifecycle.invalidateNativeResult(activity)
                        try {
                            cancel.invoke(activity)
                            if (activity.isFinishing || activity.isDestroyed) { AnDraftLifecycle.retireNativeEditor(activity); dialog.dismiss() }
                            else message(activity, "Original cancellation did not finish. Review the original editor.")
                        } catch (_: Exception) { message(activity, "Original cancellation failed. No successful result was returned by the enhanced editor.") }
                    }
                }.show()
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            if (nativeControlsAllowed(activity, drafts, liveText())) dialog.dismiss()
            else builder(activity).setMessage("Unconfirmed drafts remain in memory. Native Save does not include them. Review before saving, or discard them.")
                .setNegativeButton("Continue editing", null)
                .setNeutralButton("Keep drafts") { _, _ -> dialog.dismiss() }
                .setPositiveButton("Discard drafts") { _, _ ->
                    if (discardDrafts(activity, drafts, liveText())) dialog.dismiss() else message(activity, "Restore confirmed linked fields in the original editor before discarding the group.")
                }.show()
        }
    }
    private fun fieldDraft(activity: PreferenceActivity, entry: Entry, family: String, drafts: AnDraftSession, existing: String? = null, transfer: (String) -> Boolean) {
        if (drafts.linkedPlan() != null) return message(activity, "Complete or restore the linked changes first.")
        if (drafts.form() != null || drafts.importDraft() != null) return message(activity, "Continue or discard the unfinished form or import first.")
        val baseline = (entry.preference as? EditTextPreference)?.text
        if ((baseline?.length ?: 0) > AnEditorModel.MAX_TEXT) return message(activity, "Use the original field for this value.")
        val scratch = drafts.scratch()
        if (scratch != null && (scratch.key != entry.key || scratch.original != baseline)) return message(activity, "Continue or discard the unfinished field first.")
        val initial = scratch?.draft ?: existing ?: baseline.orEmpty()
        val content = column(activity)
        val fieldLabel = text(activity, content, entry.label, true)
        val input = EditText(themed(activity)).apply { setText(initial); setSingleLine(false); minLines = 2; filters = arrayOf(InputFilter.LengthFilter(AnEditorModel.MAX_TEXT)); content.addView(this) }
        labelInput(fieldLabel, input)
        val warning = text(activity, content, "")
        val preview = text(activity, content, "")
        val marks = mutableListOf<ForegroundColorSpan>()
        val html = family in setOf("Compose", "Public version", "Buttons", "Table") &&
            entry.key.contains(Regex("text|title|subtext|ticker", RegexOption.IGNORE_CASE))
        fun refresh() {
            val raw = input.text.toString()
            val parsed = if (html) AnAuthoringTools.html(raw) else null
            warning.text = (AnEditorModel.warnings(entry.key, raw) +
                (parsed?.unsupported?.takeIf { it > 0 }?.let { listOf("$it unsupported tags shown literally; saved source unchanged") } ?: emptyList())).joinToString("\n")
            // No WebView, image getter, URL span, network, or actual notification.
            preview.text = parsed?.let { Html.fromHtml(it.markup, Html.FROM_HTML_MODE_LEGACY) } ?: ""
            for (mark in marks) input.text.removeSpan(mark)
            marks.clear()
            parsed?.tagRanges?.forEach { range ->
                val mark = ForegroundColorSpan(Color.rgb(60, 140, 210))
                input.text.setSpan(mark, range.first, range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                marks += mark
            }
        }
        if (html) {
            text(activity, content, "Simulated Android text preview; actual notification template may differ.")
            for ((label, left, right) in listOf(Triple("Bold", "<b>", "</b>"), Triple("Italic", "<i>", "</i>"), Triple("Underline", "<u>", "</u>"), Triple("Strike", "<s>", "</s>"))) {
                button(activity, content, label) { wrap(input, left, right) }
            }
            button(activity, content, "Text color") {
                val colorForm = column(activity)
                val hex = EditText(themed(activity)).apply { setText("#FF4444"); setSingleLine(true); filters = arrayOf(InputFilter.LengthFilter(7)); colorForm.addView(this) }
                val contrast = text(activity, colorForm, "")
                fun checkColor() {
                    val c = hex.text.toString()
                    val light = AnAuthoringTools.contrast(c, true)
                    val dark = AnAuthoringTools.contrast(c, false)
                    contrast.text = if (light == null || dark == null) "Enter #RRGGBB" else "Contrast vs white ${"%.2f".format(java.util.Locale.ROOT, light)} · black ${"%.2f".format(java.util.Locale.ROOT, dark)}; 4.5:1 recommended for normal text. Color unchanged."
                }
                hex.addTextChangedListener(watcher { checkColor() }); checkColor()
                val picker = builder(activity).setTitle("Foreground color").setView(colorForm).setNegativeButton("Cancel", null).setPositiveButton("Insert", null).create()
                picker.show(); picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val c = hex.text.toString()
                    if (AnAuthoringTools.validColor(c)) { wrap(input, "<font color=\"$c\">", "</font>"); picker.dismiss() }
                }
            }
        }
        input.addTextChangedListener(watcher {
            val raw = input.text.toString()
            if (raw == (existing ?: baseline.orEmpty())) drafts.discardScratch(entry.key)
            else drafts.keepScratch(AnEditorModel.Change(entry.key, baseline, raw))
            refresh()
        })
        refresh()
        val dialog = builder(activity).setTitle(entry.label).setView(scroll(activity, content))
            .setNegativeButton("Discard edits") { _, _ -> drafts.discardScratch(entry.key) }.setPositiveButton("Stage draft", null).create()
        preserveOnBack(dialog)
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val draft = input.text.toString()
            if (draft.length > AnEditorModel.MAX_TEXT || (entry.preference as? EditTextPreference)?.text != baseline) {
                warning.text = "Draft too large or original value changed; reopen the field."
            } else { try { if (transfer(draft)) { drafts.discardScratch(entry.key); dialog.dismiss() } else warning.text = "Draft refused: field identity, baseline or session limit." } catch (_: Throwable) { warning.text = "Draft unavailable; original field unchanged." } }
        }
    }
    private fun wrap(input: EditText, left: String, right: String) {
        val start = minOf(input.selectionStart, input.selectionEnd).coerceIn(0, input.length())
        val end = maxOf(input.selectionStart, input.selectionEnd).coerceIn(start, input.length())
        if (input.length() + left.length + right.length > AnEditorModel.MAX_TEXT) return
        val value = left + input.text.subSequence(start, end) + right
        input.text.replace(start, end, value)
        input.setSelection(start + left.length + end - start)
    }
    private fun preview(activity: PreferenceActivity, family: String, entries: List<Entry>, drafts: AnDraftSession) {
        val content = column(activity)
        text(activity, content, "Simulated configuration, not a posted notification or actual query result", true)
        val values = entries.filter { it.key.isNotEmpty() }.groupBy { it.key }.mapNotNull { (k, es) ->
            es.singleOrNull()?.let { e -> value(e.preference)?.takeIf { it.length <= AnEditorModel.MAX_TEXT }?.let { k to it } }
        }.toMap().toMutableMap()
        val live = currentText(activity)
        for (change in drafts.snapshot()) if (drafts.state(change, live) == AnDraftSession.State.PENDING) values[change.key] = change.draft
        if (family in setOf("Compose", "Public version")) {
            val html = values["UseHTML"] == "true"
            for (k in listOf("config_notification_title", "config_notification_text", "TitleExpanded", "TextExpanded", "config_notification_subtext")) {
                values[k]?.let { raw -> text(activity, content, k); text(activity, content, if (html) AnAuthoringTools.html(raw)?.let { Html.fromHtml(it.markup, Html.FROM_HTML_MODE_LEGACY) } ?: raw else raw, k.contains("title", true)) }
            }
        } else {
            val json = JSONObject()
            // Explicit view of current native configuration. Never call Query or inspect active notifications.
            var size = 0
            for ((key, raw) in values) { if (size + key.length + raw.length > AnEditorModel.MAX_DRAFT_CHARS) break; json.put(key, raw); size += key.length + raw.length }
            text(activity, content, json.toString(2))
        }
        builder(activity).setTitle("Preview").setView(scroll(activity, content)).setPositiveButton("Close", null).show()
    }
    /** APK-pinned resource IDs and literal Table parser; staged changes remain native-owned. */
    private fun tableDesigner(activity: PreferenceActivity, inventory: List<Entry>, drafts: AnDraftSession, refreshed: () -> Unit) {
        val kind = AnDraftSession.FormKind.TABLE
        if (drafts.linkedPlan() != null || drafts.importDraft() != null) return message(activity, "Review the existing linked Table change or import before starting another grid.")
        if (drafts.scratch() != null || drafts.form()?.kind?.let { it != kind } == true)
            return message(activity, "Continue or discard the other unfinished draft first.")
        fun byTitle(id: Int) = dynamicText(activity, inventory, id)
        val texts = byTitle(2131755941) ?: return message(activity, "Original Table text field not uniquely resolved; use original editor.")
        val cellEntry = byTitle(2131755948)
        val rowEntry = byTitle(2131755946)
        val columnEntry = byTitle(2131755932)
        val commandEntry = byTitle(2131755873)
        val updateEntry = byTitle(2131755969)
        if (cellEntry == null || rowEntry == null || columnEntry == null || commandEntry == null || updateEntry == null)
            return message(activity, "Original Table layout, commands or update fields not uniquely resolved; use original editor.")
        val layout = listOf(texts, cellEntry, rowEntry, columnEntry, commandEntry, updateEntry)
        val current = currentText(activity)
        if (layout.map { it.key }.toSet().size != layout.size || layout.any { !current.containsKey(it.key) }) return message(activity, "Table field identities are ambiguous; use original editor.")
        val existing = drafts.snapshot().associateBy { it.key }
        if (layout.any { entry -> existing[entry.key]?.let { drafts.state(it, current) != AnDraftSession.State.PENDING } == true })
            return message(activity, "Table drafts have stale original values. Review before editing.")
        fun raw(e: Entry) = existing[e.key]?.draft ?: current[e.key].orEmpty()
        if (raw(updateEntry).isNotEmpty()) return message(activity, "Update Texts can override the regular grid. Clear or edit Update Texts in the original editor first.")
        val raw = raw(texts); val cell = raw(cellEntry); val row = raw(rowEntry)
        val nativeColumns = raw(columnEntry).toIntOrNull()
        val table = AnAuthoringTools.table(raw, cell, row, nativeColumns) ?: return message(activity, "Unsupported native layout: unresolved values, regex row separator, trailing empty cells, irregular explicit rows or size limit. Use original Table fields.")
        val commands = table.decodeCommands(raw(commandEntry)) ?: return message(activity, "Commands are unresolved or exceed the text cell count. Use native Table fields; no commands were moved.")
        val cols = table.columns
        val bound = layout.associate { it.key to current[it.key] }
        val effective = layout.associate { it.key to (existing[it.key]?.draft ?: current[it.key]) }
        if (bound.values.any { (it?.length ?: 0) > AnEditorModel.MAX_TEXT } || effective.values.any { (it?.length ?: 0) > AnEditorModel.MAX_TEXT })
            return message(activity, "Original Table values exceed enhanced editor limits; use native fields.")
        val recovered = drafts.form()
        if (recovered != null && (!recovered.matches(kind, bound, effective) || recovered.commandRows == null))
            return message(activity, "Original or staged Table fields changed; discard the unfinished form before editing.")
        val content = column(activity)
        text(activity, content, "Literal input order (Rows As Columns may transpose the actual notification). Text or image references and matching commands are edited together. No image is fetched or command executed. Fill the final cell; native parsing drops trailing empty cells.")
        text(activity, content, if (row.isEmpty()) "Fixed-width mode: Number of Columns controls row breaks." else "Explicit row-separator mode: native first-row width controls layout when a separator occurs; otherwise original Number of Columns applies.")
        val status = text(activity, content, "")
        val grid = column(activity).apply { content.addView(this) }
        var fields: List<List<EditText>> = emptyList()
        var commandFields: List<List<EditText>> = emptyList()
        var columns = recovered?.columns ?: cols
        fun read() = fields.map { cells -> cells.map { it.text.toString() } }
        fun readCommands() = commandFields.map { cells -> cells.map { it.text.toString() } }
        fun remember(): Boolean {
            val rows = read(); val editedCommands = readCommands()
            if (rows == table.rows && editedCommands == commands && columns == cols) { drafts.discardForm(kind); return true }
            return drafts.keepForm(AnDraftSession.FormDraft(kind, bound, effective, rows, columns, editedCommands))
        }
        fun showRows(rows: List<List<String>>, commandRows: List<List<String>>) {
            grid.removeAllViews()
            status.text = "${rows.size} rows · $columns columns · ${rows.sumOf { it.size }} text/command pairs"
            val textsByRow = ArrayList<List<EditText>>()
            val commandsByRow = ArrayList<List<EditText>>()
            rows.forEachIndexed { i, cells ->
                text(activity, grid, "Row ${i + 1}", true)
                val t = ArrayList<EditText>(); val c = ArrayList<EditText>()
                cells.forEachIndexed { j, item ->
                    t += EditText(themed(activity)).apply { hint = "Row ${i + 1}, column ${j + 1} · text or image"; setText(item); filters = arrayOf(InputFilter.LengthFilter(1024)); grid.addView(this) }
                    c += EditText(themed(activity)).apply { hint = "Row ${i + 1}, column ${j + 1} · command (optional)"; setText(commandRows[i][j]); filters = arrayOf(InputFilter.LengthFilter(1024)); grid.addView(this) }
                }
                textsByRow += t; commandsByRow += c
            }
            fields = textsByRow; commandFields = commandsByRow
            (fields.flatten() + commandFields.flatten()).forEach { it.addTextChangedListener(watcher { if (!remember()) status.text = "Unfinished form exceeds draft bounds." }) }
        }
        fun resize(rd: Int, cd: Int) {
            val before = read(); val beforeCommands = readCommands()
            val after = AnAuthoringTools.resizeGrid(before, rd, cd)
            val afterCommands = AnAuthoringTools.resizeGrid(beforeCommands, rd, cd)
            if (after == null || afterCommands == null || before.any { it.size != columns }) { status.text = "Cannot resize irregular grid or exceed size bounds."; return }
            fun applyResize() { columns += cd; showRows(after, afterCommands); if (!remember()) status.text = "Unfinished form exceeds draft bounds." }
            if (rd < 0 || cd < 0) builder(activity).setMessage("Remove the last ${if (rd < 0) "row" else "column"} and its matching commands from this draft? No original setting changes.")
                .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ -> applyResize() }.show()
            else applyResize()
        }
        button(activity, content, "Add row") { resize(1, 0) }
        button(activity, content, "Remove last row") { resize(-1, 0) }
        button(activity, content, "Add column") { resize(0, 1) }
        button(activity, content, "Remove last column") { resize(0, -1) }
        showRows(recovered?.rows ?: table.rows, recovered?.commandRows ?: commands)
        val error = text(activity, content, "")
        val dialog = builder(activity).setTitle("Table grid designer").setView(scroll(activity, content)).setNegativeButton("Discard") { _, _ -> drafts.discardForm(kind); refreshed() }.setPositiveButton("Stage Table drafts", null).create()
        preserveOnBack(dialog, refreshed)
        dialog.show(); dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val rows = read(); val editedCommands = readCommands()
            val encoded = if (rows == table.rows && columns == cols) raw else if (columns == cols && rows.map { it.size } == table.rows.map { it.size }) table.encode(rows) else table.encodeGrid(rows, columns)
            val candidateColumns = if (row.isEmpty() && columns != cols) columns else nativeColumns
            val reparsed = encoded?.let { AnAuthoringTools.table(it, cell, row, candidateColumns) }
            val oldCommandRaw = raw(commandEntry)
            val encodedCommands = if (reparsed?.decodeCommands(oldCommandRaw) == editedCommands) oldCommandRaw else table.encodeCommands(editedCommands, rows)
            val live = currentText(activity)
            val currentEntries = entries(activity.preferenceScreen ?: return@setOnClickListener)
            if (!liveDraftOwner(activity, drafts) || !unchangedEffective(drafts, effective, current) || encoded == null || encodedCommands == null || reparsed?.rows != rows || reparsed.decodeCommands(encodedCommands) != editedCommands || (encoded.isEmpty() && encodedCommands.isNotEmpty()) || layout.any { !live.containsKey(it.key) || live[it.key] != current[it.key] || currentEntries?.singleOrNull { e -> e.key == it.key }?.preference !== it.preference })
                error.text = "Native layout or command alignment is ambiguous, a trailing cell is empty, or original values changed. No changes applied."
            else {
                val desired = effective.toMutableMap()
                if (encoded != raw) desired[texts.key] = encoded
                if (encodedCommands != raw(commandEntry)) desired[commandEntry.key] = encodedCommands
                if (row.isEmpty() && columns != cols) desired[columnEntry.key] = columns.toString()
                val changes = layout.mapNotNull { e -> desired[e.key]?.takeIf { it != current[e.key] }?.let { AnEditorModel.Change(e.key, current[e.key], it) } }
                val changedKeys = changes.map { it.key }.toSet()
                val witnesses = bound.filterKeys { it !in changedKeys }
                val canStage = (changes.isEmpty() && layout.none { existing.containsKey(it.key) }) || (changes.isNotEmpty() && layout.all { it.preference.isEnabled && it.preference.isSelectable || it.key !in changedKeys } && drafts.stageLinked(changes, witnesses, live))
                if (canStage) { drafts.discardForm(kind); dialog.dismiss(); refreshed() }
                else error.text = "Linked draft group refused; nothing staged."
            }
        }
    }
    private fun notifyNativeControls(activity: PreferenceActivity, section: String, drafts: AnDraftSession, click: Method, closeParent: () -> Unit) {
        val roster = AnEditorModel.notifyNativeSections[section] ?: return
        nativeControlPanel(activity, "Notify · $section", roster, drafts, click, closeParent)
    }
    private fun controlState(pref: Preference): Any? = when (pref) {
        is CheckBoxPreference -> pref.isChecked
        is ListPreference -> pref.value
        is MultiSelectListPreference -> pref.values?.let { if (it.size <= 256 && it.all { v -> v.length <= 512 }) it.toSet() else null }
        else -> value(pref)
    }
    private fun nativeControlPanel(activity: PreferenceActivity, section: String, roster: List<AnEditorModel.NativeControl>, drafts: AnDraftSession, click: Method, closeParent: () -> Unit) {
        if (!nativeControlsAllowed(activity, drafts, currentText(activity))) return message(activity, "Confirm or discard outstanding drafts in the original editor before opening native controls.")
        fun resolve(spec: AnEditorModel.NativeControl): Entry? {
            val root = activity.preferenceScreen ?: return null
            val inventory = entries(root) ?: return null
            val candidate = if (spec.resourceId != null) dynamicEntry(activity, inventory, spec.resourceId) else inventory.singleOrNull { it.key == spec.key }
            return candidate?.takeIf { it.key == spec.key && it.preference.javaClass.name == AnEditorModel.nativeWidgetClass(spec.widget) }
        }
        val content = column(activity)
        val resolved = roster.map { it to resolve(it) }
        text(activity, content, "$section · ${resolved.count { it.second != null }}/${roster.size} native controls", true)
        text(activity, content, "These controls are not staged. Opening one invokes its original behavior, which may immediately change a setting. The original editor owns Save and Discard.")
        lateinit var panel: AlertDialog
        for ((spec, entry) in resolved) {
            if (entry == null) { text(activity, content, "Unavailable or ambiguous: ${spec.key}"); continue }
            val state = controlState(entry.preference)
            val control = button(activity, content, "Original · ${entry.label}") {
                if (!nativeControlsAllowed(activity, drafts, currentText(activity))) return@button message(activity, "Outstanding drafts must be resolved first.")
                builder(activity).setTitle("Open original control?")
                    .setMessage("${entry.label} may change the original configuration immediately. Continue using the original control?")
                    .setNegativeButton("Cancel", null).setPositiveButton("Open original control") { _, _ ->
                        val now = resolve(spec)
                        if (!liveDraftOwner(activity, drafts) || !panel.isShowing || !nativeControlsAllowed(activity, drafts, currentText(activity)) || now == null || now.preference !== entry.preference || now.screen !== entry.screen ||
                            !now.preference.isEnabled || !now.preference.isSelectable || controlState(now.preference) != state || (now.preference is MultiSelectListPreference && state == null)) {
                            message(activity, "Original control changed; reopen the section. No action invoked.")
                        } else {
                            panel.dismiss(); closeParent()
                            try { originalClick(click, activity, now) } catch (_: Exception) { message(activity, "Original control could not be opened. Review the original editor.") }
                        }
                    }.show()
            }
            control.isEnabled = entry.preference.isEnabled && entry.preference.isSelectable
            value(entry.preference)?.let { text(activity, content, it.take(160)) }
        }
        panel = builder(activity).setTitle("Native · $section").setView(scroll(activity, content)).setPositiveButton("Close", null).create()
        panel.show()
    }
    private fun fixtureOwner(activity: PreferenceActivity, drafts: AnDraftSession) =
        liveDraftOwner(activity, drafts) && AnDraftLifecycle.isResumed(activity) && !drafts.hasRecoveryState()
    private val fixtureNotifyKeys = listOf("notificaitionid", "config_notification_title", "config_notification_text")
    private fun blankNotifyFixture(activity: PreferenceActivity): Boolean {
        val inventory = entries(activity.preferenceScreen ?: return false) ?: return false
        val snapshot = nativeTransactionSnapshot(activity) ?: return false
        return fixtureNotifyKeys.all { key ->
            val entry = inventory.singleOrNull { it.key == key } ?: return@all false
            val field = snapshot[key] ?: return@all false
            entry.preference.javaClass == EditTextPreference::class.java && entry.preference.isEnabled && entry.preference.isSelectable &&
                (field.stored == AnNativeTransaction.Value.Absent || field.stored == AnNativeTransaction.Value.Text(""))
        }
    }
    private fun nativeTestPanel(activity: PreferenceActivity, drafts: AnDraftSession, review: (String) -> Unit) {
        val content = column(activity)
        text(activity, content, "User-run native Notify test", true)
        text(activity, content, "Use a newly created disposable Tasker AutoNotification Notify action only. This prepares three text fields for original native dialogs; it never runs a Tasker task or modifies permissions. Review every original control before saving. If the exact timeout-free native post is isolated by a fresh module tag and its active post identity is verified, cleanup is requested after 90 seconds. Otherwise dismiss manually. Observation expires after 15 minutes or process restart.")
        val e = AnNativeTest.snapshot()
        lateinit var panel: AlertDialog
        if (e != null) {
            text(activity, content, "${e.fixture.kind} fixture: ${e.fixture.title}\nOriginal post attempts ${e.attempts}; returned ${e.returned}; exceptions ${e.threw}; result unavailable ${e.unknown}. Listener callbacks with matching synthetic ID and title: posted ${e.posted}, removed ${e.removed}. Isolated tags ${e.tagged}; cleanup requested ${e.cleanupRequested}, unavailable ${e.cleanupRefused}. A return is not proof of shade visibility. Zero is not proof of failure.")
            if(e.fixture.kind==AnNativeTest.Kind.NOTIFY) button(activity, content, "Review active fixture fields") {
                if (AnNativeTest.snapshot()?.fixture !== e.fixture) return@button message(activity, "Fixture expired or changed; reopen this panel.")
                if (!panel.isShowing || !fixtureOwner(activity, drafts) || !AnNativeTest.canStage(e.fixture, drafts) || !blankNotifyFixture(activity))
                    return@button message(activity, "Use the original blank disposable Notify action with no outstanding drafts. Existing fields are not overwritten.")
                panel.dismiss(); review(e.fixture.document)
            }
            button(activity, content, "Stop observing fixture") { if (AnNativeTest.snapshot()?.fixture === e.fixture) AnNativeTest.stop(); panel.dismiss() }
        } else button(activity, content, "Prepare new disposable fixture") {
            if (!panel.isShowing || !fixtureOwner(activity, drafts) || !blankNotifyFixture(activity))
                return@button message(activity, "Use a blank disposable Notify action with no outstanding drafts.")
            val live = currentText(activity)
            val baseline = nativeSaveFingerprint(activity) ?: return@button message(activity,"Cannot verify the original field roster and stored values.")
            builder(activity).setMessage("Prepare a synthetic test in this disposable action? Nothing will run until you save and manually run the original Tasker action. Permit cleanup after 90 seconds only for a proven isolated fixture tag; otherwise dismiss manually.")
                .setNegativeButton("Cancel", null).setPositiveButton("Prepare fixture") { _, _ ->
                    if (!panel.isShowing || !fixtureOwner(activity, drafts) || !blankNotifyFixture(activity) || currentText(activity) != live || nativeSaveFingerprint(activity) != baseline)
                        return@setPositiveButton message(activity, "Original configuration changed. Nothing was prepared.")
                    val active = try { activity.getSystemService(NotificationManager::class.java)?.activeNotifications } catch (_: Exception) { null }
                    val fixture = if (active != null && active.size <= 256) AnNativeTest.arm(active.map { it.id }.toSet(), isolate = true, owner = drafts) else null
                    if (fixture == null) message(activity, "Fixture unavailable: existing session or active notification ID check unavailable.")
                    else { panel.dismiss(); review(fixture.document) }
                }.show()
        }
        text(activity, content, "Listener delivery may be unavailable or redacted. Reopen this panel after running the test to see the current observations. Only verified tagged fixtures are eligible for automatic cleanup; stopping observation, process restart, missing evidence or changed identity require manual dismissal.")
        panel = builder(activity).setTitle("Native Notify test").setView(scroll(activity, content)).setPositiveButton("Close", null).create(); panel.show()
    }
    /** Exact dynamic Table fields; the original Tasker action remains the only execution path. */
    private fun nativeTableTestPanel(activity:PreferenceActivity, inventory:List<Entry>, drafts:AnDraftSession, refreshed:()->Unit) {
        val content=column(activity)
        text(activity,content,"User-run native Table test. Start with a newly created disposable Table action. The module stages a synthetic ID/title and a two-cell grid, never posts or executes the task. Review all original flags, actions, channel and assets before native Save. Run it manually. Only verified isolated, timeout-free fixture posts are eligible for cleanup after 90 seconds.")
        val snap=AnNativeTest.snapshot()
        lateinit var panel:AlertDialog
        if(snap!=null) {
            text(activity,content,"${snap.fixture.kind} fixture: ${snap.fixture.title} · exact Table builder returns ${snap.tableBuilds} · original post attempts ${snap.attempts} · returned ${snap.returned} · exceptions ${snap.threw} · unknown ${snap.unknown} · listener posts ${snap.posted} · removals ${snap.removed} · isolated tags ${snap.tagged} · cleanup requested ${snap.cleanupRequested} · unavailable ${snap.cleanupRefused}.")
            button(activity,content,"Stop observing fixture") { if(AnNativeTest.snapshot()?.fixture===snap.fixture) AnNativeTest.stop();panel.dismiss() }
        } else button(activity,content,"Prepare disposable Table fixture") {
            if (!panel.isShowing || !fixtureOwner(activity, drafts)) return@button message(activity,"Confirm or discard outstanding drafts first.")
            // DEX TaskerInput Name annotations on getTableId/getTitle/getTableTexts;
            // rest use the previously pinned Table dynamic controls.
            val ids=listOf(2131755528,2131755349,2131755941,2131755948,2131755932,2131755946,2131755873,2131755969,2131755869)
            val fields=ids.mapNotNull { dynamicText(activity,inventory,it) }
            if(fields.size!=ids.size || fields.map { it.key }.toSet().size!=ids.size) return@button message(activity,"Original Table controls unavailable or ambiguous.")
            val live=currentText(activity)
            val typed = nativeTransactionSnapshot(activity) ?: return@button message(activity, "Native field values are not consistent with storage.")
            if(fields.any { typed[it.key]?.kind != AnNativeTransaction.Kind.STRING || !live.containsKey(it.key) || !it.preference.isEnabled || !it.preference.isSelectable } ||
                listOf(0,1,2,5,6,7,8).any { !live[fields[it].key].isNullOrEmpty() } ||
                live[fields[3].key]?.let { it.isNotEmpty() && it!="," }==true ||
                live[fields[4].key]?.let { it.isNotEmpty() && it!="5" && it!="2" }==true)
                return@button message(activity,"A blank disposable Table action with default separators and no commands or updates is required.")
            val baseline=nativeSaveFingerprint(activity) ?: return@button message(activity,"Cannot verify the original field roster and stored values.")
            builder(activity).setMessage("Prepare only the synthetic Table ID, title, literal test cells, comma separator and two columns? Review the native action and run it yourself. Permit cleanup after 90 seconds only for a proven isolated fixture tag.")
                .setNegativeButton("Cancel",null).setPositiveButton("Prepare fixture") { _,_ ->
                    if (!panel.isShowing || !fixtureOwner(activity, drafts) || currentText(activity)!=live || nativeSaveFingerprint(activity)!=baseline)
                        return@setPositiveButton message(activity, "Original configuration changed. Nothing was prepared.")
                    val active=try { activity.getSystemService(NotificationManager::class.java)?.activeNotifications } catch (_:Exception) { null }
                    val f=if(active!=null && active.size<=256) AnNativeTest.arm(active.map { it.id }.toSet(),AnNativeTest.Kind.TABLE,isolate=true,owner=drafts) else null
                    if(f==null) return@setPositiveButton message(activity,"Fixture unavailable or active ID inventory unavailable.")
                    val changes=fields.take(5).zip(listOf(f.id,f.title,"<b>Bold</b>,Plain",",","2"))
                    // Confirm the same original controls including unchanged command/update guards.
                    val currentEntries=activity.preferenceScreen?.let(::entries)
                    if(currentEntries == null || fields.any { entry -> currentEntries.singleOrNull { it.key==entry.key }?.preference!==entry.preference }) {
                        AnNativeTest.stop();return@setPositiveButton message(activity,"Original Table controls changed; nothing staged.")
                    }
                    if (fixtureOwner(activity, drafts) && AnNativeTest.canStage(f, drafts) && currentText(activity) == live &&
                        nativeSaveFingerprint(activity) == baseline && drafts.stageLinked(
                            changes.map { (e, raw) -> AnEditorModel.Change(e.key, live[e.key], raw) }.filter { it.original != it.draft },
                            fields.filter { e -> changes.none { (changed, raw) -> changed.key == e.key && live[e.key] != raw } }.associate { it.key to live[it.key] }, live)) {
                        AnDraftLifecycle.invalidateNativeResult(activity); panel.dismiss();refreshed()
                    }
                    else { AnNativeTest.stop();message(activity,"Original Table fields changed; nothing staged.") }
                }.show()
        }
        text(activity,content,"A builder return and posting callback are not shade-rendering acceptance. Only a verified isolated tag can be cancelled; stopping observation or unverified posts require manual dismissal. No automatic retry is performed.")
        panel=builder(activity).setTitle("Native Table test").setView(scroll(activity,content)).setPositiveButton("Close",null).create();panel.show()
    }
    private fun notifyImport(activity: PreferenceActivity, drafts: AnDraftSession, selected: String? = null, refreshed: () -> Unit) {
        val recovered = drafts.importDraft()
        if (recovered == null && drafts.hasChanges()) return message(activity, "Confirm or discard outstanding drafts before starting a Notify import.")
        val inventory = entries(activity.preferenceScreen ?: return) ?: return message(activity, "Original preference hierarchy unavailable.")
        val roster = AnEditorModel.notifySections.values.flatten().toSet()
        val fields = inventory.groupBy { it.key }.mapNotNull { (key, candidates) ->
            val entry = candidates.singleOrNull() ?: return@mapNotNull null
            val pref = entry.preference as? EditTextPreference ?: return@mapNotNull null
            if (key !in roster || !pref.isEnabled || !pref.isSelectable || (pref.text?.length ?: 0) > AnEditorModel.MAX_TEXT) null else key to entry
        }.toMap()
        val baseline = recovered?.baseline ?: fields.mapValues { (_, entry) -> (entry.preference as EditTextPreference).text }
        val limit = AnEditorModel.MAX_DRAFT_CHARS - baseline.entries.sumOf { it.key.length + (it.value?.length ?: 0) }
        if (baseline.isEmpty() || limit < AnEditorModel.IMPORT_HEADER.length + 2 || (selected?.length ?: 0) > limit) return message(activity, "No bounded original Notify text fields are available for import, or selected text exceeds the remaining limit.")
        val content = column(activity)
        text(activity, content, "Notify text templates · original fields only", true)
        text(activity, content, "An editable template or pasted text is staged for review, never saved or executed automatically. The format is ${AnEditorModel.IMPORT_HEADER} on the first line, then exact key=value pairs, one per line. Use escaped newline, carriage return, tab or backslash (\\n, \\r, \\t, \\\\). Omitted fields stay unchanged; an explicit empty value is staged as empty text.")
        val input = EditText(themed(activity)).apply {
            setSingleLine(false); minLines = 6; filters = arrayOf(InputFilter.LengthFilter(limit))
            setText(recovered?.raw ?: selected.orEmpty()); content.addView(this)
        }
        val status = text(activity, content, "")
        fun refresh(): Boolean {
            val raw = input.text.toString()
            if (!drafts.keepImport(raw, baseline)) { status.text = "Import exceeds the draft limit or another draft is active. No changes staged."; return false }
            val parsed = AnEditorModel.parseNotifyImport(raw)
            val unavailable = parsed?.keys?.filter { it !in fields || it !in baseline }.orEmpty()
            status.text = when {
                raw.isEmpty() -> "Choose a template or enter import text."
                parsed == null -> "Invalid format, duplicate/unknown key, unsupported escape, or value limit. No changes staged."
                unavailable.isNotEmpty() -> "Unavailable or disabled original fields: ${unavailable.joinToString()}. No changes staged."
                else -> "${parsed.size} valid original text fields: ${parsed.keys.joinToString()}. Review before native confirmation."
            }
            return parsed != null && unavailable.isEmpty()
        }
        for ((label, template) in AnEditorModel.notifyPresets) button(activity, content, "Template · $label") {
            if (template.length > limit) return@button message(activity, "Template exceeds the remaining import limit.")
            if (input.text.isEmpty()) input.setText(template)
            else builder(activity).setMessage("Replace the unfinished import text with this template?")
                .setNegativeButton("Cancel", null).setPositiveButton("Replace template") { _, _ -> input.setText(template) }.show()
        }
        input.addTextChangedListener(watcher { refresh() }); refresh()
        if (selected != null && AnPresetTransfer.raw(activity) == selected && drafts.importDraft()?.raw == selected) AnPresetTransfer.discard(activity)
        val dialog = builder(activity).setTitle("Notify text import").setView(scroll(activity, content))
            .setNegativeButton("Keep draft") { _, _ -> refreshed() }
            .setNeutralButton("Discard import") { _, _ -> drafts.discardImport(); refreshed() }
            .setPositiveButton("Stage imported fields", null).create()
        preserveOnBack(dialog, refreshed); dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (activity.isDestroyed || activity.isFinishing || !dialog.isShowing || !refresh()) return@setOnClickListener
            val parsed = AnEditorModel.parseNotifyImport(input.text.toString()) ?: return@setOnClickListener
            val live = entries(activity.preferenceScreen ?: return@setOnClickListener) ?: return@setOnClickListener
            if (parsed.keys.any { key ->
                    val candidate = live.singleOrNull { it.key == key }
                    candidate == null || candidate.preference !== fields[key]?.preference || candidate.screen !== fields[key]?.screen ||
                        !candidate.preference.isEnabled || !candidate.preference.isSelectable
                } || !drafts.stageImport(currentText(activity))) {
                status.text = "Original field changed, is unavailable, or the draft limit was exceeded. No changes staged."
            } else { dialog.dismiss(); refreshed() }
        }
    }
    private fun notifySection(activity: PreferenceActivity, inventory: List<Entry>, drafts: AnDraftSession, section: String, refreshed: () -> Unit) {
        val roster = AnEditorModel.notifySections[section] ?: return
        structuredTextSection(activity, inventory, drafts, section, roster, AnDraftSession.FormKind.NOTIFY_SECTION, refreshed)
    }
    private fun filterSection(activity: PreferenceActivity, inventory: List<Entry>, drafts: AnDraftSession, family: String, refreshed: () -> Unit) {
        val roster = AnEditorModel.filterEditors[family]?.text ?: return
        structuredTextSection(activity, inventory, drafts, family, roster, AnDraftSession.FormKind.FILTER_SECTION, refreshed)
    }
    private fun indexedActions(activity: PreferenceActivity, inventory: List<Entry>, drafts: AnDraftSession, refreshed: () -> Unit) {
        structuredTextSection(activity, inventory, drafts, "Indexed actions", AnEditorModel.indexedActionFields, AnDraftSession.FormKind.INDEXED_ACTIONS, refreshed)
    }
    private fun buttonSection(activity: PreferenceActivity, inventory: List<Entry>, drafts: AnDraftSession, refreshed: () -> Unit) {
        structuredTextSection(activity, inventory, drafts, "Buttons", AnEditorModel.buttonTextFields, AnDraftSession.FormKind.BUTTON_SECTION, refreshed)
    }
    private fun dynamicSection(activity: PreferenceActivity, inventory: List<Entry>, drafts: AnDraftSession, family: String, refreshed: () -> Unit) {
        val resources = AnEditorModel.dynamicEditorResources[family] ?: return
        val roster = resources.mapNotNull { dynamicText(activity, inventory, it)?.key }.distinct()
        structuredTextSection(activity, inventory, drafts, family, roster, AnDraftSession.FormKind.DYNAMIC_SECTION, refreshed)
    }
    private fun structuredTextSection(activity: PreferenceActivity, inventory: List<Entry>, drafts: AnDraftSession, section: String,
                                      roster: List<String>, kind: AnDraftSession.FormKind, refreshed: () -> Unit) {
        val notify = kind == AnDraftSession.FormKind.NOTIFY_SECTION
        if (drafts.importDraft() != null || drafts.linkedPlan() != null || drafts.scratch() != null || drafts.form()?.let { it.kind != kind || it.scope != section } == true)
            return message(activity, "Continue or discard the other unfinished draft first.")
        val fields = roster.mapNotNull { key -> inventory.singleOrNull { it.key == key }?.takeIf { it.preference.javaClass == EditTextPreference::class.java } }
        if (fields.isEmpty()) return message(activity, "Original text controls unavailable for this section.")
        val baseline = currentText(activity)
        val existing = drafts.snapshot().associateBy { it.key }
        if (fields.any { e -> !baseline.containsKey(e.key) || existing[e.key]?.let { drafts.state(it, baseline) != AnDraftSession.State.PENDING } == true })
            return message(activity, "Original text fields changed or are ambiguous; review before editing.")
        val bound = fields.associate { it.key to baseline[it.key] }
        val effective = fields.associate { it.key to (existing[it.key]?.draft ?: baseline[it.key]) }
        if ((bound.values + effective.values).any { (it?.length ?: 0) > AnEditorModel.MAX_TEXT }) return message(activity, "Use original fields for oversized values.")
        val recovered = drafts.form()
        if (recovered != null && !recovered.matches(kind, bound, effective, section)) return message(activity, "Original fields changed; discard the unfinished form before editing.")
        val content = column(activity)
        text(activity, content, "$section · ${fields.size}/${roster.size} original text fields", true)
        text(activity, content, "Nothing is saved by this form. Native confirmation is required for each staged change. Missing or specialized controls are not invented. Use the original control list for switches and pickers.")
        val previewTitle = if (notify && section == "Content") text(activity, content, "Simulated collapsed and expanded notification", true) else null
        val preview = if (previewTitle != null) text(activity, content, "") else null
        val htmlEnabled = inventory.singleOrNull { it.key == "UseHTML" }?.preference.let { (it as? CheckBoxPreference)?.isChecked == true }
        if (preview != null) text(activity, content, if (htmlEnabled) "HTML enabled in original setting" else "HTML not enabled in original setting")
        if (kind == AnDraftSession.FormKind.FILTER_SECTION) text(activity, content, "Native flags and selectors retain their original values. No filter, reply, cancellation, query or action is executed here. Use the separate native flags panel to change flags; use the synthetic sample tool to inspect staged text.")
        if (kind == AnDraftSession.FormKind.BUTTON_SECTION) text(activity, content, "Original dynamic arrays, separators and Tasker variables remain raw. Preview does not execute commands or load images.")
        if (kind == AnDraftSession.FormKind.DYNAMIC_SECTION) {
            val resources = AnEditorModel.dynamicEditorResources.getValue(section)
            val unavailable = resources.filter { dynamicText(activity, inventory, it) == null }.map { id -> try { activity.getString(id) } catch (_: Exception) { id.toString() } }
            text(activity, content, if (section == "Channels") "Category IDs take precedence over names. Existing user-controlled importance, sound and vibration cannot be silently overridden. Delete and modify actions remain native-owned." else "The manual tile number overrides the selector. Label, subtitle, icon, state and command are original values; no tile is activated, added or clicked here.")
            if (unavailable.isNotEmpty()) text(activity, content, "Native-only or unavailable: ${unavailable.joinToString()}. Use original controls.")
        }
        val status = text(activity, content, "")
        val inputs = fields.mapIndexed { i, e ->
            if (kind == AnDraftSession.FormKind.INDEXED_ACTIONS && AnEditorModel.indexedActionFields.indexOf(e.key) % 3 == 0)
                text(activity, content, "Button ${AnEditorModel.indexedActionFields.indexOf(e.key) / 3 + 1}", true)
            val label = text(activity, content, e.label, true)
            val input = EditText(themed(activity)).apply {
                setText(recovered?.rows?.singleOrNull()?.getOrNull(i) ?: effective[e.key].orEmpty()); filters = arrayOf(InputFilter.LengthFilter(AnEditorModel.MAX_TEXT))
                isEnabled = e.preference.isEnabled && e.preference.isSelectable; content.addView(this)
            }
            labelInput(label, input)
            val warning = text(activity, content, "")
            Triple(e, input, warning)
        }
        val missing = roster.filter { key -> fields.none { it.key == key } }
        if (missing.isNotEmpty()) text(activity, content, "Unavailable exact keys: ${missing.joinToString()}. Use original editor.")
        fun refresh() {
            val row = inputs.map { it.second.text.toString() }
            inputs.forEach { (e,input,warning) -> warning.text = AnEditorModel.warnings(e.key,input.text.toString()).joinToString("; ") }
            if (preview != null) {
                val raw = inputs.associate { (e,input,_) -> e.key to input.text.toString() }
                val sample = android.text.SpannableStringBuilder()
                val lines = listOf("Collapsed title" to "config_notification_title", "Collapsed body" to "config_notification_text", "Expanded title" to "TitleExpanded", "Expanded body" to "TextExpanded", "Subtext" to "config_notification_subtext")
                for ((label,key) in lines) {
                    val value = raw[key] ?: continue
                    sample.append(label).append(": ")
                    val display = if (htmlEnabled) AnAuthoringTools.html(value)?.let { Html.fromHtml(it.markup, Html.FROM_HTML_MODE_LEGACY) } ?: value else value
                    sample.append(display).append("\n")
                }
                preview.text = sample
            }
            if (row == fields.map { effective[it.key].orEmpty() }) drafts.discardForm(kind)
            else if (!drafts.keepForm(AnDraftSession.FormDraft(kind, bound, effective, listOf(row), fields.size, scope = section))) status.text = "Unfinished form exceeds draft bounds."
        }
        inputs.forEach { (_,input,_) -> input.addTextChangedListener(watcher { refresh() }) }; refresh()
        val dialog = builder(activity).setTitle(if (notify) "Notify · $section" else if (kind == AnDraftSession.FormKind.FILTER_SECTION) "$section · visual criteria and fields" else section).setView(scroll(activity, content))
            .setNegativeButton("Discard") { _,_ -> drafts.discardForm(kind); refreshed() }.setPositiveButton("Stage section fields", null).create()
        preserveOnBack(dialog, refreshed); dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val live = currentText(activity)
            val liveEntries = entries(activity.preferenceScreen ?: return@setOnClickListener)
            val changes = inputs.mapNotNull { (e,input,_) -> input.text.toString().takeIf { it != effective[e.key].orEmpty() }?.let { e to it } }
            val stable = liveDraftOwner(activity, drafts) && unchangedEffective(drafts, effective, baseline) &&
                (kind != AnDraftSession.FormKind.DYNAMIC_SECTION || AnEditorModel.dynamicEditorResources.getValue(section).mapNotNull { id -> dynamicText(activity, liveEntries.orEmpty(), id)?.key }.distinct() == roster) &&
                fields.all { e -> live.containsKey(e.key) && live[e.key] == bound[e.key] && liveEntries?.singleOrNull { it.key == e.key }?.preference === e.preference }
            if (stable && stageBound(activity, drafts, baseline, changes)) { drafts.discardForm(kind); dialog.dismiss(); refreshed() }
            else status.text = "Original fields changed or draft limit reached; no changes staged."
        }
    }
    /** Draft original appearance fields only. No asset I/O, no notification post, no native setter. */
    private fun tableStyleDesigner(activity: PreferenceActivity, inventory: List<Entry>, drafts: AnDraftSession, refreshed: () -> Unit) {
        val kind = AnDraftSession.FormKind.TABLE_STYLE
        if (drafts.importDraft() != null || drafts.linkedPlan() != null || drafts.scratch() != null || drafts.form()?.kind?.let { it != kind } == true)
            return message(activity, "Complete or discard the other unfinished draft first.")
        val fields = AnAuthoringTools.tableStyleFields.mapNotNull { spec -> dynamicText(activity, inventory, spec.id)?.let { spec to it } }
        if (fields.isEmpty()) return message(activity, "Original Table appearance fields unavailable; use original editor.")
        val baseline = currentText(activity)
        val existing = drafts.snapshot().associateBy { it.key }
        if (fields.map { it.second.key }.toSet().size != fields.size || fields.any { (_, e) -> !baseline.containsKey(e.key) ||
                existing[e.key]?.let { drafts.state(it, baseline) != AnDraftSession.State.PENDING } == true })
            return message(activity, "Original appearance fields changed or are ambiguous; review existing drafts.")
        val bound = fields.associate { (_, e) -> e.key to baseline[e.key] }
        val effective = fields.associate { (_, e) -> e.key to (existing[e.key]?.draft ?: baseline[e.key]) }
        if ((bound.values + effective.values).any { (it?.length ?: 0) > AnEditorModel.MAX_TEXT }) return message(activity, "Appearance values exceed editor limits; use original fields.")
        val recovered = drafts.form()
        if (recovered != null && !recovered.matches(kind, bound, effective)) return message(activity, "Original or staged appearance fields changed; discard the unfinished form before editing.")
        val content = column(activity)
        text(activity, content, "Table appearance · simulated sample", true)
        text(activity, content, "Original row and column settings stay in native order, including Rows As Columns and native alignment selection. Asset references are not opened. Native settings and previews may differ.")
        val sample = text(activity, content, "Sample cell · Aa", true)
        val defaultText = sample.currentTextColor
        val notes = text(activity, content, "")
        val inputs = fields.mapIndexed { i, (spec, e) ->
            val label = text(activity, content, e.label, true)
            val input = EditText(themed(activity)).apply {
                setText(recovered?.rows?.singleOrNull()?.getOrNull(i) ?: effective[e.key].orEmpty())
                filters = arrayOf(InputFilter.LengthFilter(AnEditorModel.MAX_TEXT)); isEnabled = e.preference.isEnabled && e.preference.isSelectable; content.addView(this)
            }
            labelInput(label, input)
            val hint = text(activity, content, "")
            Triple(spec, input, hint)
        }
        val missing = AnAuthoringTools.tableStyleFields.filter { spec -> fields.none { it.first == spec } }
        if (missing.isNotEmpty()) text(activity, content, "Native-only or unavailable controls: " + missing.joinToString { spec -> try { activity.getString(spec.id) } catch (_: Exception) { spec.id.toString() } } + ". Use original editor; no defaults are invented.")
        fun refresh() {
            val raw = inputs.associate { (spec, input, _) -> spec.id to input.text.toString() }
            inputs.forEach { (spec, input, hint) -> hint.text = AnAuthoringTools.styleWarnings(spec.kind, input.text.toString()) }
            sample.setBackgroundColor(AnAuthoringTools.styleRgb(raw[2131755839].orEmpty()) ?: 0)
            sample.setTextColor(AnAuthoringTools.styleRgb(raw[2131755943].orEmpty()) ?: defaultText)
            sample.textSize = AnAuthoringTools.styleSampleSize(raw[2131755944].orEmpty()) ?: 19f
            val row = inputs.map { it.second.text.toString() }
            if (row == fields.map { effective[it.second.key].orEmpty() }) drafts.discardForm(kind)
            else if (!drafts.keepForm(AnDraftSession.FormDraft(kind, bound, effective, listOf(row), fields.size))) notes.text = "Unfinished form exceeds draft bounds."
        }
        inputs.forEach { (_, input, _) -> input.addTextChangedListener(watcher { refresh() }) }
        refresh()
        val dialog = builder(activity).setTitle("Table layout, colors and assets").setView(scroll(activity, content))
            .setNegativeButton("Discard") { _, _ -> drafts.discardForm(kind); refreshed() }.setPositiveButton("Stage appearance fields", null).create()
        preserveOnBack(dialog, refreshed); dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val live = currentText(activity)
            val liveEntries = entries(activity.preferenceScreen ?: return@setOnClickListener)
            val changes = fields.mapIndexedNotNull { i, (_, e) -> inputs[i].second.text.toString().takeIf { it != effective[e.key].orEmpty() }?.let { e to it } }
            val stable = liveDraftOwner(activity, drafts) && unchangedEffective(drafts, effective, baseline) && fields.all { (_, e) -> live.containsKey(e.key) && live[e.key] == bound[e.key] && liveEntries?.singleOrNull { it.key == e.key }?.preference === e.preference }
            if (stable && stageBound(activity, drafts, baseline, changes)) { drafts.discardForm(kind); dialog.dismiss(); refreshed() }
            else notes.text = "Original appearance fields changed or draft limit reached; no changes staged."
        }
    }
    private fun dynamicText(activity: PreferenceActivity, inventory: List<Entry>, id: Int): Entry? {
        return dynamicEntry(activity, inventory, id)?.takeIf { it.preference.javaClass == EditTextPreference::class.java }
    }
    private fun dynamicEntry(activity: PreferenceActivity, inventory: List<Entry>, id: Int): Entry? {
        val title = try { activity.getString(id) } catch (_: Exception) { return null }
        val entry = inventory.singleOrNull { it.preference.title?.toString() == title } ?: return null
        return entry.takeIf { it.key.isNotBlank() && inventory.count { candidate -> candidate.key == it.key } == 1 }
    }
    private fun liveDraftOwner(activity: PreferenceActivity, drafts: AnDraftSession) =
        !activity.isFinishing && !activity.isDestroyed && !AnDraftLifecycle.isNativeEditorRetired(activity) && AnDraftLifecycle.existing(activity) === drafts
    private fun unchangedEffective(drafts: AnDraftSession, effective: Map<String, String?>, baseline: Map<String, String?>): Boolean {
        val pending = drafts.snapshot().associateBy { it.key }
        return effective.all { (key, raw) -> (pending[key]?.draft ?: baseline[key]) == raw }
    }
    private fun stageBound(activity: PreferenceActivity, drafts: AnDraftSession, baseline: Map<String, String?>, changes: List<Pair<Entry, String>>): Boolean {
        if (!liveDraftOwner(activity, drafts)) return false
        val live = currentText(activity)
        val inventory = entries(activity.preferenceScreen ?: return false) ?: return false
        if (changes.any { (e, _) -> !baseline.containsKey(e.key) || !live.containsKey(e.key) || baseline[e.key] != live[e.key] ||
                inventory.singleOrNull { it.key == e.key }?.preference !== e.preference || !e.preference.isEnabled || !e.preference.isSelectable }) return false
        return drafts.stageAll(changes.map { (e, raw) -> AnEditorModel.Change(e.key, baseline[e.key], raw) })
    }
    /** The Manual Tile Number field overrides the native selector. No tile service is started or added. */
    private fun tileSelector(activity: PreferenceActivity, inventory: List<Entry>, drafts: AnDraftSession, health: AnHealth, refresh: () -> Unit) {
        if (drafts.importDraft() != null || drafts.linkedPlan() != null || drafts.scratch() != null || drafts.form() != null)
            return message(activity, "Resolve unfinished or linked drafts before selecting a tile.")
        val field = dynamicText(activity, inventory, 2131755952) ?: return message(activity, "Native manual tile field unavailable; use original selector.")
        val baseline = currentText(activity)
        val content = column(activity)
        text(activity, content, "Choose an original service number. This stages the Manual Tile Number override only; label, icon, command, state and other settings remain unchanged. Confirm natively before Save. No tile activation is triggered.")
        val snap = health.snapshot()
        val error = text(activity, content, "")
        lateinit var dialog: AlertDialog
        for (n in 1..40) {
            val tile = snap.tiles[n-1]
            val observed = if (tile?.listening != true) "not listening / unknown" else when (tile.state) { 0 -> "unavailable"; 1 -> "inactive"; 2 -> "active"; else -> "unknown" }
            button(activity, content, "Tile $n · $observed") {
                if (drafts.form() == null && drafts.scratch() == null && drafts.importDraft() == null && stageBound(activity, drafts, baseline, listOf(field to n.toString()))) { dialog.dismiss(); refresh() }
                else error.text = "Field changed or is unavailable; no draft staged."
            }
        }
        dialog = builder(activity).setTitle("Manual Tile Number").setView(scroll(activity, content)).setPositiveButton("Close", null).create(); dialog.show()
    }
    /** Local rule authoring: only exact verified fields, advisory overlap, never apply a block or snooze. */
    private fun ruleDesigner(activity: PreferenceActivity, family: String, inventory: List<Entry>, drafts: AnDraftSession, refresh: () -> Unit) {
        val kind = AnDraftSession.FormKind.RULE
        if (drafts.importDraft() != null || drafts.linkedPlan() != null || drafts.scratch() != null || drafts.form()?.kind?.let { it != kind } == true)
            return message(activity, "Continue or discard the other unfinished draft first.")
        val fields = if (family == "Block") listOf(2131755842, 2131755850, 2131755848, 2131755844, 2131755845).mapNotNull { dynamicText(activity, inventory, it) }
            else (listOfNotNull(dynamicText(activity, inventory, 2131755925)) + inventory.filter { it.key in setOf("App", "PackageName", "Title", "Text") && it.preference is EditTextPreference }).distinctBy { it.key }
        if (fields.isEmpty()) return message(activity, "Native rule fields unavailable; use original editor.")
        val baseline = currentText(activity)
        val existing = drafts.snapshot().associateBy { it.key }
        if (fields.any { !baseline.containsKey(it.key) || existing[it.key]?.let { d -> drafts.state(d, baseline) != AnDraftSession.State.PENDING } == true })
            return message(activity, "Rule fields changed or are ambiguous; review drafts before editing.")
        val bound = fields.associate { it.key to baseline[it.key] }
        val effective = fields.associate { it.key to (existing[it.key]?.draft ?: baseline[it.key]) }
        if (effective.values.any { (it?.length ?: 0) > AnEditorModel.MAX_TEXT } || bound.values.any { (it?.length ?: 0) > AnEditorModel.MAX_TEXT })
            return message(activity, "Original rule values exceed enhanced editor limits; use native fields.")
        val recovered = drafts.form()
        if (recovered != null && !recovered.matches(kind, bound, effective))
            return message(activity, "Original or staged rule fields changed; discard the unfinished form before editing.")
        val content = column(activity)
        text(activity, content, "$family scope · local draft only. Empty or variable fields may broaden scope. Original flags, duration, query and operation are managed by the native editor; no rule is applied here.")
        val inputs = fields.mapIndexed { i, e ->
            val label = text(activity, content, e.label, true)
            val input = EditText(themed(activity)).apply { setText(recovered?.rows?.singleOrNull()?.getOrNull(i) ?: effective[e.key].orEmpty()); filters = arrayOf(InputFilter.LengthFilter(AnEditorModel.MAX_TEXT)); isEnabled = e.preference.isEnabled && e.preference.isSelectable; content.addView(this) }
            labelInput(label, input)
            e to input
        }
        val sample = EditText(themed(activity)).apply { hint = "Other rule: literal app name (optional)"; filters = arrayOf(InputFilter.LengthFilter(512)); content.addView(this) }
        val report = text(activity, content, "")
        inputs.forEach { (_, input) -> input.addTextChangedListener(watcher {
            val row = inputs.map { it.second.text.toString() }
            if (row == fields.map { effective[it.key].orEmpty() }) drafts.discardForm(kind)
            else if (!drafts.keepForm(AnDraftSession.FormDraft(kind, bound, effective, listOf(row), fields.size)))
                report.text = "Unfinished rule exceeds draft bounds."
        }) }
        button(activity, content, "Inspect possible overlap") {
            val app = inputs.firstOrNull { it.first.preference === dynamicText(activity, inventory, 2131755842)?.preference || it.first.key == "App" }?.second?.text?.toString()
            report.text = AnAuthoringTools.scopeOverlap(app, sample.text.toString()).description + " Native regex, inverted, priority, package and other conditions are not evaluated; this does not inspect saved rules."
        }
        val dialog = builder(activity).setTitle("$family rule draft").setView(scroll(activity, content)).setNegativeButton("Discard") { _, _ -> drafts.discardForm(kind); refresh() }.setPositiveButton("Stage rule fields", null).create()
        preserveOnBack(dialog, refresh)
        dialog.show(); dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val changes = inputs.filter { (e, input) -> input.text.toString() != (existing[e.key]?.draft ?: baseline[e.key].orEmpty()) }.map { (e,input) -> e to input.text.toString() }
            val live = currentText(activity)
            val liveEntries = entries(activity.preferenceScreen ?: return@setOnClickListener)
            // An unchanged member of a composite rule is still part of its scope; do not stage against a stale scope.
            val stable = liveDraftOwner(activity, drafts) && unchangedEffective(drafts, effective, baseline) && fields.all { live.containsKey(it.key) && live[it.key] == baseline[it.key] && liveEntries?.singleOrNull { e -> e.key == it.key }?.preference === it.preference }
            if (stable && stageBound(activity, drafts, baseline, changes)) { drafts.discardForm(kind); dialog.dismiss(); refresh() }
            else report.text = "Original rule fields changed or draft limit reached; no changes staged."
        }
    }
    private fun queryConfig(activity: PreferenceActivity): Pair<String, Boolean>? = try {
        check(AnEditorModel.family(activity.javaClass.name) == "Query" && AnDraftLifecycle.isResumed(activity))
        val inventory = entries(activity.preferenceScreen ?: error("missing native hierarchy")) ?: error("invalid hierarchy")
        val marker = inventory.single { it.key == "TextNames" }.preference as EditTextPreference
        val json = inventory.single { it.key == "GetAsJson" }.preference as CheckBoxPreference
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        check(marker.javaClass == EditTextPreference::class.java && json.javaClass == CheckBoxPreference::class.java)
        check(prefs.contains("TextNames") && prefs.contains("GetAsJson"))
        val selector = prefs.getString("TextNames", null) ?: error("missing selector")
        val enabled = prefs.getBoolean("GetAsJson", false)
        check(selector.length == 40 && marker.text == selector && json.isChecked == enabled)
        selector to enabled
    } catch (_: Exception) { null }

    private fun storedRules(activity: PreferenceActivity, health: AnHealth) {
        val content = column(activity)
        val family = AnEditorModel.family(activity.javaClass.name)
        text(activity, content, "Saved Block rule scope and conflict inspection", true)
        text(activity, content, "Original v3 Block database, read only. Exact-key lookup detects duplicates and inconsistent flags. Compare a synthetic notification against the stored predicates; never execute a rule or regex. Unsupported expressions remain unknown. Snooze selects current or already-snoozed notifications at execution time; there is no Snooze catalog in this database.")
        fun sampleField(label: String, limit: Int) = EditText(themed(activity)).apply { hint = label; setSingleLine(true); filters = arrayOf(InputFilter.LengthFilter(limit)); content.addView(this) }
        val input = sampleField("Literal Android package, e.g. com.example.app",255)
        val title = sampleField("Synthetic title (blank = not supplied)",2048)
        val body = sampleField("Synthetic text (blank = not supplied)",2048)
        val id = sampleField("Synthetic integer notification ID (optional)",11)
        val priority = sampleField("Synthetic priority -2 to 2 (optional)",2)
        val nativeReport = text(activity, content, "")
        fun refreshNative() {
            val native = health.snapshot()
            nativeReport.text = if (!native.ruleObserverReady) "Native stored-rule/Snooze observer unavailable." else native.ruleObservations.joinToString("\n") {
                "${it.boundary.label}: ${it.accepted} true, ${it.rejected} false, ${it.unknown} unavailable."
            } + "\nProcess-local invocation counts only; not sample-specific and not proof of downstream effects."
        }
        refreshNative()
        button(activity, content, "Refresh native rule observations") { refreshNative() }
        val report = text(activity, content, "Enter the package to inspect. For Snooze, enter a sample that the proposed action would select; this does not resolve Tasker variables or prove that selection.")
        lateinit var panel: AlertDialog
        fun inputs() = listOf(input,title,body,id,priority).map { it.text.toString() }
        fun inspect(exact: Boolean, compare: Boolean = false) {
            val fields = inputs()
            val pkg = fields[0]
            if (!AnBlockRuleInspection.literalPackage(pkg)) { report.text = "Enter one literal package, not a variable, app label, regex or list."; return }
            val sample = if (!compare) null else {
                val number = fields[3].toIntOrNull(); val level = fields[4].toIntOrNull()
                if (fields[3].isNotEmpty() && number == null || fields[4].isNotEmpty() && (level == null || level !in -2..2)) { report.text = "Use a valid integer ID and priority -2 to 2."; return }
                AnBlockRuleInspection.Sample(fields[1].takeIf { it.isNotEmpty() },fields[2].takeIf { it.isNotEmpty() },number,level)
            }
            report.text = "Inspecting original read-only database…"
            if (!AnBlockRuleInspection.request(activity, pkg, exact, sample) { _, result ->
                    if (panel.isShowing && inputs() == fields) report.text = when (result.status) {
                        AnBlockRuleInspection.Status.UNAVAILABLE -> "Stored rule inspection unavailable; no conclusion about conflicts."
                        AnBlockRuleInspection.Status.TIMED_OUT -> "Inspection timed out; no conclusion about conflicts."
                        else -> buildString {
                            append("${if (result.status == AnBlockRuleInspection.Status.TRUNCATED) "Partial result (first 64)" else "Completed bounded ${if (exact) "exact-key lookup" else "global scan"}"}: ${result.examined} rows.\n")
                            append("Exact stored key: ${result.exactBlocked} active, ${result.exactUnblocked} inactive, ${result.exactUnknown} unknown flag.\n")
                            append("Exact-key rows with additional stored restrictions: ${result.exactConstrained}; empty or unknown package keys in sample: ${result.emptyOrUnknownKey}.\n")
                            if (exact) append("${result.impact.description}. An inactive flag is not an allow rule.\n") else append("Global sample only; use exact-key inspection to establish presence or absence.\n")
                            if (compare) {
                                result.predicates?.let { append("Title: ${it.title}; text: ${it.text}; ID: ${it.id}; priority: ${it.priority}.\n") }
                                append(result.witness.label + ".\n")
                                if (family == "Snooze") append(if (result.witness == AnBlockRuleInspection.Witness.MATCH) "Potential Block/Snooze overlap IF the Snooze action selects this same sample. " else "No broader Snooze overlap conclusion. ")
                                append("This is a bounded synthetic comparison, not a live decision, stored Tasker action enumeration, or proof of runtime effects.")
                            }
                        }
                    }
                }) report.text = "Inspection refused: foreground editor or request slot unavailable."
        }
        button(activity, content, "Inspect exact package rule") { inspect(true) }
        button(activity, content, "Compare synthetic sample") { inspect(true, true) }
        button(activity, content, "Inspect bounded global sample") { inspect(false) }
        panel = builder(activity).setTitle("Stored Block rule keys").setView(scroll(activity, content)).setPositiveButton("Close", null).create()
        panel.show()
    }
    private fun filterSample(activity: PreferenceActivity, family: String, entries: List<Entry>, drafts: AnDraftSession) {
        val content = column(activity)
        text(activity, content, "Synthetic samples only. Literal estimates are not native match traces. Regex is syntax-checked, never executed here; variables remain unresolved.")
        val current = currentText(activity)
        val pending = drafts.snapshot().associateBy { it.key }
        fun read(key: String): String {
            val staged = pending[key]
            if (staged != null && drafts.state(staged, current) == AnDraftSession.State.PENDING) return staged.draft
            return entries.singleOrNull { it.key == key }?.preference?.let(::value).orEmpty()
        }
        fun flag(key: String) = (entries.singleOrNull { it.key == key }?.preference as? CheckBoxPreference)?.isChecked == true
        text(activity, content, "Uses staged text when its original value is unchanged, and current original flags. Unfinished forms and stale drafts are not simulated.")
        val filters = if (family == "Query") listOf("App name" to "QueryAppName", "Package" to "QueryAppPackage", "Title" to "QueryTitle", "Text" to "QueryText") else
            listOf("App name" to "App", "Package" to "PackageName", "Title" to "Title", "Text" to "Text", "Category" to "CategoryName", "Button" to "ButtonText")
        val inputs = filters.filter { (_, key) -> entries.any { it.key == key } }.map { (label, key) ->
            text(activity, content, "$label · configured ${read(key).take(160)}")
            key to EditText(themed(activity)).apply { hint = "Synthetic $label"; this.filters = arrayOf(InputFilter.LengthFilter(2048)); content.addView(this) }
        }
        val result = text(activity, content, "")
        button(activity, content, "Evaluate sample") {
            result.text = inputs.joinToString("\n") { (key, input) ->
                val suffix = when (key) { "PackageName" -> "Package"; "CategoryName" -> "CategoryName"; else -> key }
                val match = AnAuthoringTools.literalFilter(read(key), input.text.toString(), flag("Exact$suffix"), flag("Caseinsensitive$suffix"), flag("Invert$suffix"), flag("Regex$suffix") || family == "Query" && flag("UseRegex"))
                "$key: ${match.name}"
            } + "\nAggregate native decision: not observed. Other app/category/state filters may apply."
        }
        builder(activity).setTitle("Filter explanation").setView(scroll(activity, content)).setPositiveButton("Close", null).show()
    }
    private fun variableSuggestions(activity: PreferenceActivity, health: AnHealth) {
        val content = column(activity)
        text(activity, content, "Original editor variable suggestions, not observed Query outputs. No notification query is run.")
        val values = try {
            val owner = Class.forName("com.joaomgcd.common.tasker.PreferenceActivitySingle", false, activity.javaClass.classLoader)
            val method = owner.getDeclaredMethod("getRelevantVariableListToShowInTag")
            check(method.returnType == Array<String>::class.java)
            (method.invoke(activity) as? Array<*>)?.filterIsInstance<String>()?.take(256).orEmpty()
        } catch (_: Throwable) { emptyList() }
        val snapshot = health.snapshot()
        val observed = snapshot.query
        text(activity, content, observed?.let { "Most recent observed process-wide Query output: ${it.fields} map entries; ${it.scalar} scalar, ${it.array} array/list, ${it.other} other${if (it.truncated) " (first 256 inspected)" else ""}. Only fixed APK-proven variable names and counts retained; not attributed to this action." } ?: "No native Query output observed yet.")
        observed?.known?.forEach { output ->
            val label = if (output.name == "anjson") "%anjson" else "%${output.name}(<index>)"
            text(activity, content, "$label · ${output.entries} observed entries (${output.scalar} scalar, ${output.array} array/list, ${output.other} other)")
        }
        val selection = snapshot.querySelection
        if (selection != null) {
            text(activity, content, "Native Query selection · candidates ${selection.candidates ?: "unknown"} · selected ${selection.selected ?: "unknown"} · excluded ${selection.excluded ?: "unknown"}", true)
            text(activity, content, "Filtering enabled: ${selection.filtering ?: "unknown"}; configured criteria: ${selection.criteria.joinToString { it.name }.ifEmpty { "none observed" }}. Group-context rejections: ${selection.groupRejected ?: "unknown"}.")
            text(activity, content, if (selection.complete && selection.boundToOutput) "Exact stored selection and stable membership bound to this serialization." else "Incomplete selection witness; exclusion attribution unavailable.")
        } else text(activity, content, "No current selection witness bound to this Query output.")
        val provenance = snapshot.queryProvenance
        if (provenance != null) {
            text(activity, content, "Native serializer routes observed during the most recent Query", true)
            for (route in provenance.routes) {
                text(activity, content, "${route.route.description} · ${route.successfulCalls} normal returns · ${route.unavailable} unavailable/exception${route.inputElements?.let { " · $it input elements" } ?: ""}")
                if (route.route == AnQueryTrace.Route.JSON) text(activity, content, if (route.outputIdentityConfirmed) "Encoder result is the same object in the final %anjson entry." else "Final JSON assignment not identity-confirmed.")
                else if (route.route != AnQueryTrace.Route.INTERNAL_ACTIONS) text(activity, content, "${route.sourceMatchedCalls} calls received the identical native extraction-getter array. Remaining calls have no source identity proof. ${route.selectedSourceCalls} bound to selected notifications; ${route.customMappingCalls} custom mapping observations.")
            }
            text(activity, content, "JSON selection identity: ${provenance.jsonSelectionBound}; internal-action list identity: ${provenance.internalActionListBound}; internal builds: ${provenance.internalBuildCalls}; unbound custom mappings: ${provenance.customUnknownCalls}.")
            if (provenance.routes.isEmpty()) text(activity, content, "No allowlisted serializer route observed in this invocation.")
            if (provenance.truncated) text(activity, content, "Route observation limited to 64 calls.")
            text(activity, content, "Input counts are not returned-variable counts. Getter identity establishes the native extraction route, not the origin of every element. JSON assignment identity does not establish JSON contents, extras or redaction state.")
        } else text(activity, content, "Native serializer route observation unavailable or not yet captured.")
        snapshot.queryFields?.let { fields ->
            text(activity, content, "Per-field native Android source attribution", true)
            text(activity, content, "${fields.rows.count { it.state == AnQueryFieldTrace.State.CONFIRMED }} / ${fields.rows.size} observed fields or elements identity-confirmed; ${fields.unattributedMapEntries ?: "unknown"} map entries unattributed. ${if(fields.truncated) "Bound exceeded; definitive assignments refused." else ""}")
            fields.rows.take(128).forEach { row ->
                val label = if(row.route == "CUSTOM_INDEX") "Custom output element ${row.element}" else "%${row.variable}${row.element?.let { "[$it]" } ?: ""}"
                text(activity, content, "Notification ${row.notification} · $label · ${row.route} · ${row.state.name} · ${row.assignments} assignments\n${row.getter} → ${row.androidSource}\nObserved branch: ${row.branch.name}")
                row.nested?.let { nested ->
                    text(activity,content,"Nested native extras: ${nested.leaves.count { it.confirmed }} / ${nested.leaves.size} primitive leaves confirmed at native Gson output; ${nested.excludedRootEntries} root entries excluded. Ordinal paths only.")
                    nested.leaves.take(32).forEach { leaf -> text(activity,content,"${leaf.path} · ${leaf.kind.name} · ${if(leaf.confirmed) "CONFIRMED" else "UNKNOWN"}") }
                    if(nested.leaves.size>32) text(activity,content,"First 32 nested leaves shown.")
                }
            }
            if(fields.rows.size > 128) text(activity,content,"First 128 observed rows shown.")
            text(activity,content,"Source families describe the reviewed APK. Observed branch labels require the exact getter, source object and serialized result identity. Cache hits do not establish cache population; transformed or ambiguous paths remain unknown. View identities and notification values are not retained.")
        } ?: text(activity,content,"Per-field provenance unavailable without a stable native selection and observer set.")
        if (observed != null) text(activity, content, "Output values, JSON contents and user-defined variable names are intentionally not captured. Absence from this bounded sample is not evidence that a variable was never returned.")
        if (values.isEmpty()) text(activity, content, "No native suggestions available.")
        else values.forEach { text(activity, content, it.take(160)) }
        builder(activity).setTitle("Tasker variables").setView(scroll(activity, content)).setPositiveButton("Close", null).show()
    }
    private fun queryPreviewPanel(activity: PreferenceActivity, health: AnHealth) {
        val content=column(activity)
        val capture=health.queryPreview
        fun tree(node: AnJsonPreview.Node, path: List<AnJsonPreview.Node>) {
            // Refresh expiry before opening any stored tree node; no arbitrary names or values exist here.
            val snap=capture.snapshot()
            val root=snap.shape?.root
            if(snap.state != AnQueryPreviewCapture.State.READY || root == null || path.firstOrNull() !== root)
                return message(activity,"The one-shot redacted tree expired or was cleared. Refresh the preview.")
            val branch=column(activity)
            text(activity,branch,path.joinToString(" / ") { it.label },true)
            text(activity,branch,"${node.kind.name} · ${node.children.size} children. Values and unrecognized keys are omitted. Structure alone is not Android leaf-source attribution.")
            for(child in node.children) {
                if(child.children.isEmpty()) text(activity,branch,"${child.label} · ${child.kind.name}")
                else button(activity,branch,"${child.label} · ${child.kind.name} (${child.children.size})") { tree(child,path+child) }
            }
            builder(activity).setTitle("Redacted JSON structure").setView(scroll(activity,branch)).setPositiveButton("Back",null).show()
        }
        fun refresh() {
            content.removeAllViews()
            val snap=capture.snapshot()
            text(activity,content,"Capture only a disposable Query with a fresh, unique native Text Names selector and Get As JSON enabled. The selector is not a Tasker task ID; do not copy it to another action. Save the original Query and run it manually. The original successful result must contain the exact selector before the 60-second execution window starts. Unrelated Query invocations cannot consume it. Prepared selectors and pending Save expire after 15 minutes; process death clears capture. No notification contents or arbitrary JSON keys are retained.")
            text(activity,content,"Capture: ${snap.state.name}",true)
            snap.shape?.let { result ->
                if(result.failure != null) text(activity,content,"Structure unavailable: ${result.failure.name}. No partial parse retained.")
                else result.root?.let { root ->
                    text(activity,content,"${result.nodes} redacted structure nodes. Known top-level variable labels are names, not proof of individual leaf ancestry.")
                    button(activity,content,"Open redacted JSON tree") { tree(root,listOf(root)) }
                }
            }
            snap.selector?.let { selector ->
                text(activity,content,"Set the original Text Names field to exactly this selector, without %, and enable Get As JSON. Do not reuse in other actions.")
                text(activity,content,selector,true).setTextIsSelectable(true)
            }
            button(activity,content,"Generate disposable Query selector") {
                if(capture.prepare()==null) message(activity,"A capture is already armed or running.")
                refresh()
            }.isEnabled=snap.state !in setOf(AnQueryPreviewCapture.State.WAITING_SAVE,AnQueryPreviewCapture.State.ARMED,AnQueryPreviewCapture.State.RUNNING)
            button(activity,content,"Bind selected Query to original Save") {
                val native=queryConfig(activity)
                val marker=native?.first
                val json=native?.second==true
                builder(activity).setTitle("Observe this disposable native Query?").setMessage("Use this selector only in this Query. It uses the original Text Names output mapping; the JSON branch bypasses custom text mapping. Save and run the original task manually. No Query is launched here.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Arm") { _,_ ->
                        val fresh=queryConfig(activity)
                        val liveMarker=fresh?.first
                        val liveJson=fresh?.second==true
                        if(marker!=liveMarker || !json || !liveJson || !capture.arm(activity,liveMarker,liveJson)) message(activity,"Native Text Names and Get As JSON must match the prepared selector. No capture armed.")
                        else AnDraftLifecycle.invalidateNativeResult(activity)
                        refresh()
                    }.show()
            }.isEnabled = snap.state==AnQueryPreviewCapture.State.PREPARED
            button(activity,content,"Refresh capture") { refresh() }
            button(activity,content,"Clear capture") { capture.clear(); refresh() }
        }
        refresh(); builder(activity).setTitle("Native Query JSON preview").setView(scroll(activity,content)).setPositiveButton("Close",null).show()
    }
    private fun timelinePanel(activity: PreferenceActivity, health: AnHealth) {
        val content=column(activity)
        var filter: AnDiagnosticTimeline.Kind?=null
        fun refresh() {
            content.removeAllViews(); val snap=health.timeline.snapshot()
            text(activity,content,"Optional process-local event timeline. Off by default; records fixed event kinds and elapsed time only, never notification identity, values or action arguments. At most 256 observations; 15-minute retention, cleared on disable or process death.")
            text(activity,content,"${if(snap.enabled) "Enabled" else "Disabled"} · ${snap.events.size} retained · ${snap.evicted} capacity evictions",true)
            button(activity,content,if(snap.enabled) "Disable and purge timeline" else "Enable metadata timeline") {
                if(snap.enabled) { health.timeline.enable(false); refresh() }
                else builder(activity).setMessage("Enable volatile diagnostic event kinds and times? No contents or identifiers will be recorded.").setNegativeButton("Cancel",null).setPositiveButton("Enable") { _,_ -> health.timeline.enable(true); refresh() }.show()
            }
            button(activity,content,"Clear timeline") { health.timeline.clear(); refresh() }
            button(activity,content,"Refresh timeline") { refresh() }
            button(activity,content,"Export redacted timeline") {
                val selectedFilter = filter
                builder(activity).setTitle("Export diagnostic metadata?")
                    .setMessage("Only retained matching event kinds, elapsed times and counts will be shared. No notification content, identifiers or action arguments. Choose the destination yourself; it may retain the exported report. No automatic upload or clipboard copy.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Choose destination") { _,_ ->
                        if (!exportTimeline(activity,health.timeline,selectedFilter)) message(activity,"No current exportable events or destination unavailable.")
                    }.show()
            }.isEnabled = snap.enabled && snap.events.any { filter == null || it.kind == filter }
            button(activity,content,"All event kinds") { filter=null; refresh() }
            snap.events.map { it.kind }.distinct().forEach { kind -> button(activity,content,"Filter · ${kind.name}") { filter=kind; refresh() } }
            text(activity,content,"${filter?.name ?: "All kinds"} · newest first",true)
            snap.events.filter { filter==null || it.kind==filter }.asReversed().take(128).forEach { text(activity,content,"${it.elapsed} ms since boot · ${it.kind.name}") }
            text(activity,content,"Up to 128 newest matching events shown; counts are callback observations, not delivery or unique notification counts.")
        }
        refresh(); builder(activity).setTitle("Volatile diagnostics timeline").setView(scroll(activity,content)).setPositiveButton("Close",null).show()
    }
    /** Called only from explicit confirmation in the resumed editor. No direct destination or network IO. */
    internal fun exportTimeline(activity: PreferenceActivity, timeline: AnDiagnosticTimeline, filter: AnDiagnosticTimeline.Kind?): Boolean {
        if (activity.isFinishing || activity.isDestroyed || !AnDraftLifecycle.isResumed(activity)) return false
        val report = timeline.export(filter) ?: return false
        return try {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,report)
            activity.startActivity(Intent.createChooser(send,"Export AutoNotification diagnostics"))
            true // chooser launch only, not proof of export completion
        } catch (_: Exception) { false }
    }
    private fun metadataPreview(activity: PreferenceActivity, result: AnListenerInspection.Result) {
        if (!result.available) return message(activity, "Listener snapshot unavailable; no data collected.")
        val content = column(activity)
        text(activity, content, "Explicit snapshot · ${result.rows.size} visible records${if (result.truncated) " (first 64)" else ""}. Metadata only; field presence does not establish unredacted content or a Tasker result. No actions executed.")
        if (result.rows.isEmpty()) text(activity, content, "No visible records in this snapshot.")
        fun presence(v: Boolean?) = when (v) { true -> "present (value not read)"; false -> "absent"; null -> "unknown" }
        for ((index,row) in result.rows.withIndex()) {
            text(activity, content, "${index+1}. ${row.pkg} · ID ${row.id}", true)
            text(activity, content, "Group summary: ${row.groupSummary} · Actions: ${row.actions} · Reply-capable among first 64: ${row.replyActions}\nExtra title: ${presence(row.titlePresent)} · text: ${presence(row.textPresent)} · expanded: ${presence(row.expandedPresent)}")
        }
        builder(activity).setTitle("Listener-visible metadata").setView(scroll(activity,content)).setPositiveButton("Close",null).show()
    }
    private fun diagnostics(activity: PreferenceActivity, health: AnHealth, inventory: List<Entry>) {
        val content = column(activity)
        val snap = health.snapshot()
        val manager = activity.getSystemService(NotificationManager::class.java)
        val component = ComponentName(activity.packageName, "com.joaomgcd.autonotification.service.ServiceNotificationIntercept")
        val access = try { Build.VERSION.SDK_INT >= 27 && manager?.isNotificationListenerAccessGranted(component) == true } catch (_: Exception) { false }
        text(activity, content, "Listener · ${snap.connection}; access granted: $access", true)
        button(activity,content,"Optional metadata timeline") { timelinePanel(activity,health) }
        text(activity, content, "Observed callbacks since hook activation: posted ${snap.posted}, removed ${snap.removed}, toast-type events ${snap.toasts}. Counts are not unique notifications. Intercept event-type gate: accepted ${snap.interceptMatched}, rejected ${snap.interceptRejected}. Action/reply type-gate returns: true ${snap.matched}, false ${snap.rejected}. These are not full filter matches or action delivery confirmations.")
        text(activity, content, "Native aggregate filter evaluations (process-wide, not unique notifications or per-task traces):")
        snap.filters.forEach { count -> text(activity, content, "${count.kind.name}: ${count.accepted} accepted · ${count.rejected} rejected") }
        text(activity, content, "Zero means no evaluation observed. It does not prove the hook ran. Acceptance is not execution or delivery. The last completed evaluation per family can include native required-condition outcomes. Unobserved conditions remain unknown.")
        for (detail in snap.filterDetails) {
            text(activity, content, "${detail.kind.name} · last native evaluation ${if (detail.accepted) "accepted" else "rejected"}", true)
            if (detail.comparisons.isEmpty()) text(activity, content, "No string comparison observed in this evaluation; other criteria or short-circuiting may apply.")
            for (count in detail.comparisons) text(activity, content, "${count.criterion.label}: ${count.accepted} true · ${count.rejected} false")
            for (gate in detail.gates) text(activity, content, "${gate.gate.label}: ${when (gate.outcome) {
                AnFilterTrace.Outcome.PASSED -> "passed"
                AnFilterTrace.Outcome.FAILED -> "failed"
                AnFilterTrace.Outcome.NOT_REQUIRED -> "not required"
                AnFilterTrace.Outcome.UNKNOWN -> "unknown / incomplete"
            }}")
            if (detail.inconsistent) text(activity, content, "Inconsistent or ambiguous gate evidence; no definitive explanation.")
            else if (!detail.accepted) {
                val reasons = detail.decisiveCriteria.map { it.label } + detail.decisiveGates.map { it.label } + if (detail.eventTypeRejected) listOf("Notification event type") else emptyList()
                text(activity, content, if (reasons.isEmpty()) "Rejection cause not established; another criterion, app-list alternative or unavailable trace may account for the result."
                    else "Definitive native failed required condition: ${reasons.joinToString()}. Other causes may be unobserved.")
            }
            if (detail.truncated) text(activity, content, "Partial comparison sample (limit 64 or incomplete helper result).")
        }
        if (snap.filterDetails.isNotEmpty()) text(activity, content, "Application-list alternatives are an OR gate. Rejection requires all observed alternatives to fail with a complete list witness. Other unclassified comparisons remain unknown. Only bounded outcome metadata is retained. Query uses a separate selection path, not this aggregate filter roster.")
        text(activity, content, "Native action/reply result diagnostics", true)
        if (!snap.actionObserverReady) text(activity, content, "Result observer unavailable; no execution conclusion.")
        else if (snap.actionResults.isEmpty()) text(activity, content, "Observer installed; no native result observed yet.")
        for (count in snap.actionResults) text(activity, content, "${count.boundary.label} · ${count.outcome.label}: ${count.count}")
        for (trace in snap.actionCorrelations) {
            text(activity, content, "${trace.boundary.label} · last invocation ${trace.outcome.label} · registry ${trace.registry.name} · reply helper ${trace.reply.name}")
            text(activity, content, "Identifier ${trace.identifier.name}; registered identifier ${trace.registeredIdentifier.name}; selected action ${trace.selectedAction.name}; origin ${trace.origin.slot?.name ?: "unknown"} (${trace.origin.evidence.name}); direct reply input ${trace.directReply.name}.")
            text(activity, content, "PendingIntent send ${trace.dispatch.name}; invocation bound: ${trace.dispatchBound}; remote-input Intent identity ${trace.remoteInput.name}. A send return is not target-app delivery or acknowledgement.")
        }
        text(activity, content, "Same-result identity correlates native wrapper/helper returns within one invocation only. Counts are native method returns or exceptions, not unique notifications, correlated filter decisions or downstream completion. No reply text, arguments, arbitrary error codes or messages retained. No action is invoked or retried here.")
        button(activity, content, "Inspect listener-visible metadata") {
            if (!AnListenerInspection.request(activity, ::metadataPreview)) message(activity, "Snapshot refused: active listener, access, foreground editor or request slot unavailable.")
        }.isEnabled = access && snap.connection == AnHealth.Connection.CONNECTED
        button(activity, content, "Open Android notification listener settings") { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        button(activity, content, "Request one listener rebind") {
            builder(activity).setTitle("Request listener recovery?").setMessage("Only if disconnected and access is already granted. No permission changes or event replay.")
                .setNegativeButton("Cancel", null).setPositiveButton("Request") { _, _ ->
                    val granted = try { Build.VERSION.SDK_INT >= 27 && manager?.isNotificationListenerAccessGranted(component) == true } catch (_: Exception) { false }
                    if (!health.authorizeRebind(true, granted)) message(activity, "Recovery refused: listener state, access or bounded retry policy.")
                    else try { NotificationListenerService.requestRebind(component); message(activity, "Rebind requested; connection result not yet known.") }
                    catch (_: Throwable) { message(activity, "Rebind request failed; original listener unchanged.") }
                }.show()
        }.isEnabled = access && snap.connection == AnHealth.Connection.DISCONNECTED
        val accessibility = try {
            activity.getSystemService(AccessibilityManager::class.java)?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)?.any {
                it.resolveInfo?.serviceInfo?.packageName == activity.packageName && it.resolveInfo?.serviceInfo?.name == "com.joaomgcd.autonotification.service.ServiceToastIntercept"
            }
        } catch (_: Exception) { null }
        text(activity, content, "Toast accessibility service: ${accessibility ?: "unknown"}. No toast text read; event count is a type observation only.")
        text(activity, content, "Effective channels · original app", true)
        val family = AnEditorModel.family(activity.javaClass.name)
        val requestedKey = if (family == "Table") "tableChannelId" else "NotificationChannelId"
        val requestedEntry = if (family == "Channels") dynamicText(activity, inventory, 2131755860) else inventory.singleOrNull { it.key == requestedKey }
        val requested = requestedEntry?.preference?.let(::value)
        if (!requested.isNullOrEmpty()) {
            val importance = inventory.singleOrNull { it.key == "NotificationChannelImportance" }?.preference?.let(::value)
            val observed = if (AnEditorModel.unresolved(requested)) null else try { manager?.getNotificationChannel(requested) } catch (_: Exception) { null }
            text(activity, content, "Requested channel: $requested · importance ${importance ?: "unspecified"}\nEffective: ${observed?.let { "importance ${it.importance}, sound ${it.sound != null}, vibration ${it.shouldVibrate()}, badge ${it.canShowBadge()}" } ?: "not observed"}. Existing user settings override requested behavior.")
        }
        val channels = try { manager?.notificationChannels?.take(128).orEmpty() } catch (_: Exception) { emptyList() }
        if (channels.isEmpty()) text(activity, content, "No channels visible to this process, or unavailable.")
        for (channel in channels) {
            button(activity, content, "${channel.name} · importance ${channel.importance} · sound ${channel.sound != null} · vibration ${channel.shouldVibrate()} · badge ${channel.canShowBadge()}") {
                activity.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, channel.id))
            }
        }
        text(activity, content, "Quick Settings · 40 original tile services", true)
        for (n in 1..40) {
            val row = snap.tiles[n - 1]
            val state = when (row?.state) { 0 -> "unavailable"; 1 -> "inactive"; 2 -> "active"; else -> "unknown" }
            text(activity, content, "Tile $n · ${if (row?.listening == true) state else "not observed listening"} · observed clicks ${row?.clicks ?: 0}")
        }
        text(activity, content, "Root not requested; no shell or privileged data access. SystemUI changes remain governed by the existing separate HTML setting.")
        builder(activity).setTitle("Runtime diagnostics").setView(scroll(activity, content)).setPositiveButton("Close", null).show()
    }
}
