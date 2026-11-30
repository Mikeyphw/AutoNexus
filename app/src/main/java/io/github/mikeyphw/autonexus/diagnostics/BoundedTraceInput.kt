package io.github.mikeyphw.autonexus.diagnostics

import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.ZipInputStream

/** User-selected export only. Stream ZIP entries, never extract, persist or expose their contents. */
object BoundedTraceInput {
    const val ZIP_COMPRESSED_MAX = 24L * 1024 * 1024
    const val ZIP_EXPANDED_MAX = 96L * 1024 * 1024
    const val ZIP_LOG_MAX = 8L * 1024 * 1024
    const val ZIP_ENTRY_MAX = 256
    const val ZIP_LINE_MAX = 250_000
    data class Result(val records: List<String>, val clipped: Boolean, val zip: Boolean, val inspected: Int)
    private val logName = Regex("""log(?:\.old)?/(?:verbose|modules)_[A-Za-z0-9_.:\-]{1,100}\.log""")
    private class Limit(input: InputStream, private val max: Long) : FilterInputStream(input) {
        private var remaining = max
        override fun read(): Int {
            if (remaining == 0L) throw IOException("Input bound")
            return super.read().also { if (it >= 0) remaining-- }
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (remaining == 0L) throw IOException("Input bound")
            return super.read(b, off, minOf(len.toLong(), remaining).toInt()).also { if (it > 0) remaining -= it }
        }
        override fun skip(n: Long): Long = super.skip(minOf(n, remaining)).also { remaining -= it }
    }
    private class Scanner(maxChars: Int, private val recordMax: Int, markers: List<String>, private val normalize: (String) -> String?) {
        // Keep only possible closed records, not complete log text or unrelated ZIP members.
        val records = ArrayList<String>()
        var clipped = false
        private val line = ByteArray(maxChars * 4)
        private var count = 0
        private var overlong = false
        var lines = 0; private set
        private val tokens = markers.map { it.toByteArray(Charsets.US_ASCII) }
        private val progress = IntArray(tokens.size)
        private var markerSeen = false
        fun accept(bytes: ByteArray, size: Int, maxLines: Int) {
            for (i in 0 until size) {
                val b = bytes[i]
                if (b == 10.toByte()) { finish(maxLines); continue }
                if (!markerSeen) {
                    for (j in tokens.indices) {
                        val token = tokens[j]
                        progress[j] = if (b == token[progress[j]]) progress[j] + 1 else if (b == token[0]) 1 else 0
                        if (progress[j] == token.size) { markerSeen = true; break }
                    }
                }
                if (count < line.size) line[count++] = b else overlong = true
            }
        }
        fun finish(maxLines: Int) {
            if (++lines > maxLines) throw IOException("Line bound")
            val text = String(line, 0, count, Charsets.UTF_8).trimEnd('\r')
            if (markerSeen) {
                if (records.size >= recordMax) throw IOException("Record bound")
                if (overlong) { clipped = true } else normalize(text)?.let(records::add)
            }
            count = 0; overlong = false; progress.fill(0); markerSeen = false
        }
        fun abandonPartial() { count = 0; overlong = false; progress.fill(0); markerSeen = false; clipped = true }
        fun result(zip: Boolean) = Result(records.toList(), clipped, zip, lines)
    }
    fun scan(input: InputStream, maxBytes: Int, maxLines: Int, maxChars: Int, recordMax: Int,
             markers: List<String>, normalize: (String) -> String?): Result {
        val scan = Scanner(maxChars, recordMax, markers, normalize)
        var zip = false
        try {
            val source = PushbackInputStream(BufferedInputStream(Limit(input, ZIP_COMPRESSED_MAX)), 4)
            val header = ByteArray(4)
            var size = 0
            while (size < 4) {
                val n = source.read(header, size, 4 - size)
                if (n <= 0) break
                size += n
            }
            source.unread(header, 0, size)
            zip = size == 4 && header[0] == 80.toByte() && header[1] == 75.toByte() &&
                ((header[2] == 3.toByte() && header[3] == 4.toByte()) ||
                 (header[2] == 5.toByte() && header[3] == 6.toByte()))
            val buffer = ByteArray(8192)
            if (!zip) {
                var total = 0
                while (total < maxBytes) {
                    val n = source.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                    if (n < 0) break
                    if (n == 0) throw IOException("Empty read")
                    total += n; scan.accept(buffer, n, maxLines)
                }
                if (total == maxBytes && source.read() != -1) scan.abandonPartial()
                else scan.finish(maxLines)
            } else {
                var total = 0L
                var entries = 0
                val selected = HashSet<String>()
                ZipInputStream(source).use { archive ->
                    while (true) {
                        val e = archive.nextEntry ?: break
                        if (++entries > ZIP_ENTRY_MAX) throw IOException("Entry bound")
                        val include = !e.isDirectory && logName.matches(e.name)
                        if (include && !selected.add(e.name)) throw IOException("Duplicate log member")
                        var entryBytes = 0L
                        while (true) {
                            val n = archive.read(buffer, 0, minOf(buffer.size.toLong(), ZIP_EXPANDED_MAX - total + 1).toInt())
                            if (n < 0) break
                            if (n == 0) throw IOException("Empty read")
                            total += n; entryBytes += n
                            if (total > ZIP_EXPANDED_MAX || include && entryBytes > ZIP_LOG_MAX) throw IOException("Expanded bound")
                            if (include) scan.accept(buffer, n, ZIP_LINE_MAX)
                        }
                        if (include) scan.finish(ZIP_LINE_MAX)
                        archive.closeEntry()
                    }
                }
                if (selected.isEmpty()) scan.clipped = true
            }
        } catch (_: Exception) { scan.abandonPartial() }
        return scan.result(zip)
    }
}
