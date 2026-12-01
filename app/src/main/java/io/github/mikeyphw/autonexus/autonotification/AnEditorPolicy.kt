package io.github.mikeyphw.autonexus.autonotification

import android.content.Context
import android.net.Uri
import android.os.Bundle

/** Independent safe-off editor and metadata-observation request; no Tasker settings are stored. */
internal object AnEditorPolicy {
    const val METHOD = "read_enhanced_editor_v1"
    const val MODULE = "io.github.mikeyphw.autonexus"
    const val AUTHORITY = "$MODULE.an_restore"
    private const val PREFS = "an_enhanced_editor_v1"
    fun read(context: Context): Boolean? = try {
        val values = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        if (values.isEmpty()) false else if (values.keys == setOf("schema", "enabled") && values["schema"] == 1) values["enabled"] as? Boolean else null
    } catch (_: Exception) { null }
    fun write(context: Context, enabled: Boolean): Boolean = try {
        read(context) != null && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("schema", 1).putBoolean("enabled", enabled).commit()
    } catch (_: Exception) { false }
    fun encode(enabled: Boolean) = Bundle().apply { putInt("schema", 1); putBoolean("enabled", enabled) }
    @Suppress("DEPRECATION")
    fun decode(reply: Bundle?): Boolean? = try {
        if (reply?.keySet() == setOf("schema", "enabled") && reply.get("schema") == 1) reply.get("enabled") as? Boolean else null
    } catch (_: Exception) { null }
    /** Off-main-thread, once per exact target process. Missing, foreign or malformed provider = off. */
    fun requested(context: Context): Boolean = try {
        val owner = context.packageManager.resolveContentProvider(AUTHORITY, 0)
        owner?.packageName == MODULE && owner.exported && decode(context.contentResolver.call(Uri.parse("content://$AUTHORITY"), METHOD, null, null)) == true
    } catch (_: Exception) { false }
}
