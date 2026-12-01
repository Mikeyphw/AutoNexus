package io.github.mikeyphw.autonexus.autonotification

import java.util.ArrayDeque

import java.util.Locale

/** Closed editor roster from the exact 4.3.14 manifest; never infer an editor from an Intent. */
internal object AnEditorModel {
    const val PREFIX = "com.joaomgcd.autonotification.activity.ActivityConfig"
    val families = linkedMapOf(
        "Notify" to "Compose", "NotifyButtons" to "Buttons", "NotifyPublicVersionNotification" to "Public version",
        "NotificationInterceptTasker" to "Intercept", "NotificationInterceptTaskerEvent" to "Intercept event",
        "NotificationQuery" to "Query", "NotificationInterceptActions" to "Actions", "NotificationInterceptReply" to "Reply",
        "CancelNotification" to "Cancel", "NotificationTable" to "Table", "Channels" to "Channels",
        "Block" to "Block", "Snooze" to "Snooze", "Tile" to "Quick Settings", "InterceptToastEvent" to "Toasts",
        "MediaInfo" to "Media", "HideNotificationIcons" to "Icons", "ReplaceGmailNotifications" to "Gmail",
        "ConditionTasker" to "Condition", "ConditionTaskerEvent" to "Condition event")
    fun family(name: String): String? = if (name.startsWith(PREFIX)) families[name.removePrefix(PREFIX)] else null
    const val MAX_FIELDS = 512
    const val MAX_TEXT = 8192
    const val MAX_DRAFT_CHARS = 65536
    private val variable = Regex("%[A-Za-z][A-Za-z0-9_]*(?:\\([^\\r\\n)]{0,128}\\))?")
    fun unresolved(value: String) = variable.containsMatchIn(value)
    fun section(family: String, key: String): String {
        val k = key.lowercase(Locale.ROOT)
        if (family !in setOf("Compose", "Buttons", "Public version")) return family
        if (family == "Compose") {
            notifySections.entries.firstOrNull { key in it.value }?.let { return it.key }
            notifyNativeSections.entries.firstOrNull { group -> group.value.any { it.key == key } }?.let { return it.key }
        }
        return when {
            k.contains("channel") || k.contains("priority") || k.contains("visibility") || k.contains("persistent") || k.contains("timeout") || k.contains("group") || k.contains("publicversion") -> "Delivery"
            k.contains("media") || k.contains("messaging") -> "Conversation & media"
            k.contains("action") || k.contains("button") || k.contains("reply") || k.contains("command") || k.contains("url") || k.matches(Regex("b[1-5]")) -> "Actions"
            k.contains("icon") || k.contains("color") || k.contains("picture") || k.contains("sound") || k.contains("vibration") || k.contains("progress") || k.contains("led") || k.contains("image") || k.contains("size") -> "Appearance"
            k.contains("text") || k.contains("title") || k.contains("ticker") || k.contains("info") || k.contains("html") || k.contains("id") || k.contains("number") || k.contains("append") -> "Content"
            else -> "Advanced"
        }
    }
    /** Exact text roster of config_notify; other controls retain native click authority. */
    val notifySections = linkedMapOf(
        "Content" to listOf(
            "notificaitionid", "config_notification_title", "TitleExpanded", "config_notification_text",
            "TextExpanded", "config_notification_subtext", "config_notification_number", "config_notification_content_info",
            "config_notification_ticker", "ExtraInfo"),
        "Appearance" to listOf(
            "config_notification_icon", "StatusBarIconString", "StatusBarTextSize", "BackgroundColor",
            "config_notification_picture", "IconExpanded", "config_notification_led_on", "config_notification_led_off",
            "config_notification_max_progress", "config_notification_progress", "SoundPath", "config_notification_vibration"),
        "Actions" to listOf(
            "config_notification_url", "config_notification_command", "config_notification_action", "config_notification_action_on_dismiss",
            "DismissOnTouchVariable", "ShareButtonsVariable", "config_notification_action_button1", "config_notification_action_label1",
            "ActionIconString1", "config_notification_action_button2", "config_notification_action_label2", "ActionIconString2",
            "config_notification_action_button3", "config_notification_action_label3", "ActionIconString3", "config_notification_action_button4",
            "config_notification_action_label4", "ActionIconString4", "config_notification_action_button5", "config_notification_action_label5",
            "ActionIconString5", "ReplyAction", "ReplyLabel", "ReplyChoices"),
        "Delivery" to listOf(
            "PersistentVariable", "Timeout", "PriorityVariable", "PublicVersion",
            "Time", "TimeFormat", "NotificationChannelId", "NotificationChannelName",
            "NotificationChannelDescription", "GroupKey", "IsGroupVariable"),
        "Conversation & media" to listOf(
            "MediaTrack", "MediaAlbum", "MediaArtist", "MediaIcon",
            "MediaPlaybackState", "MediaPosition", "MediaDuration", "MediaPlayCommand",
            "MediaPauseCommand", "MediaPreviousCommand", "MediaNextCommand", "MessagingPersonNames",
            "MessagingPersonIcons", "MessagingPersonBot", "MessagingPersonImportant", "MessagingPersonUri",
            "MessagingTexts", "MessagingImages", "MessagingOwnName", "MessagingOwnIcon",
            "MessagingSeparator"))
    /** Exact non-text roster from config_notify. All operations remain owned by native controls. */
    data class NativeControl(val key: String, val widget: String, val resourceId: Int? = null)
    private fun controls(widget: String, vararg keys: String) = keys.map { NativeControl(it, widget) }
    val notifyNativeSections = linkedMapOf(
        "Content" to controls("CheckBoxPreference", "UpdateNotification", "AppendTexts", "UseHTML"),
        "Appearance" to (controls("CheckBoxPreference", "Colorize", "SkipPictureCache", "config_notification_indeterminate_progress") +
            controls("ListPreference", "BadgeType", "config_notification_led_color") +
            controls("com.joaomgcd.systemicons.SystemIconPreference", "preferenceScreen") + controls("RingtonePreference", "notificaitionsound")),
        "Actions" to (controls("CheckBoxPreference", "config_notification_dismiss_on_touch", "config_notification_action_share",
            "Button1UnlockScreen", "Button2UnlockScreen", "Button3UnlockScreen", "Button4UnlockScreen", "Button5UnlockScreen") +
            controls("com.joaomgcd.systemicons.SystemIconPreference", "config_action_1_icon", "config_action_2_icon", "config_action_3_icon", "config_action_4_icon", "config_action_5_icon")),
        "Delivery" to (controls("CheckBoxPreference", "config_notification_persistent", "UseChronometer", "ChronometerCountDown",
            "NotificationChannelBypassDnd", "NotificationChannelShowBadge", "IsGroupSummary", "PhoneOnly") +
            controls("ListPreference", "config_notification_priority", "Visibility", "NotificationChannelImportance", "GroupAlertBehaviour") +
            controls("Preference", "PublicVersionclear", "configure_notification_channel")),
        "Conversation & media" to controls("CheckBoxPreference", "MediaLayout"))
    /** Exact legacy XML leaf rosters; no new Tasker keys and no independent filter execution. */
    data class FilterEditorSpec(val text: List<String>, val controls: List<NativeControl>)
    val filterEditors = linkedMapOf(
        "Intercept" to FilterEditorSpec(listOf("Id", "App", "PackageName", "Title", "Text", "CategoryName", "TextNames", "BigTextNames", "ImageNames", "BigImageNames"),
            controls("CheckBoxPreference", "InterceptEventBehaviour", "HasReplyAction", "HasMediaSession", "ExactApp", "CaseinsensitiveApp", "RegexApp", "InvertApp", "ExactPackage", "CaseinsensitivePackage", "RegexPackage", "InvertPackage", "ExactTitle", "CaseinsensitiveTitle", "RegexTitle", "InvertTitle", "ExactText", "CaseinsensitiveText", "RegexText", "InvertText", "ExactCategoryName", "CaseinsensitiveCategoryName", "RegexCategoryName", "InvertCategoryName", "AllFields") +
            controls("Preference", "config_fill_from_last", "Osetings_open_system_prefs") +
            controls("ListPreference", "Type", "InterceptPersistent") +
            controls("MultiSelectListPreference", "InterceptApps")),
        "Intercept event" to FilterEditorSpec(listOf("Id", "App", "PackageName", "Title", "Text", "CategoryName", "TextNames", "BigTextNames", "ImageNames", "BigImageNames"),
            controls("Preference", "config_fill_from_last", "Osetings_open_system_prefs") +
            controls("ListPreference", "Type", "InterceptPersistent") +
            controls("MultiSelectListPreference", "CancelReason", "CategoryImportance", "InterceptApps") +
            controls("CheckBoxPreference", "HasReplyAction", "HasMediaSession", "IgnoreGroupSummary", "ExactApp", "CaseinsensitiveApp", "RegexApp", "InvertApp", "ExactPackage", "CaseinsensitivePackage", "RegexPackage", "InvertPackage", "ExactTitle", "CaseinsensitiveTitle", "RegexTitle", "InvertTitle", "ExactText", "CaseinsensitiveText", "RegexText", "InvertText", "ExactCategoryName", "CaseinsensitiveCategoryName", "RegexCategoryName", "InvertCategoryName", "AllFields")),
        "Actions" to FilterEditorSpec(listOf("ButtonText", "App", "PackageName", "Title", "Text", "InterceptActionId"),
            controls("MultiSelectListPreference", "InterceptApps") +
            controls("CheckBoxPreference", "ExactButtonText", "CaseinsensitiveButtonText", "RegexButtonText", "InvertButtonText", "ExactApp", "CaseinsensitiveApp", "RegexApp", "InvertApp", "ExactPackage", "CaseinsensitivePackage", "RegexPackage", "InvertPackage", "ExactTitle", "CaseinsensitiveTitle", "RegexTitle", "InvertTitle", "ExactText", "CaseinsensitiveText", "RegexText", "InvertText")),
        "Reply" to FilterEditorSpec(listOf("ReplyText", "App", "PackageName", "Title", "Text", "InterceptActionId"),
            controls("MultiSelectListPreference", "InterceptApps") +
            controls("CheckBoxPreference", "ExactApp", "CaseinsensitiveApp", "RegexApp", "InvertApp", "ExactPackage", "CaseinsensitivePackage", "RegexPackage", "InvertPackage", "ExactTitle", "CaseinsensitiveTitle", "RegexTitle", "InvertTitle", "ExactText", "CaseinsensitiveText", "RegexText", "InvertText", "CancelBeforeReplying")),
        "Query" to FilterEditorSpec(listOf("QueryAppName", "QueryAppPackage", "QueryTitle", "QueryText", "QueryAnyMatch", "TextNames", "BigTextNames", "ImageNames", "BigImageNames", "InternalActionsSmall", "InternalActionsBig"),
            controls("ListPreference", "InterceptPersistent") +
            controls("MultiSelectListPreference", "InterceptApps") +
            controls("CheckBoxPreference", "UseRegex", "HasReplyAction", "HasMediaSession", "SnoozedNotifications", "AllFields", "GetAsJson")),
        "Toasts" to FilterEditorSpec(listOf("App", "PackageName", "Text"),
            controls("MultiSelectListPreference", "InterceptApps") +
            controls("CheckBoxPreference", "ExactApp", "CaseinsensitiveApp", "RegexApp", "InvertApp", "ExactPackage", "CaseinsensitivePackage", "RegexPackage", "InvertPackage", "ExactText", "CaseinsensitiveText", "RegexText", "InvertText") +
            controls("Preference", "Osetings_open_system_prefs")),
        "Cancel" to FilterEditorSpec(listOf("notificaitionid", "App", "PackageName", "Title", "Text", "OtherId", "OtherPackage", "OtherTag"),
            controls("CheckBoxPreference", "CancelAll", "CancelPersistent", "ExactApp", "CaseinsensitiveApp", "RegexApp", "InvertApp", "ExactPackage", "CaseinsensitivePackage", "RegexPackage", "InvertPackage", "ExactTitle", "CaseinsensitiveTitle", "RegexTitle", "InvertTitle", "ExactText", "CaseinsensitiveText", "RegexText", "InvertText") +
            controls("MultiSelectListPreference", "InterceptApps")))
    /** Exact config_notify_buttons XML leaf identities. The dynamic lists are kept as original raw
     * fields rather than guessing their separator, expansion or Tasker array semantics. */
    val buttonTextFields = listOf("StatusBarIconString", "StatusBarTextSize", "Images", "ColumnCount", "ButtonSize",
        "ButtonBackground", "TintImages", "ButtonPadding", "ButtonEnabled", "Texts", "TextColor", "TextSize", "Actions",
        "ActionPrefix", "config_notification_action_on_dismiss", "GroupKey", "IsGroupVariable", "notificaitionid",
        "NotificationChannelId", "config_notification_vibration", "BackgroundColor")
    val buttonNativeControls = controls("com.joaomgcd.systemicons.SystemIconPreference", "preferenceScreen") +
        controls("ListPreference", "Align", "GroupAlertBehaviour", "config_notification_priority") +
        controls("CheckBoxPreference", "SingleRowCollapsed", "config_notification_persistent") + controls("RingtonePreference", "notificaitionsound")
    val indexedActionFields = (1..5).flatMap { i -> listOf("config_notification_action_label$i", "config_notification_action_button$i", "ActionIconString$i") }
    /** Resource identity, not guessed serialized keys, for dynamic native action fields. */
    val dynamicEditorResources = mapOf(
        "Channels" to listOf(2131755856, 2131755858, 2131755860, 2131755862, 2131755864),
        "Quick Settings" to listOf(2131755950, 2131755952, 2131755954, 2131755956, 2131755959, 2131755961, 2131755963, 2131755965))
    fun nativeWidgetClass(widget: String) = if ('.' in widget) widget else "android.preference.$widget"
    const val IMPORT_HEADER = "AutoNexus Notify text v1"
    val notifyPresets = linkedMapOf(
        "Tasker title and message" to "$IMPORT_HEADER\nconfig_notification_title=%title\nconfig_notification_text=%message",
        "HTML example (enable Use HTML natively)" to "$IMPORT_HEADER\nconfig_notification_title=<b>%title</b>\nconfig_notification_text=<i>%message</i>")
    /** Strict line-oriented text only; no files, arbitrary keys, native flags, action invocation or parser coercion. */
    fun parseNotifyImport(raw: String): Map<String, String>? {
        if (raw.length > MAX_DRAFT_CHARS || '\u0000' in raw) return null
        val lines = raw.split('\n').map { it.removeSuffix("\r") }
        if (lines.firstOrNull() != IMPORT_HEADER || lines.size > 80) return null
        val roster = notifySections.values.flatten().toSet()
        val result = linkedMapOf<String,String>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val pos = line.indexOf('='); if (pos <= 0) return null
            val key = line.substring(0,pos)
            if (key !in roster || key in result) return null
            val encoded = line.substring(pos+1)
            val value = StringBuilder(); var i = 0
            while (i < encoded.length) {
                val c = encoded[i++]
                if (c == '\r') return null
                if (c != '\\') value.append(c)
                else {
                    if (i >= encoded.length) return null
                    value.append(when(encoded[i++]) { 'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; '\\' -> '\\'; else -> return null })
                }
                if (value.length > MAX_TEXT) return null
            }
            result[key] = value.toString()
        }
        return result.takeIf { it.isNotEmpty() }
    }
    /** Literal validation is advisory. Never resolve Tasker variables, execute regexes or rewrite values. */
    fun warnings(key: String, value: String): List<String> {
        if (value.length > MAX_TEXT) return listOf("Value exceeds enhanced editor limit; use original editor")
        if (unresolved(value)) return listOf("Tasker variable unresolved until execution")
        if (value.isEmpty()) return emptyList()
        val k = key.lowercase(Locale.ROOT)
        return buildList {
            if (k in setOf("backgroundcolor", "textcolor", "buttonbackground", "config_notification_led_color") &&
                !Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?").matches(value) &&
                value.lowercase(Locale.ROOT) !in setOf("black", "white", "red", "green", "blue", "transparent")) add("Color may not be accepted by the original editor")
            if (k == "timeout" && (value.toLongOrNull()?.let { it < 0 } != false)) add("Timeout is not a nonnegative literal number")
        }
    }
    fun buttonRows(values: Map<String, String>): List<List<String>> = (1..5).map { i -> listOf(
        values["config_notification_action_label$i"].orEmpty(), values["config_notification_action_button$i"].orEmpty(),
        values["ActionIconString$i"].orEmpty()) }
    fun tileNumber(name: String): Int? {
        val prefix = "com.joaomgcd.autonotification.service.ServiceTile"
        if (!name.startsWith(prefix)) return null
        val raw = name.removePrefix(prefix)
        return raw.toIntOrNull()?.takeIf { it in 1..40 && it.toString() == raw }
    }
    /** Exact field identity, original baseline and no aliasing are required before applying a draft. */
    data class Change(val key: String, val original: String?, val draft: String)
    fun validateChanges(changes: List<Change>, current: Map<String, String?>): Boolean =
        changes.size <= MAX_FIELDS && changes.map { it.key }.toSet().size == changes.size &&
        changes.sumOf { it.draft.length.toLong() } <= MAX_DRAFT_CHARS && changes.all {
            it.key.isNotEmpty() && it.draft.length <= MAX_TEXT && current.containsKey(it.key) && current[it.key] == it.original
        }
}

/** Process-local staged text only. A native confirmation, not a setter, owns each field update. */
internal class AnDraftSession {
    enum class State { PENDING, APPLIED, STALE, MISSING }
    private val drafts = linkedMapOf<String, AnEditorModel.Change>()
    private var unfinished: AnEditorModel.Change? = null
    // An earlier deferred original result must not gain admission merely because drafts were cleared.
    private var edited = false
    fun hasEdited() = edited
    /** Linked native fields (e.g. Table cells, commands, columns). Native confirmation remains
     * individual, but a partial linked plan cannot be discarded or silently saved. */
    data class LinkedPlan(val changes: List<AnEditorModel.Change>, val witnesses: Map<String, String?>) {
        fun ready(current: Map<String, String?>) = changes.all { current.containsKey(it.key) && current[it.key] == it.draft } &&
            witnesses.all { (k, v) -> current.containsKey(k) && current[k] == v }
        fun unchanged(current: Map<String, String?>) = changes.all { current.containsKey(it.key) && current[it.key] == it.original }
        fun owns(key: String) = key in witnesses || changes.any { it.key == key }
    }
    private var linked: LinkedPlan? = null
    // A confirmed group is still provisional until the original Tasker result is returned.
    // Preserve its first baseline and latest confirmed value across subsequent groups.
    private var confirmed: LinkedPlan? = null
    private var restoring = false
    fun linkedPlan() = linked
    fun confirmedPlan() = confirmed
    private var nativeTransaction: AnNativeTransaction? = null
    fun nativeTransaction() = nativeTransaction
    fun startNativeTransaction(snapshot: Map<String, AnNativeTransaction.Field>): Boolean {
        if (nativeTransaction != null || hasChanges() || confirmed != null) return false
        nativeTransaction = AnNativeTransaction.start(snapshot) ?: return false
        edited = true; return true
    }
    fun clearNativeTransaction() { nativeTransaction = null }
    fun hasRecoveryState() = hasChanges() || confirmed != null || nativeTransaction != null
    private fun boundedPlan(plan: LinkedPlan): Boolean =
        plan.changes.size + plan.witnesses.size <= AnEditorModel.MAX_FIELDS &&
            plan.changes.map { it.key }.toSet().size == plan.changes.size &&
            plan.changes.none { it.key in plan.witnesses || it.key.isBlank() || it.key.length > 512 ||
                it.original == it.draft || (it.original?.length ?: 0) > AnEditorModel.MAX_TEXT || it.draft.length > AnEditorModel.MAX_TEXT } &&
            plan.witnesses.all { (k,v) -> k.isNotBlank() && k.length <= 512 && (v?.length ?: 0) <= AnEditorModel.MAX_TEXT } &&
            plan.changes.sumOf { it.key.length.toLong() + (it.original?.length ?: 0) + it.draft.length } +
                plan.witnesses.entries.sumOf { it.key.length.toLong() + (it.value?.length ?: 0) } <= AnEditorModel.MAX_DRAFT_CHARS
    private fun mergePlans(previous: LinkedPlan?, next: LinkedPlan): LinkedPlan? {
        val changes = previous?.changes.orEmpty().associateBy { it.key }.toMutableMap()
        val witnesses = previous?.witnesses.orEmpty().toMutableMap()
        for (change in next.changes) {
            val prior = changes[change.key]
            if (prior != null && prior.draft != change.original) return null
            if (witnesses.containsKey(change.key) && witnesses[change.key] != change.original) return null
            witnesses.remove(change.key)
            val original = if (prior != null) prior.original else change.original
            if (original == change.draft) changes.remove(change.key)
            else changes[change.key] = AnEditorModel.Change(change.key, original, change.draft)
        }
        for ((key, expected) in next.witnesses) {
            val change = changes[key]
            if (change != null) { if (change.draft != expected) return null }
            else if (witnesses.containsKey(key) && witnesses[key] != expected) return null
            else witnesses[key] = expected
        }
        return LinkedPlan(changes.values.toList(), witnesses).takeIf(::boundedPlan)
    }
    /** All accepted groups and the current linked group, not merely the latest form. */
    fun transactionPlan(): LinkedPlan? = linked?.let { mergePlans(confirmed, it) } ?: confirmed.takeIf { linked == null }
    fun transactionConsistent() = linked == null || transactionPlan() != null
    fun requestTransactionRestoration(current: Map<String, String?>): Boolean {
        if (confirmed == null || unfinished != null || form != null || imported != null || (linked == null && drafts.isNotEmpty())) return false
        val plan = transactionPlan() ?: return false
        if (plan.changes.any { !current.containsKey(it.key) || current[it.key] !in listOf(it.original, it.draft) } ||
            plan.witnesses.any { (k,v) -> !current.containsKey(k) || current[k] != v }) return false
        if (plan.changes.isEmpty()) { confirmed = null; linked = null; drafts.clear(); restoring = false; return true }
        // Transfer the entire journal to the existing native-dialog restoration path.
        // No SharedPreferences write is authorized by a matching value alone.
        linked = plan; confirmed = null; restoring = true
        drafts.clear(); plan.changes.filter { current[it.key] != it.draft }.forEach { drafts[it.key] = it }
        return true
    }
    fun restoringBaseline() = restoring
    /** Rollback is explicit and uses only original native confirmation, never a bulk setter. */
    fun requestRestoration(): Boolean {
        if (linked == null || unfinished != null || form != null || imported != null) return false
        restoring = true; return true
    }
    fun resumeConfirmation(): Boolean {
        if (!restoring || linked == null) return false
        restoring = false; return true
    }
    fun restorationComplete(current: Map<String, String?>): Boolean = restoring && linked?.unchanged(current) == true
    fun restorationPending(current: Map<String, String?>): List<AnEditorModel.Change> =
        if (!restoring) emptyList() else linked?.changes.orEmpty().filter { !current.containsKey(it.key) || current[it.key] != it.original }

