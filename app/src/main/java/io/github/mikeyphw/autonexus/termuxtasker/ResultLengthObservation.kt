package io.github.mikeyphw.autonexus.termuxtasker

/** Inspect only existing variable values, report lengths in UTF-16 code units; never retain content. */
object ResultLengthObservation {
    const val UNKNOWN = -1L
    data class Lengths(val stdout: Long, val stdoutOriginal: Long, val stderr: Long, val stderrOriginal: Long) {
        fun valid() = listOf(stdout, stdoutOriginal, stderr, stderrOriginal).all { it >= UNKNOWN } &&
            stdout <= Int.MAX_VALUE && stderr <= Int.MAX_VALUE &&
            listOf(stdout, stdoutOriginal, stderr, stderrOriginal).any { it >= 0 }
        fun display() = "stdout chars=${show(stdout)} / original=${show(stdoutOriginal)}; " +
            "stderr chars=${show(stderr)} / original=${show(stderrOriginal)}. Lengths only; content not captured."
        private fun show(n: Long) = if (n == UNKNOWN) "UNKNOWN" else n.toString()
    }
    fun inspect(read: (String) -> Any?): Lengths? = try {
        fun observed(key: String) = (read(key) as? String)?.length?.toLong() ?: UNKNOWN
        fun original(key: String): Long = (read(key) as? String)?.let { s ->
            if (s.length in 1..19 && s.all { it in '0'..'9' }) s.toLongOrNull() else null
        } ?: UNKNOWN
        Lengths(observed("%stdout"), original("%stdout_original_length"),
            observed("%stderr"), original("%stderr_original_length")).takeIf {
            it.valid() && listOf(it.stdout, it.stdoutOriginal, it.stderr, it.stderrOriginal).any { v -> v >= 0 }
        }
    } catch (_: Exception) { null }
}
