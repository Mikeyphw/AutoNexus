package io.github.mikeyphw.autonexus.termuxtasker

/** Pure, production-used boundary logic for the reviewed 6.7.9 host ABI. */
object HostTimeoutTransaction {
    // xi.I() == 3600 is translated by D0 to Int.MAX_VALUE. Never create that mode.
    const val MAX_FINITE_SECONDS = 3599
    const val HINTS = "net.dinglisch.android.tasker.extras.HINTS"
    const val HINT_TIMEOUT = ".hints.TIMEOUT"
    const val FIRE_ACTION = "com.twofortyfouram.locale.intent.action.FIRE_SETTING"
    const val FIRE_RECEIVER = "com.termux.tasker.FireReceiver"
    const val SETTINGS_MAX_AGE_MS = 5000L
    data class Cached(val settings: BootTimeoutPolicy.Settings, val measuredMs: Long) {
        fun fresh(nowMs: Long): Boolean = measuredMs >= 0 && nowMs >= measuredMs &&
            nowMs - measuredMs <= SETTINGS_MAX_AGE_MS && settings.valid()
    }
    data class Plan(val originalSeconds: Int, val effectiveSeconds: Int) {
        val originalHintMs get() = originalSeconds * 1000
        val effectiveHintMs get() = effectiveSeconds * 1000
    }
    data class Decision(val plan: Plan?, val reason: TraceProtocol.Outcome)
    /** Only the exact original E0 registration is eligible; every refusal is closed and observable. */
    fun evaluate(cache: Cached?, nowMs: Long, id: Int, key: String?, seconds: Int,
                 hintMs: Int?, exactResolvedReceiver: Boolean, sameServiceAndDispatch: Boolean,
                 alreadyWaiting: Boolean, unavailable: TraceProtocol.Outcome = TraceProtocol.Outcome.CACHE_UNINITIALIZED): Decision {
        fun unchanged(reason: TraceProtocol.Outcome) = Decision(null, reason)
        if (id < 0 || id == Int.MAX_VALUE || key != "Plugin$id" || !exactResolvedReceiver || !sameServiceAndDispatch)
            return unchanged(TraceProtocol.Outcome.REQUEST_MISMATCH)
        if (alreadyWaiting) return unchanged(TraceProtocol.Outcome.WAIT_PRESENT)
        if (seconds !in 1..MAX_FINITE_SECONDS) return unchanged(TraceProtocol.Outcome.NONFINITE_TIMEOUT)
        if (hintMs != seconds * 1000) return unchanged(TraceProtocol.Outcome.HINT_MISMATCH)
        if (cache == null) return unchanged(unavailable.takeIf { it in TraceProtocol.settingsOutcomes &&
            it != TraceProtocol.Outcome.POLICY_READY } ?: TraceProtocol.Outcome.CACHE_INVALID)
        if (!cache.settings.valid()) return unchanged(TraceProtocol.Outcome.CACHE_INVALID)
        if (nowMs < 0 || cache.measuredMs < 0 || nowMs < cache.measuredMs) return unchanged(TraceProtocol.Outcome.POLICY_CLOCK_UNKNOWN)
        if (!cache.fresh(nowMs)) return unchanged(TraceProtocol.Outcome.CACHE_STALE)
        val decision = BootTimeoutPolicy.decide(cache.settings, seconds.toLong() * 1000, nowMs,
            true, true, MAX_FINITE_SECONDS.toLong() * 1000)
        return when (decision.reason) {
            BootTimeoutPolicy.Reason.EXTENDED -> Decision(Plan(seconds, (decision.effectiveMs / 1000).toInt()), TraceProtocol.Outcome.EXTENDED)
            BootTimeoutPolicy.Reason.DISABLED -> unchanged(TraceProtocol.Outcome.POLICY_DISABLED)
            BootTimeoutPolicy.Reason.INVALID_SETTINGS -> unchanged(TraceProtocol.Outcome.CACHE_INVALID)
            BootTimeoutPolicy.Reason.OUTSIDE_BOOT_WINDOW -> unchanged(TraceProtocol.Outcome.POLICY_WINDOW_EXPIRED)
            BootTimeoutPolicy.Reason.ZERO_EXTRA -> unchanged(TraceProtocol.Outcome.POLICY_ZERO_EXTRA)
            BootTimeoutPolicy.Reason.OVERFLOW -> unchanged(TraceProtocol.Outcome.POLICY_OVERFLOW)
            BootTimeoutPolicy.Reason.CLOCK_UNKNOWN -> unchanged(TraceProtocol.Outcome.POLICY_CLOCK_UNKNOWN)
            BootTimeoutPolicy.Reason.NONFINITE_OR_NO_WAIT -> unchanged(TraceProtocol.Outcome.NONFINITE_TIMEOUT)
            BootTimeoutPolicy.Reason.UNSUPPORTED_TARGET -> unchanged(TraceProtocol.Outcome.REQUEST_MISMATCH)
        }
    }
}