    /** Freeze the complete staged set before the first native confirmation. A group can be
     * edited or discarded before confirmation starts, but not partially discarded afterwards.
     * Native preference validation and serialization still belong to the original app. */
    fun protectStagedGroup() {
        if (linked == null && drafts.isNotEmpty()) linked = LinkedPlan(drafts.values.toList(), emptyMap())
    }
    fun stageLinked(changes: List<AnEditorModel.Change>, witnesses: Map<String, String?>, current: Map<String, String?>): Boolean {
        if (linked != null || changes.isEmpty() || witnesses.size > 8 || changes.any { it.key in witnesses || it.original == it.draft } ||
            !AnEditorModel.validateChanges(changes, current) || witnesses.any { (k,v) -> !current.containsKey(k) || current[k] != v ||
                k.isBlank() || k.length > 512 || (v?.length ?: 0) > AnEditorModel.MAX_TEXT }) return false
        // Clearing an earlier staged field is part of the same in-memory transaction.
        val resets = drafts.values.filter { it.key in witnesses }.map { change ->
            if (change.original != witnesses[change.key] || change.original == null) return false
            AnEditorModel.Change(change.key, change.original, change.original)
        }
        // A Table/rule plan may be staged after ordinary fields. Protect every retained draft,
        // not just the new linked subset, and reject stale earlier drafts before mutating the session.
        val replaced = (changes + resets).map { it.key }.toSet()
        if (drafts.values.any { it.key !in replaced && state(it, current) != State.PENDING }) return false
        val next = prepareStage(changes + resets) ?: return false
        val plan = LinkedPlan(next.values.toList(), LinkedHashMap(witnesses))
        if (mergePlans(confirmed, plan) == null) return false
        commitStage(next); linked = plan; return true
    }
    /** Native finishWithTaskerIntent returns true even when warning/invalid-result UI defers completion.
     * Keep the plan until Activity destruction; allow another native Save only if every witness still agrees. */
    fun linkedReadyForNativeSave(current: Map<String, String?>): Boolean =
        linked?.let { !restoring && drafts.isEmpty() && unfinished == null && form == null && imported == null && it.ready(current) } == true

