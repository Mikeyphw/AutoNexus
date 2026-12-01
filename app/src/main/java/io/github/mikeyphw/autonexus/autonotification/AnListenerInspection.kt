package io.github.mikeyphw.autonexus.autonotification

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.preference.PreferenceActivity
import android.service.notification.NotificationListenerService
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit metadata-only snapshot. No notification content is retained, no query or action is executed. */
@Suppress("DEPRECATION")
internal object AnListenerInspection {
    private const val LIMIT = 64
    private var listener = WeakReference<NotificationListenerService>(null)
    private var generation = 0L
    private val running = AtomicBoolean(false)
    data class Row(val pkg: String, val id: Int, val groupSummary: Boolean, val actions: Int, val replyActions: Int,
                   val titlePresent: Boolean?, val textPresent: Boolean?, val expandedPresent: Boolean?)
    data class Result(val rows: List<Row>, val available: Boolean, val truncated: Boolean)
    @Synchronized fun connected(service: NotificationListenerService) { listener = WeakReference(service); generation++ }
    @Synchronized fun disconnected(service: NotificationListenerService) { if (listener.get() === service) { listener.clear(); generation++ } }
    @Synchronized private fun current() = listener.get()?.let { it to generation }
    @Synchronized private fun valid(service: NotificationListenerService, token: Long) = listener.get() === service && generation == token
    private fun granted(activity: PreferenceActivity): Boolean = try {
        Build.VERSION.SDK_INT >= 27 && activity.packageName == AnIdentity.target.pkg && activity.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(activity.packageName, "com.joaomgcd.autonotification.service.ServiceNotificationIntercept")) == true
    } catch (_: Exception) { false }
    fun request(activity: PreferenceActivity, finish: (PreferenceActivity, Result) -> Unit): Boolean {
        val (service, token) = current() ?: return false
        if (!granted(activity) || !AnDraftLifecycle.isResumed(activity) || !running.compareAndSet(false, true)) return false
        val owner = WeakReference(activity)
        return try {
            Thread({
                val result = try {
                    if (!valid(service, token)) Result(emptyList(), false, false) else {
                        val active = service.activeNotifications
                        if (active == null) Result(emptyList(), false, false) else Result(active.take(LIMIT).mapNotNull { sbn ->
                            val n = sbn.notification ?: return@mapNotNull null
                            val actions = n.actions
                            // Presence is not evidence of an unredacted or nonempty value.
                            fun present(key: String): Boolean? = try { n.extras?.containsKey(key) } catch (_: Exception) { null }
                            Row(sbn.packageName.take(256), sbn.id, n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
                                actions?.size ?: 0, actions?.take(64)?.count { !it.remoteInputs.isNullOrEmpty() } ?: 0,
                                present(Notification.EXTRA_TITLE), present(Notification.EXTRA_TEXT), present(Notification.EXTRA_BIG_TEXT))
                        }, true, active.size > LIMIT)
                    }
                } catch (_: Throwable) { Result(emptyList(), false, false) }
                try { if (!Handler(Looper.getMainLooper()).post {
                    running.set(false)
                    val a = owner.get() ?: return@post
                    if (!a.isFinishing && !a.isDestroyed && AnDraftLifecycle.isResumed(a) && granted(a) && valid(service, token)) finish(a, result)
                }) running.set(false) } catch (_: Throwable) { running.set(false) }
            }, "AutoNexus-AN-metadata").apply { isDaemon = true; start() }
            true
        } catch (_: Throwable) { running.set(false); false }
    }
}
