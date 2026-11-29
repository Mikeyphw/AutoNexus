package io.github.mikeyphw.autonexus.termuxtasker

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Advisory-only path and shebang inspection, always performed on a worker. */
object EditorPreflight {
    data class Roots(val home: File, val prefix: File, val scripts: File)
    private val standard = Roots(File("/data/data/com.termux/files/home"),
        File("/data/data/com.termux/files/usr"), File(ScriptExplorer.TERMUX_SCRIPTS))
    enum class State { DEFERRED, EMPTY, OUTSIDE_SCOPE, UNAVAILABLE, WRONG_TYPE, NOT_EXECUTABLE,
        READABLE, EXECUTABLE, DIRECTORY, DIRECTORY_READ_ONLY }
    enum class Shebang { NOT_INSPECTED, NONE, INTERPRETER_PRESENT, INTERPRETER_UNAVAILABLE, ENV_RESOLUTION_DEFERRED }
    data class Finding(val state: State, val shebang: Shebang = Shebang.NOT_INSPECTED)
    data class Result(val executable: Finding, val workingDirectory: Finding, val estimatedBytes: Long)
    private fun dynamic(s: String) = s.contains('%') || s.contains('$') && !s.startsWith("$" + "PREFIX/")
    private fun resolve(raw: String, default: File, roots: Roots): Pair<File, File>? {
        if (raw.length > 4096 || raw.contains('\u0000') || dynamic(raw)) return null
        val (root, file) = when {
            raw.startsWith("~/") -> roots.home to File(roots.home, raw.drop(2))
            raw.startsWith("$" + "PREFIX/") -> roots.prefix to File(roots.prefix, raw.drop(8))
            raw.startsWith("/") -> {
                val file = File(raw)
                val root = listOf(roots.home, roots.prefix).firstOrNull {
                    file.toPath().toAbsolutePath().normalize().startsWith(it.toPath().toAbsolutePath().normalize())
                } ?: return null
                root to file
            }
            raw.startsWith("~") -> return null
            else -> default to File(default, raw)
        }
        return try {
            val realRoot = root.canonicalFile
            val real = file.canonicalFile
            if (real.toPath().startsWith(realRoot.toPath())) realRoot to real else null
        } catch (_: Exception) { null }
    }
    private fun inspect(raw: String, directory: Boolean, roots: Roots): Finding {
        if (raw.isBlank()) return Finding(State.EMPTY)
        if (dynamic(raw)) return Finding(State.DEFERRED)
        val path = resolve(raw, if (directory) roots.home else roots.scripts, roots)?.second
            ?: return Finding(State.OUTSIDE_SCOPE)
        return try {
            if (!path.exists() || !path.canRead()) return Finding(State.UNAVAILABLE)
            if (directory) return Finding(if (!path.isDirectory) State.WRONG_TYPE
                else if (path.canWrite()) State.DIRECTORY else State.DIRECTORY_READ_ONLY)
            if (!Files.isRegularFile(path.toPath(), LinkOption.NOFOLLOW_LINKS)) return Finding(State.WRONG_TYPE)
            val header = Files.newInputStream(path.toPath(), LinkOption.NOFOLLOW_LINKS).use { stream ->
                val buf = ByteArray(256)
                val n = stream.read(buf)
                if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8)
            }
            val shebang = if (!header.startsWith("#!")) Shebang.NONE else {
                val interp = header.substringAfter("#!").substringBefore('\n').trim().substringBefore(' ').substringBefore('\t')
                if (interp.endsWith("/env")) Shebang.ENV_RESOLUTION_DEFERRED
                else {
                    // Only stat an interpreter in approved Termux trees or the Android system bin directory.
                    val target = resolve(interp, roots.prefix, roots)?.second
                    val system = File(interp).takeIf { it.parent == "/system/bin" && it.name.matches(Regex("[A-Za-z0-9_.-]{1,64}")) }
                    if ((target ?: system)?.let { it.isFile && it.canExecute() } == true) Shebang.INTERPRETER_PRESENT
                    else Shebang.INTERPRETER_UNAVAILABLE
                }
            }
            Finding(if (path.canExecute()) State.EXECUTABLE else State.NOT_EXECUTABLE, shebang)
        } catch (_: Exception) { Finding(State.UNAVAILABLE) }
    }
    fun inspect(draft: EditorDraft, roots: Roots = standard): Result = Result(
        inspect(draft.executable, false, roots), inspect(draft.workingDirectory, true, roots),
        listOf(draft.executable, draft.arguments, draft.workingDirectory, draft.stdin, draft.sessionAction, draft.logLevel)
            .sumOf { it.length.toLong() * 4L })
}
