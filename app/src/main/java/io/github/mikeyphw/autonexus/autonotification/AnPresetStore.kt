package io.github.mikeyphw.autonexus.autonotification

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

/** Companion only. No provider, automatic clipboard, Tasker bundle or target preference writes. */
internal object AnPresetStore {
    private const val NAME = "autonexus_notify_presets_v1.bin"
    private fun file(context: Context): File? = if (context.packageName == AnEditorPolicy.MODULE)
        File(context.filesDir, NAME) else null
    private fun readFile(base: File): AnPresetCatalog.Catalog? { return try {
        AtomicFile(base).openRead().use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = stream.read(buffer); if (count < 0) break
                if (output.size() + count > AnPresetCatalog.MAX_BYTES) return null
                output.write(buffer, 0, count)
            }
            val bytes = output.toByteArray()
            AnPresetCatalog.decode(bytes)
        }
    } catch (_: FileNotFoundException) {
        // A corrupt or interrupted store must not silently become an empty library.
        if (listOf(base, File(base.path + ".bak"), File(base.path + ".new")).none { it.exists() }) AnPresetCatalog.empty else null
    } catch (_: Exception) { null } }
    @Synchronized fun read(context: Context): AnPresetCatalog.Catalog? = file(context)?.let(::readFile)
    /** Compare the entire observed catalog to avoid stale edits/deletes. Verify persisted readback. */
    @Synchronized fun replace(context: Context, expected: AnPresetCatalog.Catalog, next: AnPresetCatalog.Catalog): Boolean {
        val base = file(context) ?: return false
        if (readFile(base) != expected) return false
        val bytes = AnPresetCatalog.encode(next) ?: return false
        if (next == expected) return true
        val atomic = AtomicFile(base)
        val output = try { atomic.startWrite() } catch (_: Exception) { return false }
        try { output.write(bytes); atomic.finishWrite(output) }
        catch (_: Exception) { try { atomic.failWrite(output) } catch (_: Exception) { }; return false }
        return readFile(base) == next
    }
}
