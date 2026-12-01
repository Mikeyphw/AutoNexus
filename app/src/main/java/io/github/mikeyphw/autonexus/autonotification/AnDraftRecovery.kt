package io.github.mikeyphw.autonexus.autonotification

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Explicitly opted-in draft only, bounded before allocation. Null and empty remain distinct.
 * No Java serialization, native intent, Preference object or executable data. */
internal object AnDraftRecoveryCodec {
    const val MAX_BYTES = 48 * 1024
    private const val MAGIC = 0x414E4401
    private const val MAGIC_TRANSACTION = 0x414E4402
    private const val MAGIC_NATIVE = 0x414E4403
    private class Bounded : ByteArrayOutputStream() {
        override fun write(b: Int) { require(size() < MAX_BYTES); super.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { require(len >= 0 && len <= MAX_BYTES-size()); super.write(b,off,len) }
    }
    private fun DataOutputStream.string(value: String?) {
        if (value == null) { writeInt(-1); return }
        require(value.length <= AnEditorModel.MAX_DRAFT_CHARS)
        val bytes = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(value))
        require(bytes.remaining() <= MAX_BYTES)
        val raw = ByteArray(bytes.remaining()); bytes.get(raw); writeInt(raw.size); write(raw)
    }
    private fun DataInputStream.string(): String? {
        val n = readInt(); if (n == -1) return null
        require(n in 0..MAX_BYTES && n <= available())
        val raw = ByteArray(n); readFully(raw)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString()
    }
    private fun DataInputStream.required() = requireNotNull(string())
    private fun DataInputStream.count(max: Int) = readInt().also { require(it in 0..max) }
    private fun DataInputStream.flag() = readUnsignedByte().also { require(it == 0 || it == 1) } == 1
    private fun DataOutputStream.change(value: AnEditorModel.Change) { string(value.key); string(value.original); string(value.draft) }
    private fun DataInputStream.change() = AnEditorModel.Change(required(),string(),required())
    private fun DataOutputStream.map(value: Map<String,String?>) { writeInt(value.size); for ((k,v) in value) { string(k); string(v) } }
    private fun DataInputStream.map(max: Int): Map<String,String?> {
        val result = linkedMapOf<String,String?>()
        repeat(count(max)) { val k=required(); require(!result.containsKey(k)); result[k]=string() }
        return result
    }
    private fun DataOutputStream.rows(value: List<List<String>>) { writeInt(value.size); for (row in value) { writeInt(row.size); row.forEach { string(it) } } }
    private fun DataInputStream.rows(): List<List<String>> = List(count(128)) { List(count(40)) { required() } }.also { require(it.sumOf { row -> row.size } <= 256) }
    private fun DataOutputStream.nativeValue(v: AnNativeTransaction.Value?) {
        when(v) {
            null -> writeByte(0)
            AnNativeTransaction.Value.Absent -> writeByte(1)
            is AnNativeTransaction.Value.Text -> { writeByte(2); string(v.text) }
            is AnNativeTransaction.Value.Flag -> { writeByte(3); writeBoolean(v.value) }
            is AnNativeTransaction.Value.Items -> { writeByte(4); writeInt(v.values.size); v.values.sorted().forEach { string(it) } }
        }
    }
    private fun DataInputStream.nativeValue(): AnNativeTransaction.Value? = when(readUnsignedByte()) {
        0 -> null
        1 -> AnNativeTransaction.Value.Absent
        2 -> AnNativeTransaction.Value.Text(required())
        3 -> AnNativeTransaction.Value.Flag(flag())
        4 -> { val n=count(256); val v=List(n){required()}.toSet(); require(v.size==n); AnNativeTransaction.Value.Items(v) }
        else -> error("invalid typed preference")
    }
    private fun DataOutputStream.nativeMap(m: Map<String, AnNativeTransaction.Field>) {
        writeInt(m.size); for((k,f) in m.toSortedMap()) { string(k); string(f.kind.name); nativeValue(f.stored); nativeValue(f.widget) }
    }
    private fun DataInputStream.nativeMap(): Map<String, AnNativeTransaction.Field> {
        val m=linkedMapOf<String,AnNativeTransaction.Field>()
        repeat(count(AnEditorModel.MAX_FIELDS)) {
            val k=required(); require(k !in m)
            m[k]=AnNativeTransaction.Field(AnNativeTransaction.Kind.valueOf(required()),requireNotNull(nativeValue()),nativeValue())
        }; return m
    }
    fun encode(session: AnDraftSession): ByteArray? = try {
        val state = session.recovery(); require(AnDraftSession.recover(state) != null)
        val out = Bounded()
        DataOutputStream(out).use { d ->
            d.writeInt(if (state.native == null) MAGIC_TRANSACTION else MAGIC_NATIVE); d.writeInt(state.changes.size); state.changes.forEach { d.change(it) }
            d.writeBoolean(state.witnesses != null); state.witnesses?.let { d.map(it) }; d.writeBoolean(state.restoring)
            d.writeBoolean(state.scratch != null); state.scratch?.let { d.change(it) }
            d.writeBoolean(state.form != null); state.form?.let { f ->
                d.string(f.kind.name); d.map(f.native); d.map(f.effective); d.rows(f.rows); d.writeInt(f.columns)
                d.writeBoolean(f.commandRows != null); f.commandRows?.let { d.rows(it) }; d.string(f.scope)
            }
            d.writeBoolean(state.imported != null); state.imported?.let { d.string(it.raw); d.map(it.baseline) }
            d.string(state.section); d.writeInt(state.page)
            d.writeBoolean(state.confirmed != null); state.confirmed?.let { plan ->
                d.writeInt(plan.changes.size); plan.changes.forEach { d.change(it) }; d.map(plan.witnesses)
            }
            state.native?.let { n ->
                d.writeBoolean(true); d.nativeMap(n.baseline); d.nativeMap(n.expected); d.string(n.pending); d.writeBoolean(n.restoring)
            }
        }
        out.toByteArray()
    } catch (_: Exception) { null }
    fun decode(bytes: ByteArray): AnDraftSession? = try {
        require(bytes.size in 1..MAX_BYTES)
        DataInputStream(ByteArrayInputStream(bytes)).use { d ->
            val version = d.readInt(); require(version == MAGIC || version == MAGIC_TRANSACTION || version == MAGIC_NATIVE)
            val changes=List(d.count(AnEditorModel.MAX_FIELDS)) { d.change() }
            val witnesses=if(d.flag()) d.map(if(version == MAGIC) 8 else AnEditorModel.MAX_FIELDS) else null; val restoring=d.flag()
            val scratch=if(d.flag()) d.change() else null
            val form=if(d.flag()) AnDraftSession.FormDraft(AnDraftSession.FormKind.valueOf(d.required()),d.map(32),d.map(32),d.rows(),d.count(40),if(d.flag()) d.rows() else null,d.string()) else null
            val imported=if(d.flag()) AnDraftSession.ImportDraft(d.required(),d.map(78)) else null
            val section=d.string(); val page=d.count(AnEditorModel.MAX_FIELDS/32)
            val confirmed=if(version != MAGIC && d.flag()) AnDraftSession.LinkedPlan(
                List(d.count(AnEditorModel.MAX_FIELDS)) { d.change() }, d.map(AnEditorModel.MAX_FIELDS)) else null
            val native=if(version == MAGIC_NATIVE && d.flag()) AnNativeTransaction.Recovery(d.nativeMap(),d.nativeMap(),d.string(),d.flag()) else null
            val state=AnDraftSession.Recovery(changes,witnesses,restoring,scratch,form,imported,section,page,confirmed,native)
            require(d.available()==0)
            AnDraftSession.recover(state)
        }
    } catch (_: Exception) { null }
}

