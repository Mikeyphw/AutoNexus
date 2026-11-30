package io.github.mikeyphw.autonexus.termuxtasker

/** Pure source/identity/trace contract. No shell commands, intents or Tasker payloads enter logs. */
object TraceProtocol {
    const val SCHEMA_VERSION = 1
    const val PLUGIN = "com.termux.tasker"
    const val VERSION_NAME = "0.9.0"
    const val VERSION_CODE = 1002L
    // SHA-256 of the single F-Droid signing certificate in the supplied v0.9.0 APK.
    const val CERTIFICATE_SHA256 = "228fb2cfe90831c1499ec3ccaf61e96e8e1ce70766b9474672ce427334d41c42"
    const val MAX_EVENTS_PER_PROCESS = 160

    enum class Process { EDITOR, BACKGROUND, HOST, TERMUX }
    enum class Phase {
        ATTACHED, RECEIVER_ENTER, RECEIVER_RETURN, DISPATCH_ENTER, DISPATCH_RETURN,
        RESULT_SERVICE_ENTER, RESULT_SERVICE_RETURN,
        RESULT_HELPER_ENTER, RESULT_HELPER_RETURN, CALLBACK_ENTER, CALLBACK_RETURN,
        INCOMPATIBLE, HOOK_UNAVAILABLE,
        HOST_REQUEST, HOST_DEADLINE, HOST_SUBMIT, HOST_SUBMIT_RETURN, HOST_TIMEOUT,
        HOST_CALLBACK_ENTER, HOST_CALLBACK_RETURN, HOST_RESULT_ENTER, HOST_RESULT_RETURN,
        TERMUX_START_ENTER, TERMUX_START_RETURN, TERMUX_EXEC_ENTER, TERMUX_EXEC_RETURN,
        TERMUX_RESULT_ENTER, TERMUX_RESULT_RETURN, SETTINGS_UNAVAILABLE, RESULT_LENGTHS,
        ATTESTATION_BEGIN, ATTESTATION_END, HOOKS_READY, HOST_POLICY, HOST_SETTINGS
    }
    enum class Outcome { OBSERVED, RETURNED, THROW_SECURITY, THROW_ARGUMENT, THROW_RUNTIME,
        THROW_OTHER, RESULT_PENDING, RESULT_FAILED, RESULT_OK, RESULT_OTHER,
        CALLBACK_SENT_LOCAL, CALLBACK_FALSE, UNAVAILABLE, EXTENDED, UNCHANGED, WAIT_REGISTERED,
        WAIT_NOT_REGISTERED, DEADLINE_EXPIRED, LATE_CALLBACK, NO_MATCHING_HANDLER,
        CACHE_UNINITIALIZED, CACHE_STALE, CACHE_INVALID, PROVIDER_MISSING, PROVIDER_REJECTED,
        PROVIDER_ERROR, MALFORMED_POLICY, READ_TOO_SLOW, POLICY_READY, POLICY_DISABLED,
        POLICY_WINDOW_EXPIRED, POLICY_ZERO_EXTRA, POLICY_OVERFLOW, POLICY_CLOCK_UNKNOWN,
        REQUEST_MISMATCH, HINT_MISMATCH, NONFINITE_TIMEOUT, WAIT_PRESENT, POLICY_ERROR }
    val settingsOutcomes = setOf(Outcome.CACHE_UNINITIALIZED, Outcome.PROVIDER_MISSING, Outcome.PROVIDER_REJECTED,
        Outcome.PROVIDER_ERROR, Outcome.MALFORMED_POLICY, Outcome.READ_TOO_SLOW, Outcome.POLICY_READY, Outcome.POLICY_DISABLED,
        Outcome.POLICY_WINDOW_EXPIRED)
    val policyOutcomes = (settingsOutcomes - Outcome.POLICY_READY) + setOf(Outcome.CACHE_STALE, Outcome.CACHE_INVALID, Outcome.EXTENDED,
        Outcome.POLICY_ZERO_EXTRA, Outcome.POLICY_OVERFLOW, Outcome.POLICY_CLOCK_UNKNOWN, Outcome.REQUEST_MISMATCH,
        Outcome.HINT_MISMATCH, Outcome.NONFINITE_TIMEOUT, Outcome.WAIT_PRESENT, Outcome.POLICY_ERROR)

