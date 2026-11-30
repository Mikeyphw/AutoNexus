package io.github.mikeyphw.autonexus.autonotification

import android.graphics.Typeface
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.SpannedString
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import kotlin.math.pow

/** Restore only reviewed style families onto exactly the characters already visible. */
object AnSpanRestore {
    const val MAX_SPANS = 128
    const val BOLD_ITALIC = 1
    const val UNDERLINE = 2
    const val STRIKE = 4
    const val COLOR = 8
    private val types = listOf(StyleSpan::class.java, UnderlineSpan::class.java, StrikethroughSpan::class.java, ForegroundColorSpan::class.java)
    data class Style(val kind: Int, val start: Int, val end: Int, val value: Int = 0)
    data class Change(val text: CharSequence, val restoredMask: Int)
    data class Result(val change: Change?, val reason: AnTrace.Reason)
    private fun skipped(reason: AnTrace.Reason) = Result(null, reason)
    fun opaque(color: Int): Boolean = color ushr 24 == 255
    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val v = (color shr shift and 255) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return channel(16) * 0.2126 + channel(8) * 0.7152 + channel(0) * 0.0722
    }
    /** Preserve colors only when both source and known opaque row background meet contrast. */
    fun safeColor(color: Int, background: Int?): Boolean {
        if (background == null || !opaque(color) || !opaque(background)) return false
        val a = luminance(color); val b = luminance(background)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05) >= 4.5
    }
    // Adjust brightness, never alpha, hue family or text, when an exact color would be unreadable.
    fun contrastColor(color: Int, background: Int?): Int? {
        if (background == null || !opaque(color) || !opaque(background)) return null
        if (safeColor(color, background)) return color
        fun blend(toward: Int, step: Int): Int {
            fun channel(shift: Int) = (((color shr shift and 255) * (255 - step) + (toward shr shift and 255) * step + 127) / 255) shl shift
            return (255 shl 24) or channel(16) or channel(8) or channel(0)
        }
        fun candidate(toward: Int): Pair<Int, Int>? {
            if (!safeColor(toward, background)) return null
            var low = 0; var high = 255
            while (low < high) {
                val mid = (low + high) / 2
                if (safeColor(blend(toward, mid), background)) high = mid else low = mid + 1
            }
            val adjusted = blend(toward, low)
            return if (safeColor(adjusted, background)) low to adjusted else null
        }
        return listOfNotNull(candidate(0xff000000.toInt()), candidate(0xffffffff.toInt())).minByOrNull { it.first }?.second
    }
    private fun stable(value: CharSequence) = value is String || value.javaClass == SpannedString::class.java ||
        value.javaClass == SpannableString::class.java || value.javaClass == SpannableStringBuilder::class.java
    // TextView may return PrecomputedText or another Android-owned Spanned wrapper.
    // A name alone is not trust: require the same defining loader as the platform interface.
    private fun frameworkSpanned(value: CharSequence): Boolean = value is Spanned &&
        value.javaClass.classLoader === Spanned::class.java.classLoader &&
        value.javaClass.name.startsWith("android.text.")
    fun visibleRepresentation(value: CharSequence?): String = when {
        value == null -> "ABSENT"
        value is String -> "java.lang.String"
        frameworkSpanned(value) -> value.javaClass.name.takeIf(AnTrace::validRepresentation) ?: "UNVERIFIED"
        else -> "UNVERIFIED"
    }
    private fun visibleSupported(value: CharSequence) = stable(value) || frameworkSpanned(value)
    private fun bounded(value: CharSequence): Boolean = value.length in 1..AnTrace.MAX_TEXT &&
        (value !is Spanned || value.getSpans(0, value.length, Any::class.java).size <= MAX_SPANS)
    fun mask(text: CharSequence?): Int {
        if (text !is Spanned || text.length > AnTrace.MAX_TEXT) return 0
        var mask = 0
        for ((index, type) in types.withIndex()) {
            if (text.nextSpanTransition(0, text.length + 1, type) <= text.length) mask = mask or (1 shl index)
        }
        return mask
    }
    private fun styles(text: Spanned): List<Style>? {
        val result = ArrayList<Style>()
        for ((index, type) in types.withIndex()) {
            val spans = text.getSpans(0, text.length, type)
            if (spans.size + result.size > MAX_SPANS) return null
            for (s in spans) {
                if (s.javaClass != type) continue // no custom subclasses or behavior
                val start = text.getSpanStart(s); val end = text.getSpanEnd(s)
                if (start < 0 || end <= start || end > text.length) return null
                val value = when (s) {
                    is StyleSpan -> s.style.takeIf { it in Typeface.BOLD..Typeface.BOLD_ITALIC } ?: continue
                    is ForegroundColorSpan -> s.foregroundColor
                    else -> 0
                }
                result.add(Style(1 shl index, start, end, value))
            }
        }
        return result.distinct()
    }
    fun plan(source: List<Style>, visibleMask: Int, length: Int, background: Int?): List<Style> {
        if (length !in 1..AnTrace.MAX_TEXT || source.size > MAX_SPANS || source.any {
                it.start < 0 || it.end <= it.start || it.end > length || it.kind !in setOf(BOLD_ITALIC, UNDERLINE, STRIKE, COLOR) ||
                    (it.kind == BOLD_ITALIC && it.value !in 1..3) || (it.kind in setOf(UNDERLINE, STRIKE) && it.value != 0)
            }) return emptyList()
        return source.distinct().filter { visibleMask and it.kind == 0 }.mapNotNull {
            if (it.kind == COLOR) contrastColor(it.value, background)?.let { color -> it.copy(value = color) } else it
        }
    }
    fun evaluate(source: CharSequence?, visible: CharSequence?, background: Int?): Result {
        if (source !is Spanned) return skipped(AnTrace.Reason.SOURCE_NOT_SPANNED)
        if (!stable(source)) return skipped(AnTrace.Reason.SOURCE_TYPE)
        if (visible == null || !visibleSupported(visible)) return skipped(AnTrace.Reason.VISIBLE_TYPE)
        if (source.length !in 1..AnTrace.MAX_TEXT || visible.length !in 1..AnTrace.MAX_TEXT)
            return skipped(AnTrace.Reason.LENGTH_LIMIT)
        if (!source.toString().contentEquals(visible)) return skipped(AnTrace.Reason.TEXT_MISMATCH)
        if (!bounded(source) || !bounded(visible)) return skipped(AnTrace.Reason.SPAN_LIMIT_OR_RANGE)
        // The source remains exact-type gated. Copy framework-owned visible wrappers and
        // mutable buffers to immutable snapshots, never apply source objects.
        val sourceCopy = SpannedString(source)
        if (visible is Spanned && visible.getSpans(0, visible.length, Any::class.java).any {
                val start = visible.getSpanStart(it); val end = visible.getSpanEnd(it)
                start < 0 || end < start || end > visible.length
            }) return skipped(AnTrace.Reason.SPAN_LIMIT_OR_RANGE)
        val visibleCopy = if (visible is Spanned) SpannedString(visible) else visible.toString()
        if (!sourceCopy.toString().contentEquals(visibleCopy) ||
            !sourceCopy.toString().contentEquals(source) || !visibleCopy.toString().contentEquals(visible))
            return skipped(AnTrace.Reason.TEXT_MISMATCH)
        val reviewed = styles(sourceCopy) ?: return skipped(AnTrace.Reason.SPAN_LIMIT_OR_RANGE)
        if (reviewed.isEmpty()) return skipped(AnTrace.Reason.NO_REVIEWED_SPANS)
        val existingMask = mask(visibleCopy)
        val eligible = reviewed.filter { existingMask and it.kind == 0 }
        if (eligible.isEmpty()) return skipped(AnTrace.Reason.ALREADY_STYLED)
        val missing = plan(reviewed, existingMask, visibleCopy.length, background)
        if (missing.isEmpty()) return skipped(AnTrace.Reason.COLOR_UNSAFE)
        val retained = if (visibleCopy is Spanned) visibleCopy.getSpans(0, visibleCopy.length, Any::class.java).size else 0
        if (retained + missing.size > MAX_SPANS) return skipped(AnTrace.Reason.SPAN_LIMIT_OR_RANGE)
        val result = SpannableString(visibleCopy)
        var restored = 0
        for (s in missing) {
            val span = when (s.kind) {
                BOLD_ITALIC -> StyleSpan(s.value)
                UNDERLINE -> UnderlineSpan()
                STRIKE -> StrikethroughSpan()
                COLOR -> ForegroundColorSpan(s.value)
                else -> return skipped(AnTrace.Reason.SPAN_LIMIT_OR_RANGE)
            }
            result.setSpan(span, s.start, s.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            restored = restored or s.kind
        }
        val reason = if (eligible.count { it.kind == COLOR } > missing.count { it.kind == COLOR })
            AnTrace.Reason.COLOR_DEFERRED else AnTrace.Reason.NONE
        return Result(Change(SpannedString(result), restored), reason)
    }
    fun restore(source: CharSequence?, visible: CharSequence?, background: Int?): Change? =
        evaluate(source, visible, background).change
}
