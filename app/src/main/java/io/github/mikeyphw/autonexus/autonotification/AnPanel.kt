package io.github.mikeyphw.autonexus.autonotification

import android.content.Context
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
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Only explicitly selected files are read or exported; no background notification access. */
@Composable
fun AnPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Installed APK not checked") }
    var busy by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<AnTrace.Review?>(null) }
    var importStatus by remember { mutableStateOf("No trace imported. Runtime formatting and listener state UNKNOWN.") }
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
            Text("AutoNotification · AN-F0", style = MaterialTheme.typography.titleLarge)
            Text("Read-only exact-APK evidence. LSPosed scope controls activation; no HTML repair, posting, listener rebind or editor mutation.")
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
            Text("Use a disposable Tasker Notify action. Compare Use HTML off/on, inspect collapsed and expanded notification, then open and save a disposable editor action. Check listener connection independently.")
            OutlinedButton(enabled = !busy, onClick = { importer.launch(arrayOf("text/*", "application/octet-stream")) }) {
                Text("Import exported AN_TRACE log")
            }
            Text(importStatus)
            review?.let { result ->
                Text("Accepted ${result.events.size}; rejected ${result.rejected}; incomplete ${result.incomplete}")
                for ((stage, records) in result.events.groupBy { it.stage }) {
                    Text("${stage.name}: ${records.size}", style = MaterialTheme.typography.bodySmall)
                }
                // Last 24 observations only; complete bounded report is explicitly exportable.
                result.events.takeLast(24).forEach { e ->
                    Text("${e.pid}/${e.instance} · group ${e.group} · ${e.stage} ${e.field} ${e.input} → ${e.shape} mask=${e.mask} · ${e.outcome}",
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
    context.contentResolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < AnTrace.MAX_BYTES) {
            val n = input.read(buffer, 0, minOf(buffer.size, AnTrace.MAX_BYTES - out.size()))
            if (n <= 0) break
            out.write(buffer, 0, n)
        }
        val clipped = out.size() == AnTrace.MAX_BYTES && input.read() != -1
        val text = out.toString(Charsets.UTF_8.name())
        AnTrace.review((if (clipped) text.substringBeforeLast('\n', "") else text).lineSequence(), clipped)
    }
} catch (_: Exception) { null }
