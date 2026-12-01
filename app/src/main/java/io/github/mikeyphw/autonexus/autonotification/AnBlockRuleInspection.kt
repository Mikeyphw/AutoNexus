package io.github.mikeyphw.autonexus.autonotification

import android.database.sqlite.SQLiteDatabase
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.preference.PreferenceActivity
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit, read-only inspection of the APK-proven v3 BlockFilterForDB. Never opens
 * the original helper (which can create/migrate a DB), executes a rule, or returns rule text. */
@Suppress("DEPRECATION")
internal object AnBlockRuleInspection {
    private const val DB = "BlockFilterForDB"
    private const val VERSION = 3
    private const val LIMIT = 64
    private const val MAX_FILE = 8L * 1024 * 1024
    private const val TIMEOUT_MS = 2500L
    private val running = AtomicBoolean(false)
    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+")
    fun literalPackage(value: String) = value.length in 3..255 && packagePattern.matches(value)
    // Every projected column is an integer classification, not a stored string. Parameter binding
    // is required; SQL has no dynamic identifiers or user-provided operators. LIMIT 65 detects clipping.
    internal const val PROJECTION = "SELECT CASE WHEN packageName IS NULL OR packageName = '' THEN 0 WHEN typeof(packageName) != 'text' THEN 3 WHEN packageName = ? COLLATE BINARY THEN 1 ELSE 2 END, " +
        "CASE WHEN typeof(isBlocked) = 'integer' AND isBlocked = 1 THEN 1 WHEN typeof(isBlocked) = 'integer' AND isBlocked = 0 THEN 0 ELSE 2 END, " +
        "CASE WHEN (title IS NULL OR title = '') AND (text IS NULL OR text = '') AND (idToBlock IS NULL OR idToBlock = '') AND priority IS NULL THEN 0 ELSE 1 END " +
        "FROM BlockFilterForDB LIMIT 65"
    // A separate exact-key query avoids treating a clipped global sample as absence.
    // Conservative: an empty-but-non-null predicate can still interact with native inversion.
    internal const val EXACT_PROJECTION = "SELECT 1, CASE WHEN typeof(isBlocked) = 'integer' AND isBlocked = 1 THEN 1 WHEN typeof(isBlocked) = 'integer' AND isBlocked = 0 THEN 0 ELSE 2 END, " +
        "CASE WHEN title IS NULL AND text IS NULL AND idToBlock IS NULL AND priority IS NULL THEN 0 ELSE 1 END " +
        "FROM BlockFilterForDB WHERE typeof(packageName) = 'text' AND packageName = ? COLLATE BINARY LIMIT 65"
    /** Synthetic witness only. Empty title/text are explicit empty values; null means not supplied.
     * Native f0 treats a null filter as skipped, empty non-null as true before inversion.
     * Restrict literal matching to reviewed ASCII tokens; complex native regex, variables,
     * locale-dependent text and malformed storage are UNKNOWN, never false positives. */
    data class Sample(val title: String?, val text: String?, val id: Int?, val priority: Int?) {
        fun valid() = listOfNotNull(title, text).all { it.length <= 2048 && '\u0000' !in it } && (priority == null || priority in -2..2)
        internal fun arguments(pkg: String): Array<String> = arrayOf(pkg, title.orEmpty(), if (title == null) "0" else "1",
            text.orEmpty(), if (text == null) "0" else "1", id?.toString().orEmpty(), priority?.toString().orEmpty(),
            if ("ABCDEFGHIJKLMNOPQRSTUVWXYZ".lowercase(java.util.Locale.getDefault()) == "abcdefghijklmnopqrstuvwxyz") "1" else "0")
    }
    enum class Predicate { EXCLUDED, SATISFIED, UNKNOWN, UNUSED }
    enum class Witness(val label: String) {
        NONE("No active exact-key Block rule matches this synthetic sample"),
        MATCH("Active exact-key Block rule matches the supported synthetic predicates"),
        UNKNOWN("No definitive overlap: unsupported predicates, duplicate or invalid storage, or incomplete inspection")
    }
    data class RuleWitness(val title: Predicate, val text: Predicate, val id: Predicate, val priority: Predicate) {
        val outcome: Witness get() = when {
            listOf(title,text,id,priority).any { it == Predicate.EXCLUDED } -> Witness.NONE
            listOf(title,text,id,priority).any { it == Predicate.UNKNOWN } -> Witness.UNKNOWN
            else -> Witness.MATCH
        }
    }
    // SQLite evaluates only the reviewed literal subset and returns integer classifications.
    // The sample is bound, never interpolated. Do not execute stored regular expressions.
    internal const val SAMPLE_PROJECTION = """WITH sample(packageKey,sampleTitle,sampleTitleKnown,sampleText,sampleTextKnown,sampleId,samplePriority,asciiLocale) AS (VALUES(?,?,?,?,?,?,?,?))
SELECT 1, CASE WHEN typeof(isBlocked)='integer' AND isBlocked=1 THEN 1 WHEN typeof(isBlocked)='integer' AND isBlocked=0 THEN 0 ELSE 2 END,
CASE WHEN title IS NULL AND text IS NULL AND idToBlock IS NULL AND priority IS NULL THEN 0 ELSE 1 END,
CASE WHEN title IS NULL THEN 3 WHEN (simpleMode IS NOT NULL AND (typeof(simpleMode)!='integer' OR simpleMode NOT IN (0,1))) OR (titleInvert IS NOT NULL AND (typeof(titleInvert)!='integer' OR titleInvert NOT IN (0,1))) OR (titleCaseInsensitive IS NOT NULL AND (typeof(titleCaseInsensitive)!='integer' OR titleCaseInsensitive NOT IN (0,1))) OR (titleRegex IS NOT NULL AND (typeof(titleRegex)!='integer' OR titleRegex NOT IN (0,1))) OR (titleExact IS NOT NULL AND (typeof(titleExact)!='integer' OR titleExact NOT IN (0,1))) THEN 2 WHEN typeof(title)!='text' OR length(CAST(title AS BLOB))>512 THEN 2 WHEN title='' THEN CASE WHEN (NOT (COALESCE(simpleMode,0)=1) AND COALESCE(titleInvert,0)=1) THEN 0 ELSE 1 END WHEN sampleTitleKnown!='1' OR title GLOB '*[^A-Za-z0-9_-]*' OR sampleTitle GLOB '*[^ -~]*' OR instr(sampleTitle,char(0))>0 OR instr(title,char(0))>0 OR (((COALESCE(simpleMode,0)=1) OR COALESCE(titleCaseInsensitive,0)=1) AND asciiLocale!='1') OR ((NOT (COALESCE(simpleMode,0)=1) AND COALESCE(titleExact,0)=1) AND (NOT (COALESCE(simpleMode,0)=1) AND COALESCE(titleRegex,0)=1)) THEN 2 WHEN ((CASE WHEN ((NOT (COALESCE(simpleMode,0)=1) AND COALESCE(titleExact,0)=1)) AND NOT ((NOT (COALESCE(simpleMode,0)=1) AND COALESCE(titleRegex,0)=1)) THEN CASE WHEN ((COALESCE(simpleMode,0)=1) OR COALESCE(titleCaseInsensitive,0)=1) THEN lower(sampleTitle)=lower(title) COLLATE BINARY ELSE sampleTitle=title COLLATE BINARY END ELSE CASE WHEN ((COALESCE(simpleMode,0)=1) OR COALESCE(titleCaseInsensitive,0)=1) THEN instr(lower(sampleTitle),lower(title))>0 ELSE instr(sampleTitle,title)>0 END END) != ((NOT (COALESCE(simpleMode,0)=1) AND COALESCE(titleInvert,0)=1))) THEN 1 ELSE 0 END,
CASE WHEN text IS NULL THEN 3 WHEN (simpleMode IS NOT NULL AND (typeof(simpleMode)!='integer' OR simpleMode NOT IN (0,1))) OR (textInvert IS NOT NULL AND (typeof(textInvert)!='integer' OR textInvert NOT IN (0,1))) OR (textCaseInsensitive IS NOT NULL AND (typeof(textCaseInsensitive)!='integer' OR textCaseInsensitive NOT IN (0,1))) OR (textRegex IS NOT NULL AND (typeof(textRegex)!='integer' OR textRegex NOT IN (0,1))) OR (textExact IS NOT NULL AND (typeof(textExact)!='integer' OR textExact NOT IN (0,1))) THEN 2 WHEN typeof(text)!='text' OR length(CAST(text AS BLOB))>512 THEN 2 WHEN text='' THEN CASE WHEN (NOT (COALESCE(simpleMode,0)=1) AND COALESCE(textInvert,0)=1) THEN 0 ELSE 1 END WHEN sampleTextKnown!='1' OR text GLOB '*[^A-Za-z0-9_-]*' OR sampleText GLOB '*[^ -~]*' OR instr(sampleText,char(0))>0 OR instr(text,char(0))>0 OR (((COALESCE(simpleMode,0)=1) OR COALESCE(textCaseInsensitive,0)=1) AND asciiLocale!='1') OR ((NOT (COALESCE(simpleMode,0)=1) AND COALESCE(textExact,0)=1) AND (NOT (COALESCE(simpleMode,0)=1) AND COALESCE(textRegex,0)=1)) THEN 2 WHEN ((CASE WHEN ((NOT (COALESCE(simpleMode,0)=1) AND COALESCE(textExact,0)=1)) AND NOT ((NOT (COALESCE(simpleMode,0)=1) AND COALESCE(textRegex,0)=1)) THEN CASE WHEN ((COALESCE(simpleMode,0)=1) OR COALESCE(textCaseInsensitive,0)=1) THEN lower(sampleText)=lower(text) COLLATE BINARY ELSE sampleText=text COLLATE BINARY END ELSE CASE WHEN ((COALESCE(simpleMode,0)=1) OR COALESCE(textCaseInsensitive,0)=1) THEN instr(lower(sampleText),lower(text))>0 ELSE instr(sampleText,text)>0 END END) != ((NOT (COALESCE(simpleMode,0)=1) AND COALESCE(textInvert,0)=1))) THEN 1 ELSE 0 END,
CASE WHEN idToBlock IS NULL THEN 3 WHEN typeof(idToBlock)!='text' OR sampleId='' THEN 2 WHEN idToBlock='' THEN CASE WHEN sampleId='0' THEN 1 ELSE 0 END WHEN length(idToBlock)>11 OR idToBlock!=CAST(CAST(idToBlock AS INTEGER) AS TEXT) COLLATE BINARY OR CAST(idToBlock AS INTEGER) NOT BETWEEN -2147483648 AND 2147483647 THEN 2 WHEN sampleId=idToBlock COLLATE BINARY THEN 1 ELSE 0 END,
CASE WHEN simpleMode IS NOT NULL AND (typeof(simpleMode)!='integer' OR simpleMode NOT IN (0,1)) THEN 2 WHEN simpleMode=1 OR priority IS NULL THEN 3 WHEN typeof(priority)!='integer' OR priority NOT BETWEEN -2147483648 AND 2147483647 OR samplePriority='' THEN 2 WHEN priority=CAST(samplePriority AS INTEGER) THEN 1 ELSE 0 END
FROM BlockFilterForDB CROSS JOIN sample WHERE typeof(packageName)='text' AND packageName=packageKey COLLATE BINARY LIMIT 65"""
    enum class Status { COMPLETE, TRUNCATED, UNAVAILABLE, TIMED_OUT }
    enum class KeyImpact(val description: String) {
        UNKNOWN("No definitive exact-key conclusion"),
        ABSENT("No stored row for this exact package key"),
        INACTIVE("Stored row is inactive; not an active block or an allow override"),
        ACTIVE_NO_STORED_RESTRICTIONS("Active block; no stored title, text, ID or priority restriction"),
        ACTIVE_RESTRICTED("Active block with stored restrictions; overlap depends on the original predicates"),
        DUPLICATE("Multiple rows for the same native key; ambiguous storage"),
        OPPOSING_FLAGS("Multiple rows with opposing active/inactive flags; inconsistent exact-key storage"),
        INVALID_FLAG("Stored flag not recognized; no active-rule conclusion")
    }
    data class Result(val status: Status, val examined: Int = 0, val exactBlocked: Int = 0,
                      val exactUnblocked: Int = 0, val exactUnknown: Int = 0, val exactConstrained: Int = 0,
                      val emptyOrUnknownKey: Int = 0, val exactScope: Boolean = false, val predicates: RuleWitness? = null) {
        val witness: Witness get() = when {
            !exactScope || status != Status.COMPLETE || exactUnknown != 0 || examined > 1 -> Witness.UNKNOWN
            exactBlocked == 0 -> Witness.NONE
            else -> predicates?.outcome ?: Witness.UNKNOWN
        }
        val impact: KeyImpact get() = when {
            !exactScope || status != Status.COMPLETE -> KeyImpact.UNKNOWN
            exactBlocked > 0 && exactUnblocked > 0 -> KeyImpact.OPPOSING_FLAGS
            examined > 1 -> KeyImpact.DUPLICATE
            exactUnknown > 0 -> KeyImpact.INVALID_FLAG
            exactUnblocked == 1 -> KeyImpact.INACTIVE
            exactBlocked == 1 && exactConstrained == 0 -> KeyImpact.ACTIVE_NO_STORED_RESTRICTIONS
            exactBlocked == 1 -> KeyImpact.ACTIVE_RESTRICTED
            examined == 0 -> KeyImpact.ABSENT
            else -> KeyImpact.UNKNOWN
        }
    }
    internal fun classify(rows: List<Triple<Int, Int, Int>>, exactScope: Boolean = false): Result {
        if (rows.size > LIMIT + 1 || rows.any { (key, blocked, constrained) -> key !in 0..3 || (exactScope && key != 1) || blocked !in 0..2 || constrained !in 0..1 })
            return Result(Status.UNAVAILABLE)
        val subset = rows.take(LIMIT)
        val exact = subset.filter { it.first == 1 }
        return Result(if (rows.size > LIMIT) Status.TRUNCATED else Status.COMPLETE, subset.size,
            exact.count { it.second == 1 }, exact.count { it.second == 0 }, exact.count { it.second == 2 },
            exact.count { it.third == 1 }, subset.count { it.first == 0 || it.first == 3 }, exactScope)
    }
    private fun inspect(activity: PreferenceActivity, pkg: String, signal: CancellationSignal, exactScope: Boolean, sample: Sample?): Result {
        val original = activity.getDatabasePath(DB)
        val file = original.canonicalFile
        // Do not follow a substituted filename or symlink outside the original database directory.
        if (file.parentFile != original.parentFile?.canonicalFile || file.name != DB || !file.isFile || file.length() !in 1..MAX_FILE ||
            listOf("-wal", "-journal", "-shm").any { java.io.File(file.path + it).let { f -> f.exists() && (!f.isFile || f.length() > MAX_FILE || f.canonicalFile.parentFile != file.parentFile || f.canonicalFile.name != f.name) } })
            return Result(Status.UNAVAILABLE)
        signal.throwIfCanceled()
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
            if (!db.isReadOnly || db.version != VERSION) return Result(Status.UNAVAILABLE)
            db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'BlockFilterForDB' LIMIT 2", null, signal).use { c ->
                if (!c.moveToNext() || c.getInt(0) != 1 || c.moveToNext()) return Result(Status.UNAVAILABLE)
            }
            val rows = ArrayList<Triple<Int, Int, Int>>(LIMIT + 1)
            var witness: RuleWitness? = null
            db.rawQuery(if (sample != null) SAMPLE_PROJECTION else if (exactScope) EXACT_PROJECTION else PROJECTION, if (sample != null) sample.arguments(pkg) else arrayOf(pkg), signal).use { c ->
                while (c.moveToNext()) {
                    signal.throwIfCanceled()
                    if (rows.size >= LIMIT + 1 || (0..2).any { c.isNull(it) }) return Result(Status.UNAVAILABLE)
                    rows += Triple(c.getInt(0), c.getInt(1), c.getInt(2))
                    if (sample != null) {
                        val values = (3..6).map { i -> if (c.isNull(i)) null else Predicate.entries.getOrNull(c.getInt(i)) }
                        if (values.any { it == null }) return Result(Status.UNAVAILABLE)
                        if (rows.size == 1) witness = RuleWitness(values[0]!!, values[1]!!, values[2]!!, values[3]!!)
                    }
                }
            }
            signal.throwIfCanceled()
            val result = classify(rows, exactScope)
            return result.copy(predicates = witness.takeIf { result.status == Status.COMPLETE && result.examined == 1 && result.exactBlocked == 1 })
        }
    }
    fun request(activity: PreferenceActivity, pkg: String, exactScope: Boolean = false, sample: Sample? = null, finish: (PreferenceActivity, Result) -> Unit): Boolean {
        if (activity.packageName != AnIdentity.target.pkg || AnEditorModel.family(activity.javaClass.name) !in setOf("Block", "Snooze") ||
            !literalPackage(pkg) || (sample != null && (!exactScope || !sample.valid())) || !AnDraftLifecycle.isResumed(activity) || activity.isFinishing || activity.isDestroyed || !running.compareAndSet(false, true)) return false
        val owner = WeakReference(activity)
        val signal = CancellationSignal()
        val done = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        val timeout = Runnable {
            if (done.compareAndSet(false, true)) {
                // Cancellation may acquire a platform lock, so never run it on the UI thread.
                try { Thread({ try { signal.cancel() } catch (_: Exception) {} }, "AutoNexus-AN-block-cancel").apply { isDaemon = true; start() } } catch (_: Exception) {}
                owner.get()?.let { a -> if (!a.isFinishing && !a.isDestroyed && AnDraftLifecycle.isResumed(a)) finish(a, Result(Status.TIMED_OUT)) }
            }
        }
        return try {
            if (!handler.postDelayed(timeout, TIMEOUT_MS)) { running.set(false); return false }
            Thread({
                val result = try { inspect(activity, pkg, signal, exactScope, sample) } catch (_: Exception) { Result(Status.UNAVAILABLE) }
                try { if (!handler.post {
                    handler.removeCallbacks(timeout)
                    running.set(false)
                    if (done.compareAndSet(false, true)) owner.get()?.let { a ->
                        if (!a.isFinishing && !a.isDestroyed && AnDraftLifecycle.isResumed(a)) finish(a, result)
                    }
                }) running.set(false) } catch (_: Exception) { running.set(false) }
            }, "AutoNexus-AN-block-inspection").apply { isDaemon = true; start() }
            true
        } catch (_: Exception) { done.set(true); handler.removeCallbacks(timeout); running.set(false); false }
    }
}
