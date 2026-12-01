package io.github.mikeyphw.autonexus.autonotification

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Per-draft Android Keystore wrapping key. Only the explicitly opted-in draft is recoverable.
 * Key creation, lookup, deletion and wrapping run on one bounded worker, never on lifecycle callbacks.
 * The cached software data key permits a bounded in-memory seal during onSaveInstanceState. */
internal object AnDraftKeys {
    private const val PREFIX = "io.github.mikeyphw.autonexus.an.draft.v1."
    private const val WRAPPED_BYTES = 12 + 32 + 16
    private const val MAX_KEYS = 16
    private const val MAX_KEY_AGE = 24 * 60 * 60_000L
    const val MAX_STATE_BYTES = WRAPPED_BYTES + AnDraftEnvelope.MAX_BYTES
    data class Prepared(val key: SecretKey, val wrapped: ByteArray) {
        fun seal(token: String, family: String, session: AnDraftSession, elapsed: Long, wall: Long): ByteArray? =
            AnDraftEnvelope.seal(key,token,family,session,elapsed,wall)?.let { wrapped + it }
    }
    data class Restored(val prepared: Prepared, val session: AnDraftSession)
    private val executor = ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,ArrayBlockingQueue(16),
        { task -> Thread(task,"AutoNexus-AN-draft-key").apply { isDaemon=true } })
    fun submit(task: () -> Unit): Boolean = try { executor.execute { task() }; true } catch (_: Exception) { false }
    private fun alias(token: String): String { require(AnDraftEnvelope.tokenValid(token)); return PREFIX + token }
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun aad(token: String, family: String): ByteArray {
        require(AnDraftEnvelope.tokenValid(token) && family in AnEditorModel.families.values)
        return ("AutoNexus-AN-key-v1\u0000"+token+"\u0000"+family).toByteArray(Charsets.UTF_8)
    }
    private fun ownedAliases(ks: KeyStore): List<String> {
        val result=ArrayList<String>(); val aliases=ks.aliases(); var scanned=0
        while (aliases.hasMoreElements()) {
            require(++scanned<=4096); val name=aliases.nextElement()
            if(name.startsWith(PREFIX) && AnDraftEnvelope.tokenValid(name.removePrefix(PREFIX))) { require(result.size<256); result.add(name) }
        }
        return result
    }
    fun prepare(token: String, family: String, protectedTokens: Set<String>, wall: Long): Prepared? = try {
        val name=alias(token); val ks=store(); require(!ks.containsAlias(name))
        // Only exact aliases owned by this namespace; never enumerate or remove other app keys.
        val owned=ownedAliases(ks)
        for (item in owned) {
            val date=ks.getCreationDate(item)?.time ?: continue
            if (item.removePrefix(PREFIX) !in protectedTokens && date>=0 && wall>=date && wall-date>MAX_KEY_AGE) ks.deleteEntry(item)
        }
        require(ownedAliases(ks).size < MAX_KEYS)
        val generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).setUserAuthenticationRequired(false).setKeySize(256).build())
        val master=generator.generateKey()
        try {
            val raw=ByteArray(32); SecureRandom().nextBytes(raw)
            try {
                val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,master); cipher.updateAAD(aad(token,family))
                require(cipher.iv.size==12)
                val wrapped=cipher.iv+cipher.doFinal(raw); require(wrapped.size==WRAPPED_BYTES)
                Prepared(SecretKeySpec(raw,"AES"),wrapped)
            } finally { raw.fill(0) }
        } catch (_: Exception) { try { ks.deleteEntry(name) } catch (_: Exception) {}; null }
    } catch (_: Exception) { null }
    fun restore(token: String, family: String, bytes: ByteArray, elapsed: Long, wall: Long): Restored? = try {
        require(bytes.size in WRAPPED_BYTES+49..MAX_STATE_BYTES)
        val master=store().getKey(alias(token),null) as? SecretKey ?: throw IllegalStateException("key unavailable")
        val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,master,GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        cipher.updateAAD(aad(token,family))
        val raw=cipher.doFinal(bytes,12,WRAPPED_BYTES-12)
        try {
            require(raw.size==32)
            val key=SecretKeySpec(raw,"AES")
            val session=AnDraftEnvelope.open(key,token,family,bytes.copyOfRange(WRAPPED_BYTES,bytes.size),elapsed,wall)
            session?.let { Restored(Prepared(key,bytes.copyOfRange(0,WRAPPED_BYTES)),it) }
        } finally { raw.fill(0) }
    } catch (_: Exception) { null }
    fun delete(token: String): Boolean = try { val name=alias(token); val ks=store(); if(ks.containsAlias(name)) ks.deleteEntry(name); !ks.containsAlias(name) } catch (_: Exception) { false }
}
