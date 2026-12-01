package io.github.mikeyphw.autonexus.autonotification

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.preference.Preference
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.WeakHashMap

/** UI-thread state. Default saved state is opaque only; explicitly enabled recovery adds bounded authenticated ciphertext. */
internal object AnDraftLifecycle : Application.ActivityLifecycleCallbacks {
    private const val KEY = "io.github.mikeyphw.autonexus.AN_DRAFT_TOKEN.v1"
    private const val FENCE_KEY = "io.github.mikeyphw.autonexus.AN_SAVE_REVIEW.v1"
    private const val SEALED_KEY = "io.github.mikeyphw.autonexus.AN_DRAFT_SEALED.v1"
    private const val LIMIT = 8
    private const val TTL = 30 * 60_000L
    enum class RecoveryStatus { OFF, PREPARING, ENABLED, UNAVAILABLE, TOO_LARGE, REVOKING, REVOCATION_UNVERIFIED }
    private data class Record(val family: String, val session: AnDraftSession, var last: Long, var fenced: Boolean = false,
        var recovery: RecoveryStatus = RecoveryStatus.OFF, var prepared: AnDraftKeys.Prepared? = null,
        var epoch: Long = 0, var reviewRequired: Boolean = false)
    private data class RecoveryTicket(val token: String, val family: String, val bytes: ByteArray, val owner: WeakReference<Activity>)
    private val handler = Handler(Looper.getMainLooper())
    private val pendingRecovery = WeakHashMap<Activity, RecoveryTicket>()
    private val encryptedLost = WeakHashMap<Activity,String>()
    private val retired = linkedMapOf<String,Long>()
    private val records = linkedMapOf<String, Record>()
    private val activities = WeakHashMap<Activity, String>()
    // Default missing opaque token is a loss witness. Opted-in recovery must authenticate before adoption.
    private val lost = WeakHashMap<Activity, String>()
    fun lostDraft(activity: Activity) = lost.containsKey(activity)
    fun recoveryInProgress(activity: Activity) = pendingRecovery.containsKey(activity)
    fun acknowledgeLoss(activity: Activity) {
        pendingRecovery.remove(activity)
        encryptedLost.remove(activity)?.let { markRetired(it) }
        lost.remove(activity); invalidateNativeResult(activity)
    }
    private fun ownedRecord(activity: Activity) = activities[activity]?.let(records::get)
    fun recoveryStatus(activity: Activity) = ownedRecord(activity)?.recovery ?: RecoveryStatus.OFF
    fun recoveryReviewRequired(activity: Activity) = ownedRecord(activity)?.reviewRequired == true
    fun acknowledgeRecoveryReview(activity: Activity) {
        ownedRecord(activity)?.reviewRequired = false; invalidateNativeResult(activity)
    }
    private fun markRetired(token: String): Boolean {
        if (records.containsKey(token) || pendingRecovery.values.any { it.token == token }) return false
        retired[token] = SystemClock.elapsedRealtime()
        while (retired.size > 128) retired.remove(retired.keys.first())
        return true
    }
    private fun retire(token: String) {
        // Only a trusted opt-in record or authenticated restore can authorize key deletion.
        // A malformed or wrong-family saved-state envelope is never deletion authority.
        if (markRetired(token)) AnDraftKeys.submit { AnDraftKeys.delete(token) }
    }
    fun enableRecovery(activity: Activity): Boolean {
        if (activity.isDestroyed || activity.isFinishing || !isResumed(activity)) return false
        val token = activities[activity] ?: return false
        val record = records[token] ?: return false
        if (record.recovery !in setOf(RecoveryStatus.OFF, RecoveryStatus.UNAVAILABLE) || record.prepared != null) return false
        val epoch=++record.epoch; record.recovery=RecoveryStatus.PREPARING
        val protected=records.keys.toSet()+pendingRecovery.values.map { it.token }
        if (!AnDraftKeys.submit {
            val prepared=AnDraftKeys.prepare(token,record.family,protected,System.currentTimeMillis())
            handler.post {
                if (records[token] === record && record.epoch == epoch && record.recovery==RecoveryStatus.PREPARING) {
                    record.prepared=prepared; record.recovery=if(prepared==null) RecoveryStatus.UNAVAILABLE else RecoveryStatus.ENABLED
                } else if (prepared!=null && !records.containsKey(token)) retire(token)
            }
        }) { record.recovery=RecoveryStatus.UNAVAILABLE; return false }
        return true
    }
    fun disableRecovery(activity: Activity): Boolean {
        val token=activities[activity] ?: return false; val record=records[token] ?: return false
        if (record.recovery==RecoveryStatus.OFF || record.recovery==RecoveryStatus.REVOKING) return false
        val epoch=++record.epoch; record.prepared=null; record.recovery=RecoveryStatus.REVOKING
        if (!AnDraftKeys.submit {
            val deleted=AnDraftKeys.delete(token)
            handler.post { if(records[token]===record && record.epoch==epoch) record.recovery=if(deleted) RecoveryStatus.OFF else RecoveryStatus.REVOCATION_UNVERIFIED }
        }) { record.recovery=RecoveryStatus.REVOCATION_UNVERIFIED; return false }
        return true
    }
    private fun restoreEncrypted(activity: Activity, token: String, family: String, bytes: ByteArray) {
        if(bytes.size !in 1..AnDraftKeys.MAX_STATE_BYTES || token in retired || pendingRecovery.values.any { it.token==token } || records.size>=LIMIT) return
        val ticket=RecoveryTicket(token,family,bytes.copyOf(),WeakReference(activity)); pendingRecovery[activity]=ticket; encryptedLost[activity]=token
        if(!AnDraftKeys.submit {
            val restored=AnDraftKeys.restore(token,family,ticket.bytes,SystemClock.elapsedRealtime(),System.currentTimeMillis())
            handler.post {
                val owner=ticket.owner.get()
                if(owner==null || pendingRecovery[owner]!==ticket) {
                    if(restored!=null && token in retired) retire(token)
                    return@post
                }
                pendingRecovery.remove(owner)
                if(restored!=null && !owner.isDestroyed && !owner.isFinishing && lost[owner]==token && token !in retired &&
                    !records.containsKey(token) && activities.none { it.value==token } && records.size<LIMIT) {
                    records[token]=Record(family,restored.session,SystemClock.elapsedRealtime(),fenced=true,
                        recovery=RecoveryStatus.ENABLED,prepared=restored.prepared,reviewRequired=true)
                    activities[owner]=token; lost.remove(owner); encryptedLost.remove(owner); invalidateNativeResult(owner)
                }
                // Authentication/expiry/key failure leaves the original loss witness. No native mutation or retry.
            }
        }) pendingRecovery.remove(activity)
    }
    private val resumed = WeakHashMap<Activity, Boolean>()
    fun isResumed(activity: Activity) = resumed[activity] == true
    // Weak identity only; never retain the native result contents. A fresh native Save supersedes
    // earlier deferred results. Keep the fence until the Activity retires, including after discard.
    private data class SaveFence(
        var attempt: Any? = null, var serialization: Any? = null,
        var beforeFingerprint: String? = null,
        var result: java.lang.ref.WeakReference<Any>? = null,
        var ambiguous: Boolean = false, var fingerprint: String? = null,
        var outputFingerprint: String? = null,
        var nativeIntent: WeakReference<Any>? = null,
        val nativeFields: MutableMap<String, WeakReference<Preference>> = linkedMapOf(),
        var nativeDispatches: Int = 0
    )
    private val saves = WeakHashMap<Activity, SaveFence>()
    // A cancelled or destroyed enhanced owner can still be held by a native permission callback.
    // Weak identity survives Activity teardown only while that same object is reachable.
    private val retiredEditors = WeakHashMap<Activity, Boolean>()
    fun isNativeEditorRetired(activity: Activity) = retiredEditors[activity] == true
    fun retireNativeEditor(activity: Activity) {
        invalidateNativeResult(activity)
        retiredEditors[activity] = true
    }
    private fun markFenced(activity: Activity) { activities[activity]?.let(records::get)?.fenced = true }
    /** Each before/after pair owns its attempt. A rejected nested Save must never close the outer fence. */
    fun beginNativeSave(activity: Activity, attempt: Any): Boolean {
        if (isNativeEditorRetired(activity)) return false
        val old = saves[activity]
        if (old?.attempt != null) { old.ambiguous = true; return false }
        if (existing(activity)?.hasEdited() == true || old != null) {
            markFenced(activity)
            saves[activity] = SaveFence(attempt = attempt)
        }
        return true
    }
    fun hasActiveSaveFence(activity: Activity) = saves[activity]?.attempt != null
    fun needsResultFence(activity: Activity) = isNativeEditorRetired(activity) || saves.containsKey(activity) || existing(activity)?.hasEdited() == true || lostDraft(activity)
    fun invalidateNativeResult(activity: Activity) {
        markFenced(activity)
        // Preserve an active attempt's ownership until its matching after-hook, but poison its result.
        val old = saves[activity]
        if (old != null) { old.ambiguous = true; old.result = null; old.fingerprint = null; old.outputFingerprint = null; old.nativeFields.clear(); old.nativeIntent = null }
        else saves[activity] = SaveFence(ambiguous = true)
    }
    fun endNativeSave(activity: Activity, attempt: Any, failed: Boolean) {
        val fence = saves[activity] ?: return
        if (fence.attempt !== attempt) return
        fence.attempt = null
        if (failed || fence.serialization != null || fence.result == null) invalidateNativeResult(activity)
        fence.serialization = null; fence.beforeFingerprint = null
    }
    fun beginSerialization(activity: Activity, call: Any, fingerprint: String?) {
        val fence = saves[activity] ?: return
        if (fence.attempt == null) return
        if (fingerprint == null || fence.serialization != null || fence.result != null) { fence.ambiguous = true; return }
        fence.serialization = call; fence.beforeFingerprint = fingerprint
    }
    /** Only the original $10 serializer callback and the actual dispatch return supply this roster.
     * Never retain preference values or invoke the target serializer a second time. */
    fun noteNativePreference(activity: Activity, result: Any?, key: String?, pref: Preference?, failed: Boolean) {
        val fence = saves[activity] ?: return
        if (fence.attempt == null || fence.serialization == null || fence.ambiguous) return
        if (failed || result == null || key.isNullOrBlank() || key.length > 512 ||
            ++fence.nativeDispatches > AnEditorModel.MAX_FIELDS * 2 ||
            (fence.nativeIntent != null && fence.nativeIntent?.get() !== result)) {
            invalidateNativeResult(activity); return
        }
        fence.nativeIntent = WeakReference(result)
        if (pref == null || !AnEnhancedEditor.isSerializedType(pref)) return
        val previous = fence.nativeFields[key]
        if (pref.key != key || (previous != null && previous.get() !== pref) ||
            (previous == null && fence.nativeFields.size >= AnEditorModel.MAX_FIELDS)) {
            invalidateNativeResult(activity); return
        }
        fence.nativeFields[key] = WeakReference(pref)
    }
    fun nativeOutputFields(activity: Activity, result: Any?): Map<String, WeakReference<Preference>>? {
        val fence = saves[activity] ?: return null
        return fence.nativeFields.takeIf { !fence.ambiguous && fence.nativeDispatches > 0 &&
            result != null && fence.nativeIntent?.get() === result }
    }
    fun captureNativeResult(activity: Activity, call: Any, result: Any?, fingerprint: String?, outputFingerprint: String?) {
        val fence = saves[activity] ?: return
        if (fence.attempt == null) return
        if (fence.serialization !== call || result == null || fingerprint == null || fingerprint != fence.beforeFingerprint || fence.result != null || outputFingerprint == null ||
            fence.nativeIntent?.get() !== result || fence.ambiguous) {
            invalidateNativeResult(activity)
        } else { fence.result = java.lang.ref.WeakReference(result); fence.fingerprint = fingerprint; fence.outputFingerprint = outputFingerprint }
        if (fence.serialization === call) { fence.serialization = null; fence.beforeFingerprint = null }
    }
    /** An obsolete foreign callback must not poison the current result. A rejected current result is retired. */
    fun rejectNativeResult(activity: Activity, result: Any?) {
        val fence = saves[activity]
        if (fence == null || (result != null && fence.result?.get() === result)) invalidateNativeResult(activity)
    }
    fun resultAllowed(activity: Activity, result: Any?, fingerprint: String?, outputFingerprint: String? = null): Boolean {
        if (lostDraft(activity) || isNativeEditorRetired(activity)) return false
        val fence = saves[activity]
        if (fence == null) return existing(activity)?.hasEdited() != true
        return !fence.ambiguous && fence.serialization == null && result != null && fence.result?.get() === result && fingerprint != null && fingerprint == fence.fingerprint &&
            outputFingerprint != null && outputFingerprint == fence.outputFingerprint
    }
    private val refreshedMenus = WeakHashMap<Activity, Boolean>()
    private data class EarlyState(val state: Bundle?, var resumed: Boolean = false)
    private val early = WeakHashMap<Activity,EarlyState>()
    private var observed = false
    private var active = false
    /** Attach-time observer is passive until exact APK attestation and policy/hook admission succeed.
     * It retains only this module's bounded opaque/ciphertext keys, not native Activity state. */
    fun observe(application: Application) {
        if (!observed) { application.registerActivityLifecycleCallbacks(this); observed = true }
    }
    fun install(application: Application) {
        observe(application)
        if(active) return
        active=true
        val pending=early.entries.map { it.key to it.value };early.clear()
        for((activity,entry) in pending) if(!activity.isDestroyed && !activity.isFinishing) {
            onActivityCreated(activity,entry.state)
            if(entry.resumed) onActivityResumed(activity)
        }
    }
    fun refuseStartup(application: Application) {
        if(active) return
        early.clear()
        if(observed) { try { application.unregisterActivityLifecycleCallbacks(this) } catch (_: Exception) { }; observed=false }
    }
    private fun earlyState(activity: Activity, state: Bundle?) {
        if(AnEditorModel.family(activity.javaClass.name)==null || (activity !in early && early.size>=LIMIT)) return
        val previous=early[activity]
        val owned=try {
            Bundle().apply {
                if(state?.containsKey(KEY)==true) {
                    val token=try { state.getString(KEY) } catch (_: Exception) { null }
                    val valid=token!=null && AnDraftEnvelope.tokenValid(token)
                    putString(KEY,if(valid) token!! else UUID.randomUUID().toString())
                    if(valid) try {
                        state.getByteArray(SEALED_KEY)?.takeIf { it.size in 1..AnDraftKeys.MAX_STATE_BYTES }?.let { putByteArray(SEALED_KEY,it.copyOf()) }
                    } catch (_: Exception) { }
                }
                if(state?.get(FENCE_KEY)==true) putBoolean(FENCE_KEY,true)
            }
        } catch (_: Exception) { null }
        early[activity]=EarlyState(owned,previous?.resumed==true)
    }
    private fun purge() {
        val now = SystemClock.elapsedRealtime()
        val owned = activities.values.toSet()
        val expired=records.entries.filter { it.key !in owned && (now < it.value.last || now - it.value.last > TTL) }.map { it.key }
        for(token in expired) { val record=records.remove(token); if(record?.recovery!=null && record.recovery!=RecoveryStatus.OFF) retire(token) else retired[token]=now }
        while(retired.size>128) retired.remove(retired.keys.first())
        retired.entries.removeAll { now < it.value || now-it.value > TTL }
    }
    fun session(activity: Activity): AnDraftSession? {
        val family = AnEditorModel.family(activity.javaClass.name) ?: return null
        if (lostDraft(activity) || isNativeEditorRetired(activity) || activity.isFinishing || activity.isDestroyed) return null
        purge()
        val current = activities[activity]?.let(records::get)
        if (current != null && current.family == family) {
            current.last = SystemClock.elapsedRealtime(); return current.session
        }
        if (records.size >= LIMIT) return null // Never silently evict an unconfirmed active draft.
        val token = UUID.randomUUID().toString()
        val record = Record(family, AnDraftSession(), SystemClock.elapsedRealtime())
        activities[activity] = token; records[token] = record
        return record.session
    }
    fun existing(activity: Activity): AnDraftSession? {
        purge()
        val record = activities[activity]?.let(records::get) ?: return null
        return record.session.takeIf { record.family == AnEditorModel.family(activity.javaClass.name) }
    }
    override fun onActivityCreated(activity: Activity, state: Bundle?) {
        if(!active) { earlyState(activity,state); return }
        val family = AnEditorModel.family(activity.javaClass.name) ?: return
        purge()
        if (state?.get(FENCE_KEY) == true) invalidateNativeResult(activity)
        val token = if(state?.containsKey(KEY)==true) (try { state.getString(KEY) } catch (_: Exception) { null }) ?: UUID.randomUUID().toString() else return
        val record = records[token]
        // A single active Activity may own each token; unrelated screens cannot adopt it.
        if (record != null && record.family == family && activities.none { it.value == token }) {
            activities[activity] = token; record.last = SystemClock.elapsedRealtime()
            if (record.fenced || record.session.hasEdited()) invalidateNativeResult(activity)
        } else {
            val canonical=record==null && AnDraftEnvelope.tokenValid(token) && pendingRecovery.values.none { it.token==token }
            val eligible=canonical && token !in retired
            // A duplicate/foreign token can never delete or acquire another Activity's key.
            lost[activity]=if(canonical) token else UUID.randomUUID().toString()
            if(eligible) {
                val encrypted=try { state?.getByteArray(SEALED_KEY) } catch (_: Exception) { null }
                if(encrypted!=null) restoreEncrypted(activity,token,family,encrypted)
            }
        }
    }
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {
        if(!active) return
        outState.remove(SEALED_KEY)
        if (needsResultFence(activity)) outState.putBoolean(FENCE_KEY, true)
        lost[activity]?.let { outState.putString(KEY, it); pendingRecovery[activity]?.let { ticket -> outState.putByteArray(SEALED_KEY,ticket.bytes.copyOf()) }; return }
        val token = activities[activity] ?: return
        val record=records[token] ?: return
        if(record.session.hasChanges() || record.fenced || record.session.hasEdited()) outState.putString(KEY,token)
        if(record.session.hasRecoveryState() && record.prepared!=null && record.recovery in setOf(RecoveryStatus.ENABLED,RecoveryStatus.TOO_LARGE)) {
            val bytes=record.prepared?.seal(token,record.family,record.session,SystemClock.elapsedRealtime(),System.currentTimeMillis())
            if(bytes!=null) { outState.putByteArray(SEALED_KEY,bytes);record.recovery=RecoveryStatus.ENABLED }
            else record.recovery=RecoveryStatus.TOO_LARGE
        }
    }
    override fun onActivityDestroyed(activity: Activity) {
        if(!active) { early.remove(activity);return }
        AnPresetTransfer.discard(activity)
        pendingRecovery.remove(activity)
        val encrypted=encryptedLost.remove(activity)
        if(encrypted!=null && !activity.isChangingConfigurations) markRetired(encrypted)
        if (needsResultFence(activity)) retiredEditors[activity] = true
        refreshedMenus.remove(activity); resumed.remove(activity); lost.remove(activity); saves.remove(activity)
        val token = activities.remove(activity) ?: return
        if (!activity.isChangingConfigurations || records[token]?.let { it.session.hasChanges() || it.fenced || it.session.hasEdited() } != true) {
            val record=records.remove(token)
            // Only opted-in keys are ever cleaned; default sessions have no key.
            if(record?.recovery != null && record.recovery != RecoveryStatus.OFF) retire(token)
            else { retired[token]=SystemClock.elapsedRealtime(); while(retired.size>128) retired.remove(retired.keys.first()) }
        } else records[token]?.last = SystemClock.elapsedRealtime()
    }
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityResumed(activity: Activity) {
        if(!active) { if(activity !in early) earlyState(activity,null);early[activity]?.resumed=true;return }
        if (AnEditorModel.family(activity.javaClass.name) != null) resumed[activity] = true
        if (AnEditorModel.family(activity.javaClass.name) != null && refreshedMenus.put(activity, true) == null) {
            try { activity.invalidateOptionsMenu() } catch (_: Throwable) { }
        }
    }
    override fun onActivityPaused(activity: Activity) { if(!active) early[activity]?.resumed=false else resumed.remove(activity) }
    override fun onActivityStopped(activity: Activity) {}
}