    /** Only non-sensitive navigation metadata is held in the in-memory session. Search text is never saved. */
    private var browseSection: String? = null
    private var browsePage = 0
    fun navigation() = browseSection to browsePage
    private val recent = ArrayDeque<String>()
    private val favorites = linkedSetOf<String>()
    private fun navigationKey(key: String) = key.isNotBlank() && key.length <= 512 && key.none { it.isISOControl() }
    fun recentFields(): List<String> = recent.toList()
    fun favoriteFields(): List<String> = favorites.toList()
    fun visitField(key: String) {
        if (!navigationKey(key)) return
        recent.remove(key); recent.addFirst(key)
        if (recent.size > 32) recent.removeLast()
    }
    fun toggleFavorite(key: String): Boolean {
        if (!navigationKey(key)) return false
        if (favorites.remove(key)) return true
        if (key !in recent || favorites.size >= 32) return false
        favorites.add(key); return true
    }
    fun navigate(section: String?, page: Int) {
        browseSection = section?.takeIf { it.length <= 64 }
        browsePage = page.coerceIn(0, AnEditorModel.MAX_FIELDS / 32)
    }
    fun nativeControlsAllowed(current: Map<String, String?>): Boolean {
        reconcile(current)
        return !hasChanges() || linkedReadyForNativeSave(current)
    }
    /** Explicit user decision: continue from the values already confirmed in native controls.
     * Never release a partially confirmed group or a stale dependency, and never undo native values. */
    fun acceptConfirmedBaseline(current: Map<String, String?>): Boolean {
        reconcile(current)
        if (!linkedReadyForNativeSave(current)) return false
        val merged = transactionPlan() ?: return false
        if (!merged.ready(current)) return false
        confirmed = merged.takeIf { it.changes.isNotEmpty() || it.witnesses.isNotEmpty() }
        linked = null
        return true
    }
    fun scratch() = unfinished
    /** Raw structured input is retained even when it cannot yet be serialized (e.g. a cell contains a separator). */
    enum class FormKind { TABLE, RULE, TABLE_STYLE, NOTIFY_SECTION, FILTER_SECTION, INDEXED_ACTIONS, BUTTON_SECTION, DYNAMIC_SECTION }
    data class FormDraft(val kind: FormKind, val native: Map<String, String?>, val effective: Map<String, String?>,
                         val rows: List<List<String>>, val columns: Int, val commandRows: List<List<String>>? = null, val scope: String? = null) {
        fun matches(kind: FormKind, native: Map<String, String?>, effective: Map<String, String?>, scope: String? = null) =
            this.kind == kind && this.scope == scope && this.native == native && this.effective == effective && this.native.keys.toList() == native.keys.toList()
    }
    private var form: FormDraft? = null
    fun form() = form
    data class ImportDraft(val raw: String, val baseline: Map<String, String?>)
    private var imported: ImportDraft? = null
    fun importDraft() = imported
    fun hasChanges() = drafts.isNotEmpty() || unfinished != null || form != null || linked != null || imported != null
    fun keepImport(raw: String, baseline: Map<String, String?>): Boolean {
        if (nativeTransaction != null || drafts.isNotEmpty() || unfinished != null || form != null || linked != null || imported?.baseline?.let { it != baseline } == true ||
            raw.length > AnEditorModel.MAX_DRAFT_CHARS || baseline.isEmpty() || baseline.keys.any { it !in AnEditorModel.notifySections.values.flatten() } ||
            baseline.values.any { (it?.length ?: 0) > AnEditorModel.MAX_TEXT } ||
            baseline.entries.sumOf { it.key.length.toLong() + (it.value?.length ?: 0) } + raw.length > AnEditorModel.MAX_DRAFT_CHARS) return false
        if (raw.isNotEmpty() || imported != null) edited = true
        imported = if (raw.isEmpty()) null else ImportDraft(raw, LinkedHashMap(baseline))
        return true
    }
    fun discardImport() { imported = null }
    fun stageImport(current: Map<String, String?>): Boolean {
        val pending = imported ?: return false
        val values = AnEditorModel.parseNotifyImport(pending.raw) ?: return false
        if (values.keys.any { !pending.baseline.containsKey(it) || !current.containsKey(it) || current[it] != pending.baseline[it] }) return false
        val changes = values.map { (key, raw) -> AnEditorModel.Change(key, pending.baseline[key], raw) }
        imported = null
        if (!AnEditorModel.validateChanges(changes, current) || !stageAll(changes)) { imported = pending; return false }
        return true
    }
    fun keepForm(value: FormDraft): Boolean {
        if (nativeTransaction != null || imported != null || linked != null || unfinished != null || form?.let { !it.matches(value.kind, value.native, value.effective, value.scope) } == true) return false
        if (value.native.isEmpty() || value.native.size > (when (value.kind) { FormKind.TABLE_STYLE -> 12; FormKind.NOTIFY_SECTION -> 32; FormKind.FILTER_SECTION -> 16; FormKind.INDEXED_ACTIONS -> 15; FormKind.BUTTON_SECTION -> 21; else -> 8 }) || value.native.keys != value.effective.keys ||
            value.native.keys.any { it.isBlank() || it.length > 512 } ||
            (value.native.values + value.effective.values).any { (it?.length ?: 0) > AnEditorModel.MAX_TEXT }) return false
        if (value.kind == FormKind.NOTIFY_SECTION) {
            val roster = AnEditorModel.notifySections[value.scope] ?: return false
            if (value.native.keys.any { it !in roster }) return false
        } else if (value.kind == FormKind.FILTER_SECTION) {
            val roster = AnEditorModel.filterEditors[value.scope]?.text ?: return false
            if (value.native.keys.any { it !in roster }) return false
        } else if (value.kind == FormKind.INDEXED_ACTIONS) {
            if (value.scope != "Indexed actions" || value.native.keys.any { it !in AnEditorModel.indexedActionFields }) return false
        } else if (value.kind == FormKind.BUTTON_SECTION) {
            if (value.scope != "Buttons" || value.native.keys.any { it !in AnEditorModel.buttonTextFields }) return false
        } else if (value.kind == FormKind.DYNAMIC_SECTION) {
            val roster = AnEditorModel.dynamicEditorResources[value.scope] ?: return false
            if (value.native.size > roster.size) return false
            // Dynamic keys are checked against the current APK-pinned titles and widget identities
            // before the form is reopened or staged. A restored key alone never grants access.
        } else if (value.scope != null) return false
        val limit = if (value.kind == FormKind.TABLE) 1024 else AnEditorModel.MAX_TEXT
        if (value.columns !in 1..40 || value.rows.isEmpty() || value.rows.size > 128 ||
            value.rows.any { it.isEmpty() || it.size > 40 || it.any { raw -> raw.length > limit } } ||
            value.rows.sumOf { it.size } > 256) return false
        if (value.kind != FormKind.TABLE && (value.rows.size != 1 || value.columns != value.native.size || value.rows.single().size != value.columns || value.commandRows != null)) return false
        if (value.commandRows?.let { commands -> commands.map { it.size } != value.rows.map { it.size } ||
                commands.any { row -> row.any { it.length > 1024 } } } == true) return false
        // At most 256 * 1024 cell characters, or 32 8192-character structured fields, plus bounded baselines.
        edited = true
        form = value.copy(native = LinkedHashMap(value.native), effective = LinkedHashMap(value.effective), rows = value.rows.map { it.toList() }, commandRows = value.commandRows?.map { it.toList() })
        return true
    }
    fun discardForm(kind: FormKind) { if (form?.kind == kind) form = null }
    fun keepScratch(change: AnEditorModel.Change): Boolean {
        if (nativeTransaction != null || imported != null || form != null || linked != null || change.key.isBlank() || change.key.length > 512 || (change.original?.length ?: 0) > AnEditorModel.MAX_TEXT || change.draft.length > AnEditorModel.MAX_TEXT || unfinished?.key?.let { it != change.key } == true) return false
        // Single bounded unfinished field in addition to staged group; nothing persisted.
        edited = true
        unfinished = change
        return true
    }
    fun discardScratch(key: String) { if (unfinished?.key == key) unfinished = null }
    fun snapshot(): List<AnEditorModel.Change> = drafts.values.toList()
    fun stage(key: String, original: String?, draft: String): Boolean = stageAll(listOf(AnEditorModel.Change(key, original, draft)))
    /** All-or-nothing draft update, not a change to native preferences. */
    private fun prepareStage(changes: List<AnEditorModel.Change>): MutableMap<String,AnEditorModel.Change>? {
        if (nativeTransaction != null || imported != null || linked != null || changes.map { it.key }.toSet().size != changes.size) return null
        val next = drafts.toMutableMap()
        for (change in changes) {
            val (key, original, draft) = change
            val prior = confirmed?.changes?.singleOrNull { it.key == key }
            if (prior != null && prior.draft != original) return null
            if (confirmed?.witnesses?.containsKey(key) == true && (confirmed?.witnesses?.get(key) != original || original != draft)) return null
            if (key.isBlank() || key.length > 512 || (original?.length ?: 0) > AnEditorModel.MAX_TEXT || draft.length > AnEditorModel.MAX_TEXT) return null
            val existing = next[key]
            if (existing != null && existing.original != original) return null
            if (original == draft) next.remove(key) else next[key] = change
        }
        if (next.size > AnEditorModel.MAX_FIELDS || next.values.sumOf { (it.original?.length ?: 0).toLong() + it.draft.length + it.key.length } > AnEditorModel.MAX_DRAFT_CHARS) return null
        if (confirmed != null && mergePlans(confirmed, LinkedPlan(next.values.toList(), emptyMap())) == null) return null
        return next
    }
    private fun commitStage(next: Map<String,AnEditorModel.Change>) {
        if (next != drafts) edited = true
        drafts.clear(); drafts.putAll(next)
    }
    fun stageAll(changes: List<AnEditorModel.Change>): Boolean {
        val next = prepareStage(changes) ?: return false
        commitStage(next); return true
    }
    fun state(change: AnEditorModel.Change, current: Map<String, String?>): State = if (!current.containsKey(change.key)) State.MISSING else when (current[change.key]) {
        change.original -> State.PENDING
        change.draft -> State.APPLIED
        else -> State.STALE
    }
    fun reconcile(current: Map<String, String?>) {
        // An original-editor change may occur before the enhanced review is opened. Retain the
        // entire staged set if any member already agrees with its draft; never lose that witness.
        if (linked == null && drafts.isNotEmpty() && drafts.values.any { state(it, current) == State.APPLIED }) protectStagedGroup()
        drafts.values.removeAll { state(it, current) == State.APPLIED }
        // A native field can change again after confirmation. Retain the linked desired state
        // until Save, so an applied field does not vanish from the review permanently.
        linked?.changes?.forEach { change -> if (state(change, current) != State.APPLIED) drafts[change.key] = change }
    }
    fun discard(key: String): Boolean {
        if (linked?.owns(key) == true) return false
        drafts.remove(key); return true
    }
    /** Immutable opt-in recovery payload. Never include native intents, dialogs, search or diagnostic history. */
    data class Recovery(val changes: List<AnEditorModel.Change>, val witnesses: Map<String, String?>?,
        val restoring: Boolean, val scratch: AnEditorModel.Change?, val form: FormDraft?, val imported: ImportDraft?,
        val section: String?, val page: Int, val confirmed: LinkedPlan? = null,
        val native: AnNativeTransaction.Recovery? = null)
    fun recovery(): Recovery = Recovery(linked?.changes?.toList() ?: snapshot(), linked?.witnesses?.toMap(), restoring,
        unfinished, form, imported, browseSection, browsePage, confirmed, nativeTransaction?.recovery())
    companion object {
        /** Reconstruct only through the original bounded draft model. No native preference is written. */
        fun recover(value: Recovery): AnDraftSession? {
            if (value.changes.any { it.original == it.draft } || value.page !in 0..AnEditorModel.MAX_FIELDS / 32 ||
                (value.section?.length ?: 0) > 64 || (value.restoring && value.witnesses == null) ||
                (value.witnesses != null && (value.scratch != null || value.form != null || value.imported != null)) ||
                listOf(value.scratch, value.form, value.imported).count { it != null } > 1) return null
            val result = AnDraftSession()
            if (value.confirmed != null) {
                if (!result.boundedPlan(value.confirmed) || (value.confirmed.changes.isEmpty() && value.confirmed.witnesses.isEmpty())) return null
                result.confirmed = value.confirmed.copy(changes = value.confirmed.changes.toList(), witnesses = value.confirmed.witnesses.toMap())
                result.edited = true
            }
            val witnesses = value.witnesses
            if (witnesses == null) {
                if (!result.stageAll(value.changes)) return null
            } else {
                val originals = value.changes.associate { it.key to it.original }
                if (witnesses.size > 8) {
                    val plan = LinkedPlan(value.changes, witnesses)
                    if (!result.boundedPlan(plan) || result.confirmed != null) return null
                    result.drafts.putAll(value.changes.associateBy { it.key }); result.linked = plan; result.edited = true
                } else if (!result.stageLinked(value.changes, witnesses, originals + witnesses)) return null
                if (value.restoring && !result.requestRestoration()) return null
            }
            if (value.scratch != null && !result.keepScratch(value.scratch)) return null
            if (value.form != null && !result.keepForm(value.form)) return null
            if (value.imported != null && (!result.keepImport(value.imported.raw, value.imported.baseline) || result.importDraft() == null)) return null
            if (value.native != null) {
                if (result.hasRecoveryState()) return null
                result.nativeTransaction = AnNativeTransaction.recover(value.native) ?: return null
                result.edited = true
            }
            result.navigate(value.section, value.page)
            return result.takeIf { it.hasRecoveryState() && it.transactionConsistent() && it.recovery() == value }
        }
    }
    fun clear(current: Map<String, String?>? = null): Boolean {
        if (linked?.let { current == null || !it.unchanged(current) } == true) return false
        drafts.clear(); unfinished = null; form = null; linked = null; imported = null; restoring = false; return true
    }
}


/** Explicitly reviewed native scratch transaction. The editor is the sole owner of the
 * review, not the sole writer of shared preferences. All mutation remains with the native
 * widget and its confirmation callback. Values are volatile or opt-in encrypted only.
 * A change outside the one admitted control is a conflict, never adopted implicitly. */
internal class AnNativeTransaction private constructor(private val baseline: Map<String, Field>,
    private var expected: Map<String, Field>, private var pending: String? = null,
    private var restoring: Boolean = false) {
    enum class Kind { STRING, BOOLEAN, SET }
    sealed class Value {
        object Absent : Value()
        data class Text(val text: String) : Value()
        data class Flag(val value: Boolean) : Value()
        data class Items(val values: Set<String>) : Value()
    }
    data class Field(val kind: Kind, val stored: Value, val widget: Value?)
    data class Recovery(val baseline: Map<String, Field>, val expected: Map<String, Field>, val pending: String?, val restoring: Boolean)
    fun recovery() = Recovery(copy(baseline),copy(expected),pending,restoring)
    fun pendingKey() = pending
    fun restoring() = restoring
    fun original(key: String) = baseline[key]
    fun changedKeys(): Set<String> = baseline.keys.filterTo(linkedSetOf()) { baseline[it] != expected[it] }
    fun readySave(current: Map<String, Field>?) = !restoring && pending == null && current == expected
    fun readyDiscard(current: Map<String, Field>?) = current == baseline && pending == null
    fun beginRestore(current: Map<String, Field>?): Boolean {
        if (pending != null || current != expected) return false
        restoring = true; return true
    }
    private fun sameOther(current: Map<String, Field>?, key: String): Boolean = current != null && valid(current) &&
        current.keys == expected.keys && current[key]?.kind == expected[key]?.kind &&
        current[key]?.widget?.let { true } == expected[key]?.widget?.let { true } &&
        current.all { (k,v) -> k == key || v == expected[k] }
    fun begin(key: String, current: Map<String, Field>?): Boolean {
        if (key !in expected || (restoring && key !in changedKeys())) return false
        if (pending == key) return sameOther(current,key)
        if (pending != null || current != expected) return false
        pending = key; return true
    }
    /** Explicit user review of one original control. Equality is a consistency check, not
     * proof of exclusive storage writer ownership. No setters or storage writes here. */
    fun confirm(current: Map<String, Field>?): Boolean {
        val key = pending ?: return false
        if (!sameOther(current,key) || current == null) return false
        if (restoring && current[key] != baseline[key]) return false
        expected = copy(current); pending = null; return true
    }
    // A conflicted transaction can only be reconciled by restoring the full original
    // snapshot in the native UI, never by treating external changes as ours.
    fun confirmRestored(current: Map<String, Field>?): Boolean {
        if (current != baseline) return false
        expected = copy(baseline); pending = null; restoring = true; return true
    }
    companion object {
        private fun copyValue(v: Value?): Value? = if (v is Value.Items) Value.Items(v.values.toSet()) else v
        private fun copy(s: Map<String, Field>): Map<String, Field> = s.mapValues { (_,f) -> Field(f.kind,copyValue(f.stored)!!,copyValue(f.widget)) }
        private fun default(kind: Kind): Value = when(kind) { Kind.STRING -> Value.Absent; Kind.BOOLEAN -> Value.Flag(false); Kind.SET -> Value.Items(emptySet()) }
        private fun typed(kind: Kind, value: Value): Boolean = value === Value.Absent || when(kind) {
            Kind.STRING -> value is Value.Text && value.text.length <= AnEditorModel.MAX_TEXT
            Kind.BOOLEAN -> value is Value.Flag
            Kind.SET -> value is Value.Items && value.values.size <= 256 && value.values.all { it.length <= AnEditorModel.MAX_TEXT }
        }
        private fun weight(v: Value?): Long = when(v) { is Value.Text -> v.text.length.toLong()+1; is Value.Items -> v.values.sumOf { it.length.toLong()+1 }; else -> 1 }
        fun valid(s: Map<String, Field>): Boolean = s.isNotEmpty() && s.size <= AnEditorModel.MAX_FIELDS &&
            s.all { (k,f) -> k.isNotBlank() && k.length <= 512 && typed(f.kind,f.stored) &&
                (f.widget == null || (typed(f.kind,f.widget) && f.widget == if(f.stored === Value.Absent) default(f.kind) else f.stored)) } &&
            s.entries.sumOf { (k,f) -> k.length.toLong()+weight(f.stored)+weight(f.widget) } <= AnEditorModel.MAX_DRAFT_CHARS
        fun start(s: Map<String,Field>): AnNativeTransaction? = if(valid(s)) AnNativeTransaction(copy(s),copy(s)) else null
        fun recover(r: Recovery): AnNativeTransaction? {
            if(!valid(r.baseline) || !valid(r.expected) || r.baseline.keys != r.expected.keys ||
                r.baseline.any { (k,f) -> f.kind != r.expected[k]?.kind || (f.widget == null) != (r.expected[k]?.widget == null) } ||
                (r.pending != null && (r.pending !in r.baseline || (r.restoring && r.baseline[r.pending] == r.expected[r.pending])))) return null
            return AnNativeTransaction(copy(r.baseline),copy(r.expected),r.pending,r.restoring)
        }
    }
}
