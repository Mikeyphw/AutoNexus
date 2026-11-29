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
    /** Null is stock behavior. Only the actual E0 registration of this exact resolved request may extend. */
    fun plan(cache: Cached?, nowMs: Long, id: Int, key: String?, seconds: Int,
             hintMs: Int?, exactResolvedReceiver: Boolean, sameServiceAndDispatch: Boolean,
             alreadyWaiting: Boolean): Plan? {
        if (cache == null || !cache.fresh(nowMs) || id < 0 || id == Int.MAX_VALUE ||
            key != "Plugin$id" || !exactResolvedReceiver || !sameServiceAndDispatch || alreadyWaiting ||
            seconds !in 1..MAX_FINITE_SECONDS || hintMs != seconds * 1000) return null
        val decision = BootTimeoutPolicy.decide(cache.settings, seconds.toLong() * 1000, nowMs,
            true, true, MAX_FINITE_SECONDS.toLong() * 1000)
        if (decision.reason != BootTimeoutPolicy.Reason.EXTENDED) return null
        return Plan(seconds, (decision.effectiveMs / 1000).toInt())
    }
}
