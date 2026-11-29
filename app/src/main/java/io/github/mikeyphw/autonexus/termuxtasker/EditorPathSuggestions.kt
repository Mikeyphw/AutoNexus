package io.github.mikeyphw.autonexus.termuxtasker

import java.io.File
import java.nio.file.Files

/** The original Termux:Tasker editor still owns actual path acceptance.
 * This bounded, display-only model never executes, canonicalizes a staged
 * field, traverses unapproved paths, or uses root privileges. */
object EditorPathSuggestions {
    const val MAX_OPTIONS = 40
    const val MAX_INSPECTED = 4096
    private val TERMUX_PREFIX = File("/data/data/com.termux/files/usr")
    private val TERMUX_HOME = File("/data/data/com.termux/files/home")
    const val MAX_QUERY_CHARS = 1024

    /** Expand only the two forms recognized by the original Termux:Tasker
     * path editor. Never evaluate $OTHER, ~user, %Tasker variables, or shell
     * substitutions; no root helper or executable invocation is involved. */
    internal fun completionFolder(root: File, query: String,
                                  prefix: File = TERMUX_PREFIX,
                                  home: File = TERMUX_HOME): Pair<File, File>? {
        if (query.length > MAX_QUERY_CHARS || query.contains('%') ||
            query.contains('\u0000') || query.contains('\\')) return null
        val (allowed, resolved) = when {
            query.startsWith("$" + "PREFIX/") -> prefix to File(prefix, query.removePrefix("$" + "PREFIX/"))
            query.startsWith("~/") -> home to File(home, query.removePrefix("~/"))
            query.startsWith("$") || query.startsWith("~") -> return null
            query.startsWith("/") -> {
                val path = File(query)
                val prefixPath = prefix.toPath().toAbsolutePath().normalize()
                val homePath = home.toPath().toAbsolutePath().normalize()
                val pathLexical = path.toPath().toAbsolutePath().normalize()
                when {
                    pathLexical.startsWith(prefixPath) -> prefix to path
                    pathLexical.startsWith(homePath) -> home to path
                    else -> return null
                }
            }
            else -> root to File(root, query)
        }
        val directory = if (query.isEmpty() || query.endsWith('/')) resolved else resolved.parentFile ?: allowed
        return allowed to directory
    }

    /** No private API, root or side effects. Directory contents are bounded
     * and never read: only names and file types feed the suggestion UI. */
    fun complete(root: File, query: String, directoryOnly: Boolean,
                 prefix: File = TERMUX_PREFIX,
                 home: File = TERMUX_HOME): List<String> {
        val (allowed, folder) = completionFolder(root, query, prefix, home) ?: return emptyList()
        val allowedCanonical = try { allowed.canonicalFile.toPath() } catch (_: Exception) { return emptyList() }
        val folderCanonical = try { folder.canonicalFile.toPath() } catch (_: Exception) { return emptyList() }
        if (!folderCanonical.startsWith(allowedCanonical) || !Files.isDirectory(folderCanonical))
            return emptyList()
        val basename = if (query.endsWith('/')) "" else query.substringAfterLast('/')
        val displayDir = if (query.contains('/')) query.substringBeforeLast('/') + "/" else ""
        val suggestions = ArrayList<String>()
        var inspected = 0
        try {
            Files.newDirectoryStream(folderCanonical).use { entries ->
                for (entry in entries) {
                    if (inspected++ >= MAX_INSPECTED) break
                    val name = entry.fileName.toString()
                    if (name == "." || name == ".." || !name.startsWith(basename, ignoreCase = true)) continue
                    // Don't follow a symlink outside the explicitly approved tree.
                    val resolvedChild = try { entry.toRealPath() } catch (_: Exception) { continue }
                    if (!resolvedChild.startsWith(allowedCanonical)) continue
                    val isDirectory = Files.isDirectory(entry)
                    if (!isDirectory && !Files.isRegularFile(entry)) continue
                    if (directoryOnly && !isDirectory) continue
                    suggestions.add(displayDir + name)
                    if (suggestions.size >= MAX_OPTIONS) break
                }
            }
        } catch (_: Exception) { return emptyList() }
        return suggestions.sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

}
