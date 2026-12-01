package io.github.mikeyphw.autonexus.autonotification

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import io.github.mikeyphw.autonexus.termuxtasker.PinnedTargets

/** Local opt-in; the only exported response is a closed boolean setting. */
object AnRestoreSettings {
    const val MODULE = "io.github.mikeyphw.autonexus"
    const val AUTHORITY = "$MODULE.an_restore"
    const val METHOD = "read_html_restore_v1"
    private const val PREFS = "an_restore_v1"
    fun read(context: Context): Boolean? = try {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        if (p.isEmpty()) false else if (p.keys == setOf("schema", "enabled") && p["schema"] == 1) p["enabled"] as? Boolean else null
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
}

/** No notification data, generic root operations or mutation routes. */
class AnRestoreSettingsProvider : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val c = context ?: throw SecurityException("Unavailable")
        val uid = Binder.getCallingUid()
        val target = when (method) {
            AnRestoreSettings.METHOD -> AnSystemIdentity.target
            AnEditorPolicy.METHOD -> AnIdentity.target
            else -> throw SecurityException("Unauthorized settings request")
        }
        if (arg != null || extras != null || callingPackage != target.pkg ||
            c.packageManager.getPackagesForUid(uid)?.toSet() != setOf(target.pkg) ||
            (method == AnRestoreSettings.METHOD && !AnSystemIdentity.compatibleBuild()) || PinnedTargets.uid(c, target) != uid)
            throw SecurityException("Unauthorized settings request")
        return when (method) {
            AnEditorPolicy.METHOD -> AnEditorPolicy.read(c)?.let(AnEditorPolicy::encode) ?: Bundle()
            else -> AnRestoreSettings.read(c)?.let(AnRestoreSettings::encode) ?: Bundle()
        }
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = denied()
    override fun getType(uri: Uri): String? = denied()
    override fun insert(uri: Uri, values: ContentValues?): Uri? = denied()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = denied()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = denied()
    private fun denied(): Nothing = throw SecurityException("Unsupported operation")
}
