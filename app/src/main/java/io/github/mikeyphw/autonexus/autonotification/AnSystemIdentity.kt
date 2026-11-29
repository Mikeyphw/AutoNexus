package io.github.mikeyphw.autonexus.autonotification

import android.os.Build
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets

/** Exact owner APK and Vector-exported build properties. No wildcard ROM support. */
object AnSystemIdentity {
    val target = PinnedTargets.Target("com.android.systemui", "16", 36,
        "3588c2294a04b91f631895d1349bba5946b731c1daf7854d063d23d0c358e52b",
        "8e2d9452ca0e2473ff1574deefb610d40b94b1ecf7810a1efcb05745df720ee9", 42769359L)
    const val FINGERPRINT = "POCO/rosemary_p_global/rosemary:13/TP1A.220624.014/V14.0.17.0.TFFMIXM:user/release-keys"
    const val BUILD_ID = "BP4A.251205.006"
    const val INCREMENTAL = "1784975749"
    fun compatibleBuild() = Build.VERSION.SDK_INT == 36 && Build.FINGERPRINT == FINGERPRINT &&
        Build.ID == BUILD_ID && Build.VERSION.INCREMENTAL == INCREMENTAL
}
