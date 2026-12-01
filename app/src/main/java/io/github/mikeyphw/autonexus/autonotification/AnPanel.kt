package io.github.mikeyphw.autonexus.autonotification

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Only explicitly selected files are read or exported; no background notification access. */
@Composable
fun AnPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Installed APK not checked") }
    var busy by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<AnTrace.Review?>(null) }
    var importStatus by remember { mutableStateOf("No trace imported. Runtime formatting and listener state UNKNOWN.") }
    var restore by remember { mutableStateOf<Boolean?>(null) }
    var editor by remember { mutableStateOf<Boolean?>(null) }
    var navigationStatus by remember { mutableStateOf("") }
    var editorStatus by remember { mutableStateOf("Checking local editor policy…") }
    var restoreStatus by remember { mutableStateOf("Checking local policy…") }
    LaunchedEffect(Unit) {
        editor = withContext(Dispatchers.IO) { AnEditorPolicy.read(context) }
        editorStatus = when (editor) { true -> "Requested; runtime hook state unknown until original process restarts"; false -> "Off; original editor unchanged on next process start"; null -> "Policy unavailable; fails closed" }
        restore = withContext(Dispatchers.IO) { AnRestoreSettings.read(context) }
        restoreStatus = if (restore == true) "Restoration requested; live SystemUI status UNKNOWN" else "Observe only; no shade mutation"
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            review = null; busy = true
            scope.launch {
                review = withContext(Dispatchers.IO) { readAnEvidence(context, uri) }
                importStatus = if (review == null) "Unable to read selected trace" else "Selected trace reviewed; raw lines not retained"
                busy = false
            }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val report = review?.report()
        if (uri != null && report != null) {
            busy = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    try { context.contentResolver.openOutputStream(uri)?.use { it.write(report.toByteArray(Charsets.UTF_8)) } != null }
                    catch (_: Exception) { false }
                }
                importStatus = if (saved) "Redacted evidence saved" else "Unable to save evidence"
                busy = false
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("AutoNotification · HTML diagnostics and restoration", style = MaterialTheme.typography.titleLarge)
            Text("Original parser and posting remain unchanged. Optional exact-build SystemUI scope observes the private shade; restoration is off by default.")
            Text("Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
            Text("ROM: ${Build.FINGERPRINT}", style = MaterialTheme.typography.bodySmall)
            Text("Root provider and LSPosed implementation/scope: verify in your managers; unknown here.")
            Text(status)
            OutlinedButton(enabled = !busy, onClick = {
                busy = true; status = "Checking installed APK identity…"
                scope.launch {
                    val exact = withContext(Dispatchers.IO) { PinnedTargets.exact(context, AnIdentity.target) }
                    status = if (exact) "Exact 4.3.14 (182), signer and APK verified; hooks still require LSPosed scope"
                        else "Unknown, split, inaccessible or different APK; hooks fail closed"
                    busy = false
                }
            }) { Text("Verify installed AutoNotification") }
            Text("Enhanced original editors · Specialized tools", style = MaterialTheme.typography.titleMedium)
            Text(editorStatus)
            Switch(checked = editor == true, enabled = editor != null && !busy, onCheckedChange = { enabled ->
                busy = true
                scope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        (!enabled || PinnedTargets.exact(context, AnIdentity.target)) && AnEditorPolicy.write(context, enabled)
                    }
                    if (saved) editor = enabled
                    editorStatus = if (!saved) "Policy unchanged: exact APK or settings unavailable" else "Policy saved; save or discard any open drafts, then restart the original app process to apply"
                    busy = false
                }
            })
            Text("Independent of HTML restoration. After enabling, open an original Tasker configuration and choose AutoNexus · Enhanced editor. Original fields, drafts, presets and native result verification. No automatic restart, action execution or notification data export.")
            Text("Original Tasker action editors", style = MaterialTheme.typography.titleMedium)
            for ((label, detail) in listOf(
                "Notify / HTML" to "Grouped content, appearance, behavior and conversation fields; bounded simulated previews.",
                "Intercept / Query / Actions" to "Visual criteria and original selectors, with observed native diagnostics separate from sample estimates.",
                "Buttons / Tables" to "Indexed actions, array editing and linked grid drafts; preserve original separators and callbacks.",
                "Channels / Rules" to "Original selectors, requested versus observed channel state, and rule scope preview.",
                "Tiles / Toast" to "Original tile number and command fields, observed listening state, and accessibility criteria.")) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            Text("Open the relevant original Tasker action to access its editor. The companion does not create or save Tasker actions. Native state is unknown until observed in the original process.")
            for ((label, action) in listOf(
                "Notification listener settings" to Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
                "Accessibility settings" to Settings.ACTION_ACCESSIBILITY_SETTINGS)) {
                OutlinedButton(enabled = !busy, onClick = {
                    navigationStatus = try {
                        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        "Opened Android settings; authorization and connection not inferred."
                    } catch (_: Exception) { "Android settings unavailable; open them manually." }
                }) { Text(label) }
            }
            if (navigationStatus.isNotEmpty()) Text(navigationStatus)
            AnPresetPanel()
            Text("Optional AxionOS HTML restoration", style = MaterialTheme.typography.titleMedium)
            Text(restoreStatus)
            Switch(checked = restore == true, enabled = restore != null && !busy, onCheckedChange = { enabled ->
                busy = true
                scope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        (!enabled || AnSystemIdentity.compatibleBuild() && PinnedTargets.exact(context, AnSystemIdentity.target)) && AnRestoreSettings.write(context, enabled)
                    }
                    if (saved) restore = enabled
                    restoreStatus = if (!saved) "Policy not changed: exact SystemUI identity or settings unavailable" else if (enabled) "Restoration requested; fresh matching unredacted rows only" else "Observe only; restart SystemUI or reboot to discard existing view styling"
                    busy = false
                }
            })
            Text("System UI is advertised for Vector discovery; select it only on this exact device; leave off if boot or rendering is unstable. Observe first with the switch off. Exact same visible text and authenticated origin are required; colors require a known opaque background and may be contrast-adjusted. No lockscreen/public, group, custom or heads-up rendering changes.")
            Text("Use a disposable Tasker Notify action. Compare Use HTML off/on, inspect collapsed and expanded notification, then open and save a disposable editor action. Check listener connection independently.")
            OutlinedButton(enabled = !busy, onClick = { importer.launch(arrayOf("text/*", "application/octet-stream", "application/zip", "application/x-zip-compressed")) }) {
                Text("Import exported AN_TRACE log or Vector ZIP")
            }
            Text(importStatus)
            review?.let { result ->
                Text("Accepted ${result.events.size}; rejected ${result.rejected}; duplicate copies ${result.duplicates}; incomplete ${result.incomplete}")
                for ((reason, records) in result.events.filter { it.reason != AnTrace.Reason.NONE }.groupBy { it.reason }) {
                    Text("${reason.name}: ${records.size}", style = MaterialTheme.typography.bodySmall)
                }
                for ((stage, records) in result.events.groupBy { it.stage }) {
                    Text("${stage.name}: ${records.size}", style = MaterialTheme.typography.bodySmall)
                }
                // Last 24 observations only; complete bounded report is explicitly exportable.
                result.events.takeLast(24).forEach { e ->
                    Text("${e.pid}/${e.instance} · group ${e.group} · ${e.stage} ${e.field} ${e.input} → ${e.shape} mask=${e.mask} · ${e.outcome} · ${e.reason}${e.representation?.let { " · $it" } ?: ""}",
                        style = MaterialTheme.typography.bodySmall)
                }
                Text("Style mask bits: style 1, underline 2, strike 4, foreground 8, background 16, relative size 32, absolute size 64, typeface 128, URL 256. No raw text retained. Same-group HTML conversions are not automatically assigned to notification fields. Builder input and built extras are field-specific. Listener delivery callbacks are sampled (64 per process).")
                Text("Actual rendering and unchanged legacy action bundles must be checked on device. Missing observations do not prove failure.")
                OutlinedButton(enabled = !busy, onClick = { exporter.launch("autonexus-an-f0-evidence.txt") }) {
                    Text("Export redacted evidence")
                }
            }
        }
    }
}

private fun readAnEvidence(context: Context, uri: Uri): AnTrace.Review? = try {
    context.contentResolver.openInputStream(uri)?.use(AnEvidenceInput::review)
} catch (_: Exception) { null }
