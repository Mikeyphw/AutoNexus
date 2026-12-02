package io.github.mikeyphw.autonexus.autoinput

/** A bounded, opaque sequence of native expressions. Never evaluates an action or a Tasker variable. */
internal class AiActionDraft private constructor(private val baseline: String, initial: List<String>) {
    companion object {
        const val MAX_TEXT = 8192
        const val MAX_STEPS = 64
        const val MAX_STEP = 2048
        private const val MAX_UNDO = 12

        // Only admit balanced, unambiguous top-level spans. Native parsing must independently
        // agree with both individual spans and the entire candidate before any original field write.
        fun spans(text: String): List<String>? {
            if (text.length > MAX_TEXT || text.any { it == '\u0000' || (it < ' ' && it !in "\r\n\t") }) return null
            if (text.isBlank()) return emptyList()
            val out = ArrayList<String>()
            var start = 0
            var depth = 0
            var quoted = false
            var escaped = false
            fun append(end: Int): Boolean {
                val span = text.substring(start, end)
                if (span.isNotBlank()) {
                    if (span.length > MAX_STEP || out.size >= MAX_STEPS) return false
                    out += span
                }
                return true
            }
            for (i in text.indices) {
                val c = text[i]
                if (quoted && escaped) { escaped = false; continue }
                if (quoted && c == '\\') { escaped = true; continue }
                if (c == '"') { quoted = !quoted; continue }
                if (quoted) continue
                when (c) {
                    '(' -> { depth++; if (depth > 16) return null }
                    ')' -> { depth--; if (depth < 0) return null }
                    ',', '\r', '\n' -> if (depth == 0) {
                        if (!append(i)) return null
                        start = i + 1
                    }
                }
            }
            if (quoted || escaped || depth != 0 || !append(text.length)) return null
            return out
        }
        fun open(text: String): AiActionDraft? = spans(text)?.let { AiActionDraft(text, it) }
    }

    private val original = initial.toList()
    private var rows = original
    private val history = java.util.ArrayDeque<List<String>>()
    val steps: List<String> get() = rows.toList()
    val dirty: Boolean get() = rows != original
    val canUndo: Boolean get() = history.isNotEmpty()
    fun originalText(): String = baseline
    fun proposed(): String = if (!dirty) baseline else rows.joinToString(",")

    private fun update(next: List<String>): Boolean {
        if (next.size > MAX_STEPS || next.joinToString(",").length > MAX_TEXT || next == rows) return false
        if (history.size == MAX_UNDO) history.removeFirst()
        history.addLast(rows)
        rows = next.toList()
        return true
    }
    fun insert(raw: String, index: Int = rows.size): Boolean {
        if (index !in 0..rows.size || spans(raw) != listOf(raw)) return false
        return update(rows.toMutableList().apply { add(index, raw) })
    }
    fun replace(index: Int, raw: String): Boolean {
        if (index !in rows.indices || spans(raw) != listOf(raw)) return false
        return update(rows.toMutableList().apply { this[index] = raw })
    }
    fun duplicate(index: Int): Boolean = if (index in rows.indices) insert(rows[index], index + 1) else false
    fun remove(index: Int): Boolean = index in rows.indices && update(rows.toMutableList().apply { removeAt(index) })
    fun move(index: Int, destination: Int): Boolean = index in rows.indices && destination in rows.indices &&
        update(rows.toMutableList().apply { add(destination, removeAt(index)) })
    fun undo(): Boolean {
        if (history.isEmpty()) return false
        rows = history.removeLast()
        return true
    }
}
