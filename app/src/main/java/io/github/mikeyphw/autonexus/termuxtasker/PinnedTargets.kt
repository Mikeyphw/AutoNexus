package io.github.mikeyphw.autonexus.termuxtasker

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/** Exact reviewed installed binaries. APK hashing runs off the host's execution thread. */
object PinnedTargets {
    data class Target(val pkg: String, val name: String, val code: Long, val cert: String,
                      val apk: String, val bytes: Long)
    private const val TASKER_BYTES = 48334838L
    private const val PLUGIN_BYTES = 2892038L
    val TASKER = Target("net.dinglisch.android.taskerm", "6.7.9", 5455,
        "973fe25b9be28fb7436d49582b04277767c852539be31783d134a55621b6636d",
        "75a25af3cc9b7102180bf815c75a39e553ec0f86c99338577136d0800b424aae", TASKER_BYTES)
    val TERMUX = Target("com.termux", "0.119.0-beta.3", 1022, TraceProtocol.CERTIFICATE_SHA256,
        "fdd476982cd74f2f00aac12d3683b1fa260a0b2d146411b94e09d773be3a7b56", 114920926L)
    val PLUGIN = Target(TraceProtocol.PLUGIN, TraceProtocol.VERSION_NAME, TraceProtocol.VERSION_CODE,
        TraceProtocol.CERTIFICATE_SHA256,
        "f8cd889f9987759bcaeb68b8a8ba337085b5938b97a5cd9f05a4e610d411ef5e", PLUGIN_BYTES)

    private data class Identity(val uid: Int, val path: String, val update: Long)
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it.toInt() and 255) }
    @Suppress("DEPRECATION")
    private fun identity(context: Context, target: Target): Identity? = try {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
                    else PackageManager.GET_SIGNATURES
        val info = if (Build.VERSION.SDK_INT >= 33)
            context.packageManager.getPackageInfo(target.pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
        else context.packageManager.getPackageInfo(target.pkg, flags)
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        val signs = if (Build.VERSION.SDK_INT >= 28) {
            if (info.signingInfo?.hasMultipleSigners() == true) null else info.signingInfo?.apkContentsSigners
        } else info.signatures
        val app = info.applicationInfo
        if (info.packageName != target.pkg || info.versionName != target.name || code != target.code ||
            signs?.size != 1 || app == null || !app.splitSourceDirs.isNullOrEmpty() ||
            MessageDigest.getInstance("SHA-256").digest(signs[0].toByteArray()).hex() != target.cert) null
        else Identity(app.uid, app.sourceDir, info.lastUpdateTime)
    } catch (_: Exception) { null }

    fun uid(context: Context, target: Target): Int? = identity(context, target)?.uid

    fun exact(context: Context, target: Target): Boolean = try {
        val before = identity(context, target)
        if (before == null) false else {
            val file = File(before.path)
            if (file.length() != target.bytes) false else {
                val md = MessageDigest.getInstance("SHA-256")
                var total = 0L
                file.inputStream().use { stream ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = stream.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > target.bytes) throw IllegalArgumentException("APK size changed")
                        md.update(buf, 0, n)
                    }
                }
                total == target.bytes && md.digest().hex() == target.apk && identity(context, target) == before
            }
        }
    } catch (_: Exception) { false }

}
