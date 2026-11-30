package io.github.mikeyphw.autonexus.termuxtasker

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.UserManager
import android.content.SharedPreferences

/** The only cross-UID configuration channel. No external mutation or private payload reads. */
object BootTimeoutSettings {
    const val MODULE = "io.github.mikeyphw.autonexus"
    const val AUTHORITY = "$MODULE.boot_timeout"
    const val METHOD = "read_boot_timeout_v1"
    const val SCHEMA = 1
    private const val PREFS = "tt_boot_timeout_v1" // historical credential-protected data
    private const val DEVICE_PREFS = "tt_boot_timeout_device_v1"
    private fun decodeMap(map: Map<String, *>): BootTimeoutPolicy.Settings? = try {
        if (map.keys != setOf("schema", "enabled", "extra", "window") || map["schema"] != SCHEMA) null
        else BootTimeoutPolicy.Settings(map["enabled"] as Boolean, map["extra"] as Int,
            map["window"] as Int).takeIf { it.valid() }
    } catch (_: Exception) { null }
    private fun device(context: Context) = context.createDeviceProtectedStorageContext()
        .getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE)
    private fun store(prefs: SharedPreferences, settings: BootTimeoutPolicy.Settings) = prefs.edit()
        .putInt("schema", SCHEMA).putBoolean("enabled", settings.enabled)
        .putInt("extra", settings.extraSeconds).putInt("window", settings.bootWindowSeconds).commit()

    /** Only the boolean/numeric opt-in policy is device-protected. No script or notification data. */
    @Synchronized fun read(context: Context): BootTimeoutPolicy.Settings? = try {
        val prefs = device(context)
        val map = prefs.all
        if (map.isNotEmpty()) decodeMap(map) // corrupt device policy never falls back to old opt-in
        else if (context.isDeviceProtectedStorage ||
            context.getSystemService(UserManager::class.java)?.isUserUnlocked != true) null
        else {
            // The normal application context is credential-protected. Never
            // mistake device storage for the legacy policy or use hidden APIs.
            val legacy = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
            val value = if (legacy.isEmpty()) BootTimeoutPolicy.Settings() else decodeMap(legacy)
            value?.takeIf { store(prefs, it) } // publish complete policy or remain unavailable
        }
    } catch (_: Exception) { null }
    @Synchronized fun write(context: Context, settings: BootTimeoutPolicy.Settings): Boolean = try {
        settings.valid() && read(context) != null && store(device(context), settings)
    } catch (_: Exception) { false }
    fun encode(settings: BootTimeoutPolicy.Settings) = Bundle().apply {
        putInt("schema", SCHEMA); putBoolean("enabled", settings.enabled)
        putInt("extra", settings.extraSeconds); putInt("window", settings.bootWindowSeconds)
    }
    @Suppress("DEPRECATION")
    fun decode(reply: Bundle?): BootTimeoutPolicy.Settings? = try {
        if (reply == null || reply.keySet() != setOf("schema", "enabled", "extra", "window") ||
            reply.get("schema") != SCHEMA) null
        else BootTimeoutPolicy.Settings(reply.get("enabled") as Boolean, reply.get("extra") as Int,
            reply.get("window") as Int).takeIf { it.valid() }
    } catch (_: Exception) { null }
}

/** Binder UID + OS-verified calling package + pinned signing identity, no caller arguments. */
class BootTimeoutSettingsProvider : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val c = context ?: throw SecurityException("Unavailable")
        val uid = Binder.getCallingUid()
        val pkg = PinnedTargets.TASKER.pkg
        if (method != BootTimeoutSettings.METHOD || arg != null || extras != null || callingPackage != pkg ||
            c.packageManager.getPackagesForUid(uid)?.toSet() != setOf(pkg) || PinnedTargets.uid(c, PinnedTargets.TASKER) != uid)
            throw SecurityException("Unauthorized settings request")
        val value = BootTimeoutSettings.read(c) ?: return Bundle()
        return BootTimeoutSettings.encode(value)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = denied()
    override fun getType(uri: Uri): String? = denied()
    override fun insert(uri: Uri, values: ContentValues?): Uri? = denied()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = denied()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = denied()
    private fun denied(): Nothing = throw SecurityException("Unsupported operation")
}
