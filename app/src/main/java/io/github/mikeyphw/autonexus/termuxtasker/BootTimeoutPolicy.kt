package io.github.mikeyphw.autonexus.termuxtasker

/** Per-request timeout policy. This is not a Tasker ABI adapter or a readiness assertion. */
object BootTimeoutPolicy {
    const val DEFAULT_EXTRA_SECONDS = 60
    const val DEFAULT_BOOT_WINDOW_SECONDS = 300
    const val MAX_EXTRA_SECONDS = 600
    const val MAX_BOOT_WINDOW_SECONDS = 1800

    data class Settings(
        val enabled: Boolean = false,
        val extraSeconds: Int = DEFAULT_EXTRA_SECONDS,
        val bootWindowSeconds: Int = DEFAULT_BOOT_WINDOW_SECONDS,
    ) {
        fun valid() = extraSeconds in 0..MAX_EXTRA_SECONDS &&
            bootWindowSeconds in 1..MAX_BOOT_WINDOW_SECONDS
    }

    enum class Reason { EXTENDED, DISABLED, INVALID_SETTINGS, UNSUPPORTED_TARGET,
        NONFINITE_OR_NO_WAIT, CLOCK_UNKNOWN, OUTSIDE_BOOT_WINDOW, ZERO_EXTRA, OVERFLOW }
    data class Decision(val effectiveMs: Long, val reason: Reason)

    /**
     * Input is the untouched original per-action host timeout, in milliseconds.
     * Caller must establish host identity, exact target, finite waiting mode and
     * deadline registration boundary; never pass a previously extended value.
     * No global timeout mutation, replay, new permission, or readiness claim.
     */
    fun decide(settings: Settings, originalMs: Long, elapsedSinceBootMs: Long?,
               verifiedTermuxTaskerRequest: Boolean, finiteWait: Boolean,
               maxHostTimeoutMs: Long): Decision {
        fun unchanged(reason: Reason) = Decision(originalMs, reason)
        if (!settings.enabled) return unchanged(Reason.DISABLED)
        if (!settings.valid()) return unchanged(Reason.INVALID_SETTINGS)
        if (!verifiedTermuxTaskerRequest) return unchanged(Reason.UNSUPPORTED_TARGET)
        if (!finiteWait || originalMs <= 0 || maxHostTimeoutMs <= 0)
            return unchanged(Reason.NONFINITE_OR_NO_WAIT)
        if (elapsedSinceBootMs == null || elapsedSinceBootMs < 0)
            return unchanged(Reason.CLOCK_UNKNOWN)
        if (elapsedSinceBootMs >= settings.bootWindowSeconds.toLong() * 1000L)
            return unchanged(Reason.OUTSIDE_BOOT_WINDOW)
        val extra = settings.extraSeconds.toLong() * 1000L
        if (extra == 0L) return unchanged(Reason.ZERO_EXTRA)
        if (originalMs > maxHostTimeoutMs || extra > maxHostTimeoutMs - originalMs)
            return unchanged(Reason.OVERFLOW)
        return Decision(originalMs + extra, Reason.EXTENDED)
    }
}
