package io.github.mikeyphw.autonexus.autonotification

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.preference.PreferenceActivity
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.atomic.AtomicBoolean

/** Shared strict document format; no URI, file name or contents are logged. */
internal object AnPresetDocument {
    const val MAX_BYTES = AnPresetCatalog.MAX_RAW * 4
    fun encode(raw: String): ByteArray? = raw.takeIf(AnPresetCatalog::validRaw)?.toByteArray(Charsets.UTF_8)
        ?.takeIf { it.size in 1..MAX_BYTES }
    fun read(input: InputStream): String? = try {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val n = input.read(buffer, 0, minOf(buffer.size, MAX_BYTES + 1 - out.size()))
            if (n == -1) break
            require(n > 0 && n <= buffer.size && out.size() + n <= MAX_BYTES)
            out.write(buffer, 0, n)
        }
        val raw = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(out.toByteArray())).toString()
        raw.takeIf { encode(it) != null }
    } catch (_: Exception) { null }
}

/** Main-thread state, one explicit request and one bounded worker process-wide. */
@Suppress("DEPRECATION")
internal object AnPresetTransfer {
    private const val FIRST_REQUEST = 0x6A31
    private const val LAST_REQUEST = 0x6B30
    private var nextRequest = FIRST_REQUEST
    private val worker = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())
    @Volatile var available = false
        private set
    private data class Ticket(val owner: WeakReference<PreferenceActivity>, val request: Int, var state: State, var raw: String? = null)
    enum class State { PICKING, READING, READY, CANCELLED, UNAVAILABLE, TIMED_OUT }
    private var current: Ticket? = null
    fun enable() { available = true }
    fun state(a: PreferenceActivity): State? = current?.takeIf { it.owner.get() === a }?.state
    fun raw(a: PreferenceActivity): String? = current?.takeIf { it.owner.get() === a && it.state == State.READY }?.raw
    fun discard(a: Activity) { if (current?.owner?.get() === a) current = null }
    fun request(a: PreferenceActivity): Boolean {
        if (!available || a.isDestroyed || a.isFinishing || !AnDraftLifecycle.isResumed(a) ||
            AnEditorModel.family(a.javaClass.name) != "Compose" || worker.get()) return false
        val old = current
        if (old != null && old.owner.get() != null && old.state in setOf(State.PICKING, State.READING, State.READY)) return false
        if (nextRequest > LAST_REQUEST) return false
        val ticket = Ticket(WeakReference(a), nextRequest++, State.PICKING)
        current = ticket
        return try {
            a.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), ticket.request)
            true
        } catch (_: Exception) { ticket.state = State.UNAVAILABLE; false }
    }
    /** Only our exact Activity and outstanding request are consumed; all other results remain native. */
    fun result(a: PreferenceActivity, request: Int, result: Int, data: Intent?): Boolean {
        val ticket = current ?: return false
        if (!available || request != ticket.request || ticket.owner.get() !== a || ticket.state != State.PICKING) return false
        if (a.isFinishing || a.isDestroyed || result != Activity.RESULT_OK) { ticket.state = State.CANCELLED; return true }
        val uri = data?.data
        if (uri?.scheme != "content" || !worker.compareAndSet(false, true)) { ticket.state = State.UNAVAILABLE; return true }
        ticket.state = State.READING
        val timeout = Runnable { if (current === ticket && ticket.state == State.READING) ticket.state = State.TIMED_OUT }
        try {
            val context = a.applicationContext ?: throw IllegalStateException("Application context unavailable")
            check(handler.postDelayed(timeout, 5000))
            Thread({
                val raw = try { context.contentResolver.openInputStream(uri)?.use(AnPresetDocument::read) } catch (_: Exception) { null }
                finally { worker.set(false) }
                try {
                    handler.post {
                        handler.removeCallbacks(timeout)
                        val owner = ticket.owner.get()
                        if (current === ticket && ticket.state == State.READING && owner != null && !owner.isDestroyed && !owner.isFinishing) {
                            ticket.raw = raw; ticket.state = if (raw == null) State.UNAVAILABLE else State.READY
                        }
                    }
                } catch (_: Exception) { }
            }, "AutoNexus-AN-preset-read").apply { isDaemon = true; start() }
        } catch (_: Exception) { worker.set(false); handler.removeCallbacks(timeout); ticket.state = State.UNAVAILABLE }
        return true
    }
}