/** Authenticated, versioned envelope. Callers supply a device-bound per-session key.
 * The timestamps, exact editor family and canonical token are authenticated as associated data. */
internal object AnDraftEnvelope {
    private const val MAGIC = 0x414E4501
    private const val HEADER = 32
    const val TTL = 30 * 60_000L
    const val MAX_BYTES = AnDraftRecoveryCodec.MAX_BYTES + HEADER + 16
    fun tokenValid(token: String): Boolean = try { UUID.fromString(token).toString() == token } catch (_: IllegalArgumentException) { false }
    private fun identity(token: String, family: String): ByteArray {
        require(tokenValid(token) && family in AnEditorModel.families.values)
        return ("AutoNexus-AN-draft-v1\u0000"+token+"\u0000"+family).toByteArray(Charsets.UTF_8)
    }
    fun seal(key: SecretKey, token: String, family: String, session: AnDraftSession, elapsed: Long, wall: Long): ByteArray? = try {
        require(elapsed >= 0 && wall >= 0)
        val plain = requireNotNull(AnDraftRecoveryCodec.encode(session))
        try {
            val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,key)
            require(cipher.iv.size==12)
            val header=ByteBuffer.allocate(HEADER).putInt(MAGIC).putLong(elapsed).putLong(wall).put(cipher.iv).array()
            cipher.updateAAD(identity(token,family)); cipher.updateAAD(header)
            (header+cipher.doFinal(plain)).takeIf { it.size<=MAX_BYTES }
        } finally { plain.fill(0) }
    } catch (_: Exception) { null }
    fun open(key: SecretKey, token: String, family: String, sealed: ByteArray, elapsed: Long, wall: Long): AnDraftSession? = try {
        require(sealed.size in HEADER+17..MAX_BYTES)
        val buffer=ByteBuffer.wrap(sealed); require(buffer.int==MAGIC)
        val savedElapsed=buffer.long; val savedWall=buffer.long
        require(savedElapsed>=0 && elapsed>=savedElapsed && elapsed-savedElapsed<=TTL && savedWall>=0 && wall>=savedWall && wall-savedWall<=TTL)
        val iv=ByteArray(12); buffer.get(iv)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,iv))
        cipher.updateAAD(identity(token,family)); cipher.updateAAD(sealed,0,HEADER)
        val plain=cipher.doFinal(sealed,HEADER,sealed.size-HEADER)
        try { AnDraftRecoveryCodec.decode(plain) } finally { plain.fill(0) }
    } catch (_: Exception) { null }
}
