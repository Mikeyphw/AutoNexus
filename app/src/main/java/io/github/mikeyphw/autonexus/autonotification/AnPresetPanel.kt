package io.github.mikeyphw.autonexus.autonotification

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Durable private presets; user-controlled document export or manual text transfer. */
@Composable
internal fun AnPresetPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf<AnPresetCatalog.Catalog?>(null) }
    var busy by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("Reading private presets…") }
    var name by remember { mutableStateOf("") }
    var raw by remember { mutableStateOf(AnEditorModel.notifyPresets.values.first()) }
    var pending by remember { mutableStateOf<AnPresetCatalog.Catalog?>(null) }
    var pendingBase by remember { mutableStateOf<AnPresetCatalog.Catalog?>(null) }
    var confirm by remember { mutableStateOf("") }
    var transfer by remember { mutableStateOf<String?>(null) }
    var pendingLoad by remember { mutableStateOf<Pair<String, String>?>(null) }
    var exportRaw by remember { mutableStateOf<String?>(null) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val bytes = exportRaw?.let(AnPresetDocument::encode)
        exportRaw = null
        if (uri == null) { status = "Document export cancelled."; busy = false }
        else if (bytes == null || uri.scheme != "content") { status = "Document export refused; no valid selected preset."; busy = false }
        else scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try { context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes); it.flush() } != null }
                catch (_: Exception) { false }
            }
            status = if (saved) "Preset document written. Import it in the original Notify enhanced editor." else "Document export not verified; check or remove the selected document."
            busy = false
        }
    }
    LaunchedEffect(Unit) {
        catalog = withContext(Dispatchers.IO) { AnPresetStore.read(context) }
        status = if (catalog == null) "Preset storage unavailable; existing data will not be replaced." else "Private presets loaded."
        busy = false
    }
    fun commit(base: AnPresetCatalog.Catalog, next: AnPresetCatalog.Catalog) {
        if (busy) return
        busy = true
        scope.launch {
            val (saved, observed) = withContext(Dispatchers.IO) {
                val saved = AnPresetStore.replace(context, base, next)
                saved to AnPresetStore.read(context)
            }
            catalog = observed
            status = if (saved && observed == next) "Preset library saved and read back." else "Save not verified; library reloaded. Review before retrying."
            busy = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Private Notify presets", style = MaterialTheme.typography.titleMedium)
        Text("User-authored text only, stored in AutoNexus app-private files. Do not save credentials or private notification contents. No original Tasker data is collected. Unsaved companion editor text is temporary. Export only a selected preset to a user-chosen document (which may be shared outside private storage), or manually select text. In the original Notify enhanced editor choose the document or paste the text; native confirmation is still required.")
        Text(status)
        val observed = catalog
        if (observed != null) {
            Text("${observed.presets.size}/${AnPresetCatalog.MAX_PRESETS} saved presets")
            observed.presets.forEach { (savedName, savedRaw) ->
                Text(savedName, style = MaterialTheme.typography.titleSmall)
                OutlinedButton(enabled = !busy, onClick = { transfer = savedRaw }) { Text("View / select preset text") }
                OutlinedButton(enabled = !busy, onClick = {
                    exportRaw = savedRaw; busy = true
                    try { exporter.launch("AutoNexus-Notify-preset.txt") }
                    catch (_: Exception) { exportRaw = null; busy = false; status = "Document picker unavailable." }
                }) { Text("Export preset document…") }
                OutlinedButton(enabled = !busy, onClick = {
                    if (name == savedName && raw == savedRaw) return@OutlinedButton
                    pendingLoad = savedName to savedRaw
                    confirm = "Replace the current unsaved editor text with saved preset '$savedName'?"
                }) { Text("Load preset into editor") }
                OutlinedButton(enabled = !busy, onClick = {
                    AnPresetCatalog.remove(observed, savedName)?.let {
                        pending = it; pendingBase = observed; confirm = "Delete saved preset '$savedName'?"
                    }
                }) { Text("Delete preset") }
            }
            OutlinedTextField(value = name, onValueChange = { if (it.length <= 48) name = it },
                label = { Text("Preset name") }, enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = raw, onValueChange = { if (it.length <= AnPresetCatalog.MAX_RAW) raw = it },
                label = { Text("Notify text import") }, enabled = !busy, minLines = 4, modifier = Modifier.fillMaxWidth())
            val replace = name in observed.presets
            val candidate = AnPresetCatalog.put(observed, name, raw, replace)
            Text(if (candidate == null) "Enter a valid unique name and supported Notify text; library limits apply." else "${AnEditorModel.parseNotifyImport(raw)?.size ?: 0} valid native text fields. Nothing is applied to Tasker.")
            OutlinedButton(enabled = !busy && candidate != null, onClick = {
                candidate?.let {
                    pending = it; pendingBase = observed
                    confirm = if (replace) "Replace saved preset '$name'?" else "Save preset '$name' privately on this device?"
                }
            }) { Text(if (replace) "Replace saved preset" else "Save new preset") }
        }
    }
    if (confirm.isNotEmpty()) AlertDialog(onDismissRequest = { confirm = ""; pending = null; pendingBase = null; pendingLoad = null },
        title = { Text("Preset library") }, text = { Text(confirm) },
        confirmButton = { TextButton(onClick = {
            val base = pendingBase; val next = pending; val load = pendingLoad
            confirm = ""; pending = null; pendingBase = null; pendingLoad = null
            if (load != null) { name = load.first; raw = load.second; status = "Saved preset loaded into the editor." }
            else if (base != null && next != null) commit(base, next)
        }) { Text("Confirm") } }, dismissButton = { TextButton(onClick = { confirm = ""; pending = null; pendingBase = null; pendingLoad = null }) { Text("Cancel") } })
    transfer?.let { value ->
        AlertDialog(onDismissRequest = { transfer = null }, title = { Text("Select preset text for manual transfer") },
            text = { SelectionContainer { Text(value, modifier = Modifier.verticalScroll(rememberScrollState())) } }, confirmButton = { TextButton(onClick = { transfer = null }) { Text("Close") } })
    }
}