    fun isTrustedIdentity(packageName: String?, versionName: String?, versionCode: Long,
                          certificateSha256: String?): Boolean =
        packageName == PLUGIN && versionName == VERSION_NAME && versionCode == VERSION_CODE &&
            certificateSha256 == CERTIFICATE_SHA256

    /** Android RESULT_OK=-1, RESULT_FIRST_USER=1; Termux:Tasker PENDING=3, FAILED=2. */
    fun classifyOrderedResult(ordered: Boolean, code: Int): Outcome = when {
        !ordered -> Outcome.UNAVAILABLE
        code == -1 -> Outcome.RESULT_OK
        code == 2 -> Outcome.RESULT_FAILED
        code == 3 -> Outcome.RESULT_PENDING
        else -> Outcome.RESULT_OTHER
    }

    fun exceptionKind(cause: Throwable?): Outcome = when (cause) {
        null -> Outcome.RETURNED
        is SecurityException -> Outcome.THROW_SECURITY
        is IllegalArgumentException -> Outcome.THROW_ARGUMENT
        is RuntimeException -> Outcome.THROW_RUNTIME
        else -> Outcome.THROW_OTHER
    }

    /** Event time is distinct from method duration. Instance identifies only this boot-local process. */
    data class Clock(val pid: Int, val uptimeMs: Long, val epochMs: Long, val instanceMs: Long) {
        fun valid() = pid > 0 && instanceMs >= 0 && uptimeMs >= instanceMs && epochMs > 0 && epochMs >= uptimeMs
    }

    data class Timeout(val originalSeconds: Int, val effectiveSeconds: Int) {
        fun valid() = originalSeconds in 1..3599 &&
            effectiveSeconds in originalSeconds..3599
    }

    /** All strings are closed enums/constants; no untrusted messages or user input are formatted. */
    fun event(process: Process, phase: Phase, result: Outcome, sequence: Long,
              elapsedMs: Long, clock: Clock? = null, hostId: Int? = null, timeout: Timeout? = null, lengths: ResultLengthObservation.Lengths? = null): String {
        val id = hostId?.takeIf { it >= 0 && it != Int.MAX_VALUE }
        val validLengths = lengths?.takeIf { it.valid() && phase == Phase.RESULT_LENGTHS && process in setOf(Process.EDITOR, Process.HOST) && id != null }
        val schema = if (id != null || process == Process.HOST || process == Process.TERMUX) 2 else SCHEMA_VERSION
        return "AutoNexus TT_TRACE schema=$schema process=${process.name} " +
            "phase=${phase.name} outcome=${result.name} seq=${sequence.coerceAtLeast(0)} " +
            "elapsedMs=${elapsedMs.coerceAtLeast(0)} correlation=" +
            (if (id != null) "HOST_ID_OBSERVED" else "PROCESS_LOCAL_ONLY") +
            (clock?.takeIf { it.valid() }?.let {
                " pid=${it.pid} uptimeMs=${it.uptimeMs} epochMs=${it.epochMs} instanceMs=${it.instanceMs}"
            } ?: "") + (id?.let { " hostId=$it" } ?: "") +
            (timeout?.takeIf { it.valid() && process == Process.HOST && phase == Phase.HOST_DEADLINE && id != null }?.let {
                " originalTimeoutSec=${it.originalSeconds} effectiveTimeoutSec=${it.effectiveSeconds}"
            } ?: "") + (validLengths?.let {
                " stdoutChars=${it.stdout} stdoutOriginalChars=${it.stdoutOriginal} stderrChars=${it.stderr} stderrOriginalChars=${it.stderrOriginal}"
            } ?: "")
    }
}
