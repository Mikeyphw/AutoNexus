package io.github.mikeyphw.autonexus.termuxtasker

import java.util.concurrent.TimeUnit
import java.util.concurrent.FutureTask
import java.io.ByteArrayOutputStream

/** One explicit, fixed, read-only root observation. No caller-supplied commands or arguments. */
object RootReadinessProbe {
    private const val MAX_BYTES = 4096
    private const val WAIT_SECONDS = 18L
    // The root side reduces everything to closed categories and numeric counts.
    // Package paths, broadcast contents, app data, and raw dumps are never returned.
    internal val script = """
        [ "${'$'}(id -u 2>/dev/null)" = 0 ] || exit 13
        echo root=AVAILABLE
        case "${'$'}(id -Z 2>/dev/null)" in
          *:ksu:*) echo provider=KERNELSU_CONTEXT;;
          *:magisk:*) echo provider=MAGISK_CONTEXT;;
          *:apatch:*) echo provider=APATCH_CONTEXT;;
          *) echo provider=UNKNOWN;;
        esac
        case "${'$'}(getprop sys.boot_completed)" in 1) echo boot=COMPLETE;; 0|'') echo boot=NOT_OBSERVED;; *) echo boot=UNKNOWN;; esac
        case "${'$'}(cmd user is-user-unlocked 0 2>/dev/null)" in true) echo unlock0=UNLOCKED;; false) echo unlock0=LOCKED;; *) echo unlock0=UNKNOWN;; esac
        for label in tasker plugin termux thanox; do
          case "${'$'}label" in
            tasker) pkg=net.dinglisch.android.taskerm;;
            plugin) pkg=com.termux.tasker;;
            termux) pkg=com.termux;;
            thanox) pkg=github.tornaco.android.thanos;;
          esac
          if pm path "${'$'}pkg" 2>/dev/null | grep -q '^package:'; then echo "${'$'}label-package=VISIBLE"; else echo "${'$'}label-package=UNKNOWN"; fi
          if pidof "${'$'}pkg" >/dev/null 2>&1; then echo "${'$'}label-process=OBSERVED"; else echo "${'$'}label-process=NOT_OBSERVED"; fi
        done
        if pidof com.termux.tasker:background >/dev/null 2>&1; then echo background-process=OBSERVED; else echo background-process=NOT_OBSERVED; fi
        # A bounded snapshot is not queue history or a readiness guarantee. Count only recognized record headers.
        # The raw dumps never leave the fixed shell pipeline.
        (dumpsys -t 3 activity broadcasts com.termux.tasker 2>/dev/null; printf '\n__AN_DUMP_OK__:%s\n' "${'$'}?") | awk '
          /ACTIVITY MANAGER BROADCAST/ { seen=1 }
          /^[[:space:]]*(BroadcastRecord\{|Broadcast #[0-9]+:|Historical Broadcast #[0-9]+:)/ && /com[.]termux[.]tasker/ {n++}
          {last=${'$'}0}
          END { if (seen && last=="__AN_DUMP_OK__:0") printf "broadcast-records=%d\n", n; else print "broadcast-records=UNKNOWN" }'
        (dumpsys -t 3 activity services com.termux 2>/dev/null; printf '\n__AN_DUMP_OK__:%s\n' "${'$'}?") | awk '
          /ACTIVITY MANAGER SERVICES/ {seen=1}
          /ServiceRecord\{/ && / com[.]termux\// {n++}
          {last=${'$'}0}
          END {if (seen && last=="__AN_DUMP_OK__:0") printf "service-records=%d\n", n; else print "service-records=UNKNOWN"}'
        echo end=COMPLETE
    """.trimIndent()
    private val allowed = linkedMapOf(
        "root" to setOf("AVAILABLE"), "provider" to setOf("KERNELSU_CONTEXT", "MAGISK_CONTEXT", "APATCH_CONTEXT", "UNKNOWN"),
        "boot" to setOf("COMPLETE", "NOT_OBSERVED", "UNKNOWN"), "unlock0" to setOf("UNLOCKED", "LOCKED", "UNKNOWN"))
        .apply {
            for (label in listOf("tasker", "plugin", "termux", "thanox")) {
                put("$label-package", setOf("VISIBLE", "UNKNOWN"))
                put("$label-process", setOf("OBSERVED", "NOT_OBSERVED"))
            }
            put("background-process", setOf("OBSERVED", "NOT_OBSERVED"))
            put("broadcast-records", setOf("UNKNOWN")); put("service-records", setOf("UNKNOWN")); put("end", setOf("COMPLETE"))
        }
    data class Report(val fields: Map<String, String>) {
        fun display(): String = fields.entries.filter { it.key != "end" }.joinToString("\n") { "${it.key}: ${it.value}" } +
            "\nRoot context is a hint; user 0 only. Counts are bounded snapshot observations, not actual broadcast delivery, readiness or Thanox causation."
    }
    internal fun parse(raw: String): Report? {
        if (raw.length > MAX_BYTES) return null
        val lines = raw.lineSequence().filter { it.isNotEmpty() }.toList()
        if (lines.size != allowed.size || lines.lastOrNull() != "end=COMPLETE") return null
        val fields = linkedMapOf<String, String>()
        for (line in lines) {
            val key = line.substringBefore('='); val value = line.substringAfter('=', "")
            val options = allowed[key] ?: return null
            val number = key in setOf("broadcast-records", "service-records") && value.length in 1..9 && value.all { it in '0'..'9' }
            if (fields.put(key, value) != null || (!number && value !in options)) return null
        }
        return Report(fields.toMap())
    }
    // Called only by the explicit companion confirmation. No root check on application startup.
    fun capture(approved: Boolean): Report? {
        if (!approved) return null
        var process: Process? = null
        var reader: Thread? = null
        try {
            val child = ProcessBuilder("su", "-c", "PATH=/system/bin; export PATH;\n$script")
                .redirectErrorStream(true).start()
            process = child
            child.outputStream.close()
            val task = FutureTask<String?> {
                child.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(512)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (out.size() + n > MAX_BYTES) return@FutureTask null
                        out.write(buffer, 0, n)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            }
            reader = Thread(task, "AutoNexus-root-readiness-reader").apply { isDaemon = true; start() }
            if (!child.waitFor(WAIT_SECONDS, TimeUnit.SECONDS) || child.exitValue() != 0) return null
            return task.get(1, TimeUnit.SECONDS)?.let(::parse)
        } catch (_: Exception) { return null }
        finally {
            try { process?.destroy() } catch (_: Exception) { }
            try { if (process?.isAlive == true) process.destroyForcibly() } catch (_: Exception) { }
            try { process?.inputStream?.close() } catch (_: Exception) { }
            reader?.interrupt()
        }
    }
}
