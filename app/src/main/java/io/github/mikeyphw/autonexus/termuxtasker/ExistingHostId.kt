package io.github.mikeyphw.autonexus.termuxtasker

import android.content.Intent

internal object ExistingHostId {
    private const val COMPLETION = "net.dinglisch.android.tasker.extras.COMPLETION_INTENT"
    private const val RESULT = "net.dinglisch.android.tasker.ACTION_PLUGIN_FINISHED"
    private const val ORIGINAL = "originalIntent"
    fun fromFire(intent: Intent?): Int? = try {
        val raw = intent?.takeIf { it.action == HostTimeoutTransaction.FIRE_ACTION &&
            it.component?.packageName == TraceProtocol.PLUGIN &&
            it.component?.className == HostTimeoutTransaction.FIRE_RECEIVER }?.getStringExtra(COMPLETION)
        if (raw == null || raw.length > 4096) null else {
            val finish = Intent.parseUri(raw, Intent.URI_INTENT_SCHEME)
            val uri = finish.data
            if (finish.action != RESULT || finish.component?.packageName != PinnedTargets.TASKER.pkg ||
                finish.component?.className != "net.dinglisch.android.taskerm.ReceiverStaticAlwaysOn" ||
                uri?.scheme != "actionid") null
            else uri.schemeSpecificPart?.takeIf { it.length in 1..10 && it.all { c -> c in '0'..'9' } }
                ?.toIntOrNull()?.takeIf { it != Int.MAX_VALUE }
        }
    } catch (_: Exception) { null }
    @Suppress("DEPRECATION")
    fun fromResult(intent: Intent?): Int? = try {
        fromFire(intent?.getParcelableExtra(ORIGINAL) as? Intent)
    } catch (_: Exception) { null }
}
