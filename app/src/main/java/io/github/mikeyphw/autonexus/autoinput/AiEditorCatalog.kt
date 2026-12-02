package io.github.mikeyphw.autonexus.autoinput

/** Closed catalog: no values, custom fields, credentials, or direct persistence. */
internal object AiEditorCatalog {
    data class Field(val key: String, val widget: String, val section: String)
    data class Family(val label: String, val sections: Set<String>)
    const val MAX_NODES = 256
    const val PAGE_SIZE = 8
    const val MAX_QUERY = 80
    private const val PREFIX = "com.joaomgcd.autoinput.activity.ActivityConfig"
    val fields = listOf(
        Field("ActionId", "EditTextPreference", "Action and target"),
        Field("ActionType", "ListPreference", "Action and target"),
        Field("ActionTypes", "MultiSelectListPreference", "Action and target"),
        Field("ElementText", "EditTextPreference", "Action and target"),
        Field("FieldSelectionType", "ListPreference", "Action and target"),
        Field("NearbyText", "EditTextPreference", "Action and target"),
        Field("StoredAction", "ListPreference", "Action and target"),
        Field("TextToWrite", "EditTextPreference", "Action and target"),
        Field("GlobalAction", "ListPreference", "Action and target"),
        Field("MacroId", "ListPreference", "Action and target"),
        Field("RepeatInterval", "EditTextPreference", "Timing and execution"),
        Field("RepeatTimes", "EditTextPreference", "Timing and execution"),
        Field("IsFirstAction", "CheckBoxPreference", "Timing and execution"),
        Field("IsTaskerAction", "CheckBoxPreference", "Timing and execution"),
        Field("Duration", "EditTextPreference", "Timing and execution"),
        Field("continuous", "CheckBoxPreference", "Timing and execution"),
        Field("config_action_retrier_retry_times", "EditTextPreference", "Timing and execution"),
        Field("AppPackage", "EditTextPreference", "Query and events"),
        Field("OnlyVisible", "CheckBoxPreference", "Query and events"),
        Field("OnlyClickable", "CheckBoxPreference", "Query and events"),
        Field("Regex", "CheckBoxPreference", "Query and events"),
        Field("UIUpdateApps", "MultiSelectListPreference", "Query and events"),
        Field("UIUpdateFields", "EditTextPreference", "Query and events"),
        Field("UIUpdateText", "EditTextPreference", "Query and events"),
        Field("Gesture", "MultiSelectListPreference", "Query and events"),
        Field("GestureType", "ListPreference", "Query and events"),
        Field("KeyAction", "ListPreference", "Query and events"),
        Field("KeyguardEvents", "MultiSelectListPreference", "Query and events"),
        Field("CaptureMode", "ListPreference", "Capture configuration"),
        Field("CatpureScreenshot", "EditTextPreference", "Capture configuration"),
        Field("Crop", "EditTextPreference", "Capture configuration"),
        Field("PixelColor", "EditTextPreference", "Capture configuration"),
        Field("Palette", "CheckBoxPreference", "Capture configuration"),
        Field("CompareTo", "EditTextPreference", "Capture configuration"),
        Field("File", "EditTextPreference", "Capture configuration"),
        Field("Resolution", "ListPreference", "Capture configuration"),
        Field("Command", "EditTextPreference", "Commands and outputs"),
        Field("CommandCaseInsensitive", "CheckBoxPreference", "Commands and outputs"),
        Field("CommandExact", "CheckBoxPreference", "Commands and outputs"),
        Field("CommandRegex", "CheckBoxPreference", "Commands and outputs"),
        Field("VariableNames", "EditTextPreference", "Commands and outputs"),
        Field("VariableArray", "CheckBoxPreference", "Commands and outputs"),
        Field("IssueCommandName", "EditTextPreference", "Commands and outputs"),
        Field("NotificationTitle", "EditTextPreference", "Display and notification"),
        Field("NotificationText", "EditTextPreference", "Display and notification"),
        Field("NotificationIcon", "EditTextPreference", "Display and notification"),
        Field("PersistentNotification", "CheckBoxPreference", "Display and notification"),
        Field("LedColor", "ListPreference", "Display and notification"),
    ).associateBy { it.key }
    private val families = mapOf(
        "Actionv2" to Family("Actions v2", setOf("Action and target", "Timing and execution")),
        "PerformAction" to Family("Legacy action", setOf("Action and target", "Timing and execution")),
        "PerformGlobalAction" to Family("Global action", setOf("Action and target", "Timing and execution")),
        "UIQuery" to Family("UI Query", setOf("Query and events", "Timing and execution")),
        "UIState" to Family("UI state", setOf("Query and events")),
        "UIUpdateEvent" to Family("UI update event", setOf("Query and events")),
        "InputActionEvent" to Family("Input action event", setOf("Action and target", "Query and events")),
        "GestureEvent" to Family("Gesture event", setOf("Query and events")),
        "Gestures" to Family("Gestures", setOf("Query and events", "Timing and execution")),
        "ScreenCapture" to Family("Screen capture", setOf("Capture configuration", "Timing and execution")),
        "IssueCommand" to Family("Command configuration", setOf("Commands and outputs")),
        "KeyEvent" to Family("Key event", setOf("Query and events")),
        "Keyguard" to Family("Keyguard event", setOf("Query and events")),
        "KeyguardAction" to Family("Keyguard action", setOf()),
        "Modes" to Family("Modes", setOf()),
        "UnlockScreen" to Family("Unlock screen", setOf()),
        "TurnOffScreen" to Family("Turn off screen", setOf()),
        "Settings" to Family("Settings", setOf("Timing and execution", "Display and notification")),
    )
    fun family(className: String): Family? = if (className.startsWith(PREFIX)) families[className.removePrefix(PREFIX)] else null
    fun admitted(family: Family, key: String?, widget: String): Field? = fields[key]?.takeIf { it.widget == widget && it.section in family.sections }
    fun matches(field: Field, query: String): Boolean {
        val q = query.take(MAX_QUERY).trim()
        return field.key.contains(q, ignoreCase = true) || field.section.contains(q, ignoreCase = true)
    }
}
