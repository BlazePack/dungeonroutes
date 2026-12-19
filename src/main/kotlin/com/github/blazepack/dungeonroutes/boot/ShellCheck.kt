package com.github.blazepack.dungeonroutes.boot

import com.google.gson.JsonParser
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Decides whether a new jar can be applied live: it can only if the loader part (this package, the mixins,
 * nested jars, the mixin config and fabric.mod.json apart from its version) is byte-for-byte the same as
 * the jar the game started with. No Minecraft classes here, so it is unit tested.
 */
object ShellCheck {
    private const val PKG = "com/github/blazepack/dungeonroutes/"

    private fun isLoaderEntry(name: String) =
        name.startsWith("${PKG}boot/") ||
            name.startsWith("${PKG}mixin/") ||
            name.startsWith("META-INF/jars/") ||
            name == "dungeonroutes.mixins.json" ||
            name == "fabric.mod.json"

    /** SHA-256 of every loader entry, by entry name. */
    fun fingerprint(jar: Path): Map<String, String> {
        val out = sortedMapOf<String, String>()
        ZipFile(jar.toFile()).use { zip ->
            for (e in zip.entries()) {
                if (e.isDirectory || !isLoaderEntry(e.name)) continue
                var bytes = zip.getInputStream(e).use { it.readBytes() }
                if (e.name == "fabric.mod.json") bytes = withoutVersion(bytes)
                out[e.name] = sha256(bytes)
            }
        }
        return out
    }

    /** Loader entries that differ between the two jars (added, removed or changed). Empty = safe to swap live. */
    fun loaderChanges(running: Path, next: Path): List<String> {
        val a = fingerprint(running)
        val b = fingerprint(next)
        return (a.keys + b.keys).filter { a[it] != b[it] }.sorted()
    }

    private fun withoutVersion(bytes: ByteArray): ByteArray = try {
        val o = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
        o.remove("version")
        o.toString().toByteArray(Charsets.UTF_8)
    } catch (_: Exception) {
        bytes
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
