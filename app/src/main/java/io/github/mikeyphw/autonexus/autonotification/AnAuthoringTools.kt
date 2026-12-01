package io.github.mikeyphw.autonexus.autonotification

import java.util.Locale
import java.util.regex.Pattern

/** Preview-only helpers. Original preference text is never rewritten by sanitization or parsing. */
internal object AnAuthoringTools {
    private val simple = setOf("b", "i", "u", "s", "strong", "em", "strike", "p", "br")
    private val colorTag = Regex("font\\s+color\\s*=\\s*(?:\"(#[0-9a-fA-F]{6})\"|'(#[0-9a-fA-F]{6})'|(#[0-9a-fA-F]{6}))", RegexOption.IGNORE_CASE)
    private val tag = Regex("<[^<>\\r\\n]{1,128}>")
    data class HtmlPreview(val markup: String, val unsupported: Int, val tagRanges: List<IntRange>)
    fun html(raw: String): HtmlPreview? {
        if (raw.length > AnEditorModel.MAX_TEXT) return null
        val ranges = ArrayList<IntRange>()
        var unsupported = 0
        val markup = buildString {
            var start = 0
            for (match in tag.findAll(raw)) {
                append(raw.substring(start, match.range.first).replace("<", "&lt;").replace(">", "&gt;"))
                val inside = match.value.substring(1, match.value.length - 1).trim()
                val normal = inside.lowercase(Locale.ROOT)
                val name = normal.removePrefix("/").removeSuffix("/").trim()
                val color = colorTag.matchEntire(inside)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
                when {
                    name in simple -> { append('<'); append(if (normal.startsWith('/')) "/" else ""); append(name); append('>') }
                    normal == "/font" -> append("</font>")
                    color != null -> append("<font color=\"$color\">")
                    else -> { unsupported++; append("&lt;"); append(inside.replace("&", "&amp;")); append("&gt;") }
                }
                if (ranges.size < 512) ranges += match.range
                start = match.range.last + 1
            }
            append(raw.substring(start).replace("<", "&lt;").replace(">", "&gt;"))
        }
        return HtmlPreview(markup, unsupported, ranges)
    }
    fun validColor(hex: String) = Regex("#[0-9a-fA-F]{6}").matches(hex)
    fun contrast(hex: String, white: Boolean): Double? {
        if (!validColor(hex)) return null
        fun linear(n: Int): Double { val x = n / 255.0; return if (x <= .04045) x / 12.92 else Math.pow((x + .055) / 1.055, 2.4) }
        val c = hex.substring(1).toInt(16)
        val l = .2126 * linear(c shr 16 and 255) + .7152 * linear(c shr 8 and 255) + .0722 * linear(c and 255)
        return if (white) 1.05 / (l + .05) else (l + .05) / .05
    }
    /** Conservative visual subset of native Table styling. These are not native-parser verdicts. */
    enum class TableStyleKind { DIMENSIONS, SIZE, ALIGNMENT, COLOR, REFERENCE, COMMAND }
    data class TableStyleField(val id: Int, val kind: TableStyleKind)
    val tableStyleFields = listOf(
        TableStyleField(2131755852, TableStyleKind.DIMENSIONS), // row heights
        TableStyleField(2131755854, TableStyleKind.DIMENSIONS), // column widths
        TableStyleField(2131755939, TableStyleKind.ALIGNMENT),
        TableStyleField(2131755887, TableStyleKind.SIZE),
        TableStyleField(2131755944, TableStyleKind.SIZE),
        TableStyleField(2131755839, TableStyleKind.COLOR),
        TableStyleField(2131755943, TableStyleKind.COLOR),
        TableStyleField(2131755885, TableStyleKind.REFERENCE),
        TableStyleField(2131755931, TableStyleKind.REFERENCE),
        TableStyleField(2131755937, TableStyleKind.REFERENCE),
        TableStyleField(2131755840, TableStyleKind.COMMAND),
        TableStyleField(2131755869, TableStyleKind.COMMAND))
    fun styleWarnings(kind: TableStyleKind, raw: String): String {
        if (raw.length > AnEditorModel.MAX_TEXT) return "Above editor limit"
        if (raw.isEmpty()) return "Empty: original defaults/behavior apply"
        if (AnEditorModel.unresolved(raw)) return "Tasker variable unresolved; preserved verbatim"
        return when (kind) {
            TableStyleKind.DIMENSIONS -> if (raw.split(',').let { it.size <= 128 && it.all { v -> v.toIntOrNull()?.let { n -> n > 0 } == true } })
                "Literal positive dimension list; native layout determines effective sizes" else "Not a supported literal dimension list; native interpretation unverified"
            TableStyleKind.SIZE -> if (raw.toIntOrNull()?.let { it > 0 } == true) "Literal positive size; actual rendering may differ" else "Not a supported literal size; native interpretation unverified"
            TableStyleKind.ALIGNMENT -> if (raw.split(',').let { it.size <= 40 && it.all { v -> v.lowercase(Locale.ROOT) in setOf("left", "center", "right") } })
                "Literal alignment list; native alignment selector may take precedence" else "Not a supported literal alignment list; native interpretation unverified"
            TableStyleKind.COLOR -> if (validColor(raw)) "Opaque RGB preview supported" else "Color preserved; preview supports #RRGGBB only"
            TableStyleKind.REFERENCE -> "Reference only; no file or URL is opened or checked"
            TableStyleKind.COMMAND -> "Command preserved; never executed by this editor"
        }
    }
    fun styleRgb(raw: String): Int? = if (validColor(raw)) (0xff000000L or raw.substring(1).toLong(16)).toInt() else null
    fun styleSampleSize(raw: String): Float? = raw.toIntOrNull()?.takeIf { it in 8..32 }?.toFloat()
    enum class Match { MATCH, NO_MATCH, UNUSED, UNRESOLVED, REGEX_NOT_EXECUTED, INVALID_REGEX, LIMIT }
    fun literalFilter(pattern: String, sample: String, exact: Boolean, caseInsensitive: Boolean, invert: Boolean, regex: Boolean): Match {
        if (pattern.length > 512 || sample.length > 2048) return Match.LIMIT
        if (pattern.isEmpty()) return Match.UNUSED
        if (AnEditorModel.unresolved(pattern)) return Match.UNRESOLVED
        if (regex) return try { Pattern.compile(pattern); Match.REGEX_NOT_EXECUTED } catch (_: Exception) { Match.INVALID_REGEX } catch (_: StackOverflowError) { Match.LIMIT }
        val matches = if (exact) sample.equals(pattern, caseInsensitive) else sample.contains(pattern, caseInsensitive)
        return if (matches xor invert) Match.MATCH else Match.NO_MATCH
    }
    enum class ScopeOverlap(val description: String) {
        UNKNOWN("Unknown scope: no literal app field or comparison supplied."), BROAD("Potential broad overlap: the app filter is empty."),
        SAME("Potential overlap: the same literal app name is present."), DIFFERENT("Different literal names; overlap is not ruled out under native matching."),
        UNRESOLVED("Tasker variable or oversized input; scope unresolved.")
    }
    fun scopeOverlap(configured: String?, comparison: String): ScopeOverlap = when {
        configured == null || comparison.isBlank() -> ScopeOverlap.UNKNOWN
        configured.length > 512 || comparison.length > 512 || AnEditorModel.unresolved(configured) || AnEditorModel.unresolved(comparison) -> ScopeOverlap.UNRESOLVED
        configured.isBlank() -> ScopeOverlap.BROAD
        configured.equals(comparison, ignoreCase = true) -> ScopeOverlap.SAME
        else -> ScopeOverlap.DIFFERENT
    }
    /** Exact 4.3.14 parser subset: I2/c.b and Util.R/T/V. Native String.split drops trailing empties.
     * Row separators pass through an unquoted regex split before literal flattening; only safe literals
     * are supported here. Never silently normalize an original unsupported layout. */
    private fun nativeList(raw: String, separator: String): List<String> =
        if (raw.isEmpty()) emptyList() else Pattern.compile(Pattern.quote(separator)).split(raw).toList()
    private fun safeRowSeparator(value: String): Boolean = value.none { it in "\\.^$|?*+()[]{}" }
    data class Table(val rows: List<List<String>>, val cellSeparator: String, val rowSeparator: String,
                     val columns: Int, val nativeColumns: Int?, val originalRaw: String) {
        fun encode(edited: List<List<String>>): String? {
            if (edited.size != rows.size || edited.indices.any { edited[it].size != rows[it].size }) return null
            return encodeCells(edited, columns)
        }
        fun encodeGrid(edited: List<List<String>>, newColumns: Int): String? {
            if (newColumns !in 1..40 || edited.isEmpty() || edited.any { it.size != newColumns }) return null
            return encodeCells(edited, newColumns)
        }
        private fun safeCells(edited: List<List<String>>): Boolean =
            edited.isNotEmpty() && edited.size <= 128 && edited.all { it.isNotEmpty() && it.size <= 40 } &&
            edited.sumOf { it.size } <= 256 && edited.all { row -> row.all { it.length <= 1024 &&
                !it.contains(cellSeparator) && (rowSeparator.isEmpty() || !it.contains(rowSeparator)) && !AnEditorModel.unresolved(it) } }
        private fun encodeCells(edited: List<List<String>>, newColumns: Int): String? {
            if (!safeCells(edited)) return null
            val result = if (rowSeparator.isEmpty()) edited.flatten().joinToString(cellSeparator)
                else edited.joinToString(rowSeparator) { it.joinToString(cellSeparator) }
            if (result.length > AnEditorModel.MAX_TEXT) return null
            // Reparse exactly the proposed representation. Empty/trailing cells must not disappear,
            // explicit single-row layouts may fall back to the configured original column count.
            val effectiveColumns = if (rowSeparator.isEmpty()) newColumns else nativeColumns
            val parsed = table(result, cellSeparator, rowSeparator, effectiveColumns) ?: return null
            return result.takeIf { parsed.rows == edited && result.isNotEmpty() }
        }
        /** Native commands use the same flattened separator; missing tail entries become null commands.
         * Preserve positional empties inside the array; refuse surplus commands rather than dropping them. */
        fun decodeCommands(raw: String): List<List<String>>? {
            if (raw.length > AnEditorModel.MAX_TEXT || AnEditorModel.unresolved(raw)) return null
            val flattened = if (rowSeparator.isNotEmpty() && originalRaw.contains(rowSeparator)) raw.replace(rowSeparator, cellSeparator) else raw
            val values = nativeList(flattened, cellSeparator)
            if (values.size > rows.sumOf { it.size } || values.any { it.length > 1024 }) return null
            var index = 0
            return rows.map { row -> row.map { values.getOrNull(index++).orEmpty() } }
        }
        fun encodeCommands(edited: List<List<String>>, textRows: List<List<String>>): String? {
            if (!safeCells(edited) || edited.map { it.size } != textRows.map { it.size }) return null
            val encoded = edited.flatten().dropLastWhile { it.isEmpty() }.joinToString(cellSeparator)
            return encoded.takeIf { it.length <= AnEditorModel.MAX_TEXT }
        }
        val rectangular get() = rows.all { it.size == columns }
    }
    /** Structural edits on rectangular literal grids only; callers explicitly confirm removal. */
    fun resizeGrid(rows: List<List<String>>, rowDelta: Int, columnDelta: Int): List<List<String>>? {
        val columns = rows.firstOrNull()?.size ?: return null
        if (columns !in 1..40 || rows.any { it.size != columns } || rowDelta !in -1..1 || columnDelta !in -1..1 || rowDelta != 0 && columnDelta != 0) return null
        val r = rows.size + rowDelta; val c = columns + columnDelta
        if (r !in 1..128 || c !in 1..40 || r*c > 256) return null
        return List(r) { y -> List(c) { x -> rows.getOrNull(y)?.getOrNull(x).orEmpty() } }
    }
    fun table(raw: String, cellSeparator: String, rowSeparator: String, columns: Int?): Table? {
        if (raw.length > AnEditorModel.MAX_TEXT || cellSeparator.isEmpty() || cellSeparator.length > 16 || rowSeparator.length > 16 ||
            AnEditorModel.unresolved(raw) || AnEditorModel.unresolved(cellSeparator) || AnEditorModel.unresolved(rowSeparator) ||
            rowSeparator.isNotEmpty() && (!safeRowSeparator(rowSeparator) || rowSeparator.contains(cellSeparator) || cellSeparator.contains(rowSeparator))) return null
        val explicit = rowSeparator.isNotEmpty() && raw.contains(rowSeparator)
        val rows: List<List<String>>
        val actualColumns: Int
        if (explicit) {
            // The native engine determines columns from the first row, then flattens and chunks.
            // Refuse representations that cannot round-trip without moving a cell to another row.
            rows = raw.split(rowSeparator).map { it.split(cellSeparator) }
            actualColumns = rows.first().size
            val nativeFirst = nativeList(raw.substringBefore(rowSeparator), cellSeparator)
            if (nativeFirst.size != actualColumns || rows.any { it.size != actualColumns }) return null
        } else {
            actualColumns = columns?.takeIf { it in 1..40 } ?: return null
            rows = if (raw.isEmpty()) listOf(List(actualColumns) { "" }) else raw.split(cellSeparator).chunked(actualColumns)
        }
        if (actualColumns !in 1..40 || rows.size > 128 || rows.any { it.size > 40 || it.any { c -> c.length > 1024 } } || rows.sumOf { it.size } > 256) return null
        val native = nativeList(if (explicit) raw.replace(rowSeparator, cellSeparator) else raw, cellSeparator)
        if (raw.isNotEmpty() && rows.flatten() != native) return null
        return Table(rows, cellSeparator, rowSeparator, actualColumns, columns, raw)
    }

}
