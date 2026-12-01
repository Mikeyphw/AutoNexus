package io.github.mikeyphw.autonexus.autoinput

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** User-selected metadata evidence only; companion never initializes injected Xposed classes. */
@Composable
internal fun AiPanel() {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var status by remember { mutableStateOf("Installed binary not yet verified; LSPosed scope and live hook state UNKNOWN") }
    var importStatus by remember { mutableStateOf("No trace selected") }
    var busy by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<AiTrace.Review?>(null) }
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) {
            review=null;busy=true
            scope.launch {
                review=withContext(Dispatchers.IO) { try { context.contentResolver.openInputStream(uri)?.use(AiTrace::review) } catch (_:Exception) { null } }
                importStatus=if(review==null) "Selected evidence unavailable" else "Redacted metadata reviewed; raw log not retained"
                busy=false
            }
        }
    }
    val exporter=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val report=review?.report()
        if(uri!=null && report!=null) {
            busy=true;scope.launch {
                val saved=withContext(Dispatchers.IO) { try { context.contentResolver.openOutputStream(uri)?.use { it.write(report.toByteArray(Charsets.UTF_8)) } != null } catch (_:Exception) { false } }
                importStatus=if(saved) "Redacted report saved" else "Report not saved";busy=false
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("AutoInput · AI-F0 diagnostics",style=MaterialTheme.typography.titleLarge)
            Text("Read-only observation of original actions, queries, gestures, service lifecycle and editor callbacks. Enable only AutoInput scope in your LSPosed manager to collect evidence; disable its scope and restart the app to stop. No extra permissions or root required.")
            Text(status)
            OutlinedButton(enabled=!busy,onClick={
                busy=true;scope.launch {
                    val exact=withContext(Dispatchers.IO) { PinnedTargets.exact(context,AiIdentity.target) }
                    status=if(exact) "Exact 3.0.12 (104) APK and signer verified; runtime hook state remains UNKNOWN" else "Unknown, inaccessible, split or different APK; runtime observation refuses"
                    busy=false
                }
            }) { Text("Verify installed AutoInput") }
            OutlinedButton(enabled=!busy,onClick={
                status=try { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));"Opened Android settings; permission and service connection not inferred" } catch (_:Exception) { "Android settings unavailable; open manually" }
            }) { Text("Open accessibility settings") }
            Text("Exercise disposable original Tasker actions, including Save/Cancel, a harmless UI Query and gesture on a test screen. Compare the original task export before/after; reboot only when safe. Do not use passwords or sensitive screens. Import the exported manager log or Vector ZIP below.")
            OutlinedButton(enabled=!busy,onClick={importer.launch(arrayOf("text/*","application/octet-stream","application/zip","application/x-zip-compressed"))}) { Text("Import AI_TRACE log or Vector ZIP") }
            Text(importStatus)
            review?.let { result ->
                Text("Accepted ${result.events.size}; rejected ${result.rejected}; duplicate ${result.duplicates}; conflicts ${result.conflicts}; incomplete ${result.incomplete}")
                Text("Matched synchronous calls ${result.matchedCalls}; unpaired ${result.unpairedCalls}. No async gesture-to-action correlation inferred.")
                result.events.groupBy { it.stage to it.outcome }.forEach { (key,rows) ->
                    Text("${key.first.name} · ${key.second.name}: ${rows.size}",style=MaterialTheme.typography.bodySmall)
                }
                result.events.takeLast(24).forEach { e -> Text("${e.pid}/${e.instance} · ${e.stage.name} · ${e.outcome.name} · call ${e.call} · ${e.duration} ms",style=MaterialTheme.typography.bodySmall) }
                Text("Action result flags and gesture callbacks do not prove the intended UI effect or Tasker acknowledgement. Native map evidence is name-only. Missing observations are not a failure diagnosis.")
                OutlinedButton(enabled=!busy,onClick={exporter.launch("autonexus-ai-f0-evidence.txt")}) { Text("Export redacted evidence") }
            }
        }
    }
}
