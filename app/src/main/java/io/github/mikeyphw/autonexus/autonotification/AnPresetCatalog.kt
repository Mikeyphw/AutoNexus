package io.github.mikeyphw.autonexus.autonotification

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Companion-owned, explicitly authored text templates; never captures original fields. */
internal object AnPresetCatalog {
    const val MAX_PRESETS = 12
    const val MAX_RAW = 8192
    const val MAX_BYTES = 65536
    private const val MAGIC = 0x414e5001 // ANP, schema 1
    data class Catalog(val presets: Map<String, String>)
    val empty = Catalog(emptyMap())
    fun validName(name: String): Boolean = name.length in 1..48 && name == name.trim() &&
        name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in " _-." }
    fun validRaw(raw: String): Boolean = raw.length <= MAX_RAW && AnEditorModel.parseNotifyImport(raw) != null &&
        raw.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8) == raw
    fun put(catalog: Catalog, name: String, raw: String, replace: Boolean): Catalog? {
        if (!validName(name) || !validRaw(raw) || (name in catalog.presets) != replace) return null
        val next = Catalog((catalog.presets + (name to raw)).toSortedMap())
        return next.takeIf { encode(it) != null }
    }
    fun remove(catalog: Catalog, name: String): Catalog? = if (name in catalog.presets)
        Catalog((catalog.presets - name).toSortedMap()) else null
    fun encode(catalog: Catalog): ByteArray? = try {
        if (catalog.presets.size > MAX_PRESETS || catalog.presets.any { (name, raw) -> !validName(name) || !validRaw(raw) }) null
        else ByteArrayOutputStream().let { buffer ->
            DataOutputStream(buffer).use { stream ->
                stream.writeInt(MAGIC); stream.writeInt(catalog.presets.size)
                fun writeText(value: String) {
                    val bytes = value.toByteArray(Charsets.UTF_8); stream.writeInt(bytes.size); stream.write(bytes)
                }
                catalog.presets.toSortedMap().forEach { (name, raw) -> writeText(name); writeText(raw) }
            }
            buffer.toByteArray().takeIf { it.size <= MAX_BYTES }
        }
    } catch (_: Exception) { null }
    fun decode(bytes: ByteArray): Catalog? {
        if (bytes.size !in 8..MAX_BYTES) return null
        return try {
            DataInputStream(ByteArrayInputStream(bytes)).use { stream ->
                if (stream.readInt() != MAGIC) return null
                val count = stream.readInt(); if (count !in 0..MAX_PRESETS) return null
                fun readText(max: Int): String {
                    val length = stream.readInt(); require(length in 0..max && length <= stream.available())
                    val raw = ByteArray(length); stream.readFully(raw)
                    return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString()
                }
                val values = linkedMapOf<String, String>()
                repeat(count) {
                    val name = readText(48); val raw = readText(MAX_RAW * 4)
                    if (!validName(name) || !validRaw(raw) || values.put(name, raw) != null) return null
                }
                if (stream.read() != -1) return null
                val catalog = Catalog(values.toSortedMap())
                catalog.takeIf { encode(it)?.contentEquals(bytes) == true }
            }
        } catch (_: Exception) { null }
    }
}
