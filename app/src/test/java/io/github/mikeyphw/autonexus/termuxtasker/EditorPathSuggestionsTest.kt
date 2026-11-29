package io.github.mikeyphw.autonexus.termuxtasker

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Current behavior: original Termux v0.9.0 aliases, bounded local names,
 * no shell interpretation, root, or crossing of the approved trees. */
class EditorPathSuggestionsTest {
    @Test fun originalPrefixHomeAndRelativeInputsComplete() {
        val sandbox = Files.createTempDirectory("tt-path-alias-")
        try {
            val scripts = Files.createDirectory(sandbox.resolve("scripts"))
            Files.write(scripts.resolve("probe.sh"), ByteArray(0))
            val prefix = Files.createDirectory(sandbox.resolve("usr"))
            val bin = Files.createDirectory(prefix.resolve("bin"))
            Files.write(bin.resolve("python3"), ByteArray(0))
            val home = Files.createDirectory(sandbox.resolve("home"))
            Files.write(home.resolve("start.sh"), ByteArray(0))
            assertEquals(listOf("probe.sh"), EditorPathSuggestions.complete(
                scripts.toFile(), "pro", false, prefix.toFile(), home.toFile()))
            assertEquals(listOf("$" + "PREFIX/bin/python3"), EditorPathSuggestions.complete(
                scripts.toFile(), "$" + "PREFIX/bin/py", false, prefix.toFile(), home.toFile()))
            assertEquals(listOf("~/start.sh"), EditorPathSuggestions.complete(
                scripts.toFile(), "~/st", false, prefix.toFile(), home.toFile()))
            assertEquals(listOf(bin.resolve("python3").toString()), EditorPathSuggestions.complete(
                scripts.toFile(), bin.resolve("py").toString(), false, prefix.toFile(), home.toFile()))
        } finally { sandbox.toFile().deleteRecursively() }
    }

    @Test fun directoryModeFiltersFilesAndPreservesTypedAlias() {
        val sandbox = Files.createTempDirectory("tt-path-dir-")
        try {
            val scripts = Files.createDirectory(sandbox.resolve("scripts"))
            Files.createDirectory(scripts.resolve("nested"))
            Files.write(scripts.resolve("note.sh"), ByteArray(0))
            val prefix = Files.createDirectory(sandbox.resolve("usr"))
            Files.createDirectory(prefix.resolve("bin"))
            val home = Files.createDirectory(sandbox.resolve("home"))
            assertEquals(listOf("nested"), EditorPathSuggestions.complete(
                scripts.toFile(), "n", true, prefix.toFile(), home.toFile()))
            assertEquals(listOf("$" + "PREFIX/bin"), EditorPathSuggestions.complete(
                scripts.toFile(), "$" + "PREFIX/", true, prefix.toFile(), home.toFile()))
        } finally { sandbox.toFile().deleteRecursively() }
    }

    @Test fun hugeUnknownVariableAndTraversalInputsFailClosed() {
        val sandbox = Files.createTempDirectory("tt-path-negative-")
        try {
            val scripts = Files.createDirectory(sandbox.resolve("scripts"))
            val prefix = Files.createDirectory(sandbox.resolve("usr"))
            val home = Files.createDirectory(sandbox.resolve("home"))
            for (bad in listOf("%var/script", "$" + "OTHER/", "~stranger/a",
                "a".repeat(1025), "a\u0000b", "$" + "PREFIX/../../", "../", "/tmp/")) {
                assertTrue(EditorPathSuggestions.complete(scripts.toFile(), bad, false,
                    prefix.toFile(), home.toFile()).isEmpty())
            }
        } finally { sandbox.toFile().deleteRecursively() }
    }

    @Test fun symlinkEscapeRejectedInternalAliasAllowed() {
        val sandbox = Files.createTempDirectory("tt-path-links-")
        val external = Files.createTempDirectory("tt-path-external-")
        try {
            val scripts = Files.createDirectory(sandbox.resolve("scripts"))
            val prefix = Files.createDirectory(sandbox.resolve("usr"))
            val bin = Files.createDirectory(prefix.resolve("bin"))
            val home = Files.createDirectory(sandbox.resolve("home"))
            Files.write(bin.resolve("python3"), ByteArray(0))
            Files.write(external.resolve("private"), ByteArray(0))
            Files.createSymbolicLink(prefix.resolve("escape"), external)
            Files.createSymbolicLink(bin.resolve("pylink"), bin.resolve("python3"))
            assertEquals(listOf("$" + "PREFIX/bin/pylink"), EditorPathSuggestions.complete(
                scripts.toFile(), "$" + "PREFIX/bin/pyl", false, prefix.toFile(), home.toFile()))
            assertTrue(EditorPathSuggestions.complete(scripts.toFile(), "$" + "PREFIX/escape/",
                false, prefix.toFile(), home.toFile()).isEmpty())
        } finally { sandbox.toFile().deleteRecursively(); external.toFile().deleteRecursively() }
    }

    @Test fun completionNeverExceedsDisplayCap() {
        val sandbox = Files.createTempDirectory("tt-path-bounded-")
        try {
            val scripts = Files.createDirectory(sandbox.resolve("scripts"))
            repeat(EditorPathSuggestions.MAX_OPTIONS + 20) { Files.write(scripts.resolve("item$it"), ByteArray(0)) }
            val values = EditorPathSuggestions.complete(scripts.toFile(), "item", false,
                scripts.toFile(), scripts.toFile())
            assertEquals(EditorPathSuggestions.MAX_OPTIONS, values.size)
        } finally { sandbox.toFile().deleteRecursively() }
    }
}
