package io.github.mikeyphw.autonexus.termuxtasker

import java.io.File
import java.nio.file.Files

/**
 * Read-only, explicit-user-request local explorer. It never escalates access,
 * follows symlinks outside the approved root, reads file bodies, or scans automatically.
 * A different Android UID may not be able to open Termux private files.
 */
object ScriptExplorer {
    const val TERMUX_SCRIPTS = "/data/data/com.termux/files/home/.termux/tasker"
    const val MAX_ENTRIES = 60
    // Bound *inspected* entries too, including rejected symlinks and odd files.
    const val MAX_INSPECTED = 256
    const val MAX_DEPTH = 5
    enum class Kind { DIRECTORY, REGULAR_FILE }
    data class Entry(val label: String, val path: String, val kind: Kind, val executable: Boolean = false)
    data class Listing(val available: Boolean, val entries: List<Entry>,
                       val truncated: Boolean, val message: String)

    private fun inside(root: File, candidate: File): Boolean =
        candidate.path == root.path || candidate.path.startsWith(root.path + File.separator)

    fun browse(root: File, folder: File, filter: String = ""): Listing {
        fun unavailable(message: String) = Listing(false, emptyList(), false, message)
        if (filter.length > 128 || filter.contains('\u0000')) return unavailable("Invalid search filter.")
        val canonicalRoot: File
        val canonicalFolder: File
        try {
            canonicalRoot = root.canonicalFile
            canonicalFolder = folder.canonicalFile
        } catch (_: Exception) { return unavailable("Cannot resolve folder safely; use Original editor.") }
        if (!inside(canonicalRoot, canonicalFolder))
            return unavailable("Folder is outside the approved script directory.")
        // Permit symlinks resolving INSIDE the approved canonical scripts root.
        // This matches legitimate Termux script aliases while keeping a hard
        // containment boundary: symlinks escaping the root are refused.
        try {
            val rootPath = root.toPath().toAbsolutePath().normalize()
            val folderPath = folder.toPath().toAbsolutePath().normalize()
            if (!folderPath.startsWith(rootPath))
                return unavailable("Folder is outside the approved script directory.")
            var segment = rootPath
            for (part in rootPath.relativize(folderPath)) {
                segment = segment.resolve(part)
                // A symlink is only accepted if its resolved target remains
                // under canonicalRoot. Never enumerate an external target.
                if (Files.isSymbolicLink(segment)) {
                    val resolved = try { segment.toRealPath() } catch (_: Exception) {
                        return unavailable("Cannot resolve script alias safely; enter the path manually.")
                    }
                    if (!resolved.startsWith(canonicalRoot.toPath()))
                        return unavailable("Script alias exits the approved directory.")
                }
            }
        } catch (_: Exception) { return unavailable("Cannot inspect folder path safely.") }
        val relative = canonicalFolder.path.removePrefix(canonicalRoot.path).trimStart(File.separatorChar)
        if (relative.isNotEmpty() && relative.split(File.separatorChar).size > MAX_DEPTH)
            return unavailable("Maximum browse depth reached; enter the script path manually.")
        if (!canonicalRoot.isDirectory || !canonicalFolder.isDirectory || !canonicalFolder.canRead())
            return unavailable("Termux scripts are not accessible to this plugin process. Use Original or enter the path manually; no root is attempted.")
        val items = ArrayList<Entry>()
        var more = false
        var inspected = 0
        try {
            Files.newDirectoryStream(canonicalFolder.toPath()).use { stream ->
                for (entry in stream) {
                    if (inspected >= MAX_INSPECTED) { more = true; break }
                    inspected++
                    // Preserve the alias label and raw path; read neither file body
                    // nor external symlink target. Realpath must stay inside root.
                    val child = try { entry.toFile().canonicalFile } catch (_: Exception) { continue }
                    if (!inside(canonicalRoot, child) || child.name == "." || child.name == "..") continue
                    if (!entry.fileName.toString().contains(filter, ignoreCase = true)) continue
                    val kind = when {
                        Files.isDirectory(entry) && child.canRead() -> Kind.DIRECTORY
                        Files.isRegularFile(entry) && child.canRead() -> Kind.REGULAR_FILE
                        else -> continue
                    }
                    if (items.size >= MAX_ENTRIES) { more = true; break }
                    items.add(Entry(entry.fileName.toString(), File(folder, entry.fileName.toString()).absolutePath, kind, kind == Kind.REGULAR_FILE && child.canExecute()))
                }
            }
        } catch (_: Exception) { return unavailable("The directory could not be enumerated with current app permissions.") }
        return Listing(true, items.sortedWith(compareBy<Entry> { it.kind != Kind.DIRECTORY }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }), more,
            if (more) "Limited scan: at most $MAX_INSPECTED entries inspected and $MAX_ENTRIES displayed; no files were opened." else
                "Read-only listing; select explicitly to stage a path.")
    }
}
