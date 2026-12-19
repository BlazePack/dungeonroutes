package com.github.blazepack.dungeonroutes.boot

import com.google.gson.JsonObject
import com.google.gson.JsonParser

/*
 * GitHub release parsing, version comparison and jar choice. No Minecraft classes here, so it is unit tested.
 */

data class ReleaseAsset(
    val name: String,
    /** API url; with `Accept: application/octet-stream` it redirects to the file (works for private repos with a token). */
    val apiUrl: String,
    val downloadUrl: String,
    val size: Long,
    /** Lowercase hex SHA-256 from the asset's `digest` field, if GitHub gave one. */
    val sha256: String?,
)

data class Release(val tag: String, val assets: List<ReleaseAsset>, val htmlUrl: String) {
    /** Tag without a leading `v`. */
    val version: String get() = tag.removePrefix("v").removePrefix("V")
}

object Releases {
    fun parse(json: String): Release {
        val o = JsonParser.parseString(json).asJsonObject
        val assets = o.getAsJsonArray("assets")?.map { it.asJsonObject }?.map { a ->
            ReleaseAsset(
                name = a.str("name") ?: "",
                apiUrl = a.str("url") ?: "",
                downloadUrl = a.str("browser_download_url") ?: "",
                size = a.get("size")?.takeIf { !it.isJsonNull }?.asLong ?: -1L,
                sha256 = a.str("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
            )
        } ?: emptyList()
        return Release(o.str("tag_name") ?: error("release has no tag_name"), assets, o.str("html_url") ?: "")
    }

    private fun JsonObject.str(key: String): String? = get(key)?.takeIf { !it.isJsonNull }?.asString

    /**
     * Compares versions numerically (`0.10.0` > `0.9.2`). A pre-release is older than its release
     * (`1.0.0-beta` < `1.0.0`). Build metadata after `+` is ignored. A leading `v` is allowed.
     */
    fun compareVersions(a: String, b: String): Int {
        val (mainA, preA) = split(a)
        val (mainB, preB) = split(b)
        for (i in 0 until maxOf(mainA.size, mainB.size)) {
            val c = mainA.getOrElse(i) { 0 }.compareTo(mainB.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        if (preA == null || preB == null) return if (preA == preB) 0 else if (preA == null) 1 else -1
        val pa = preA.split('.')
        val pb = preB.split('.')
        for (i in 0 until minOf(pa.size, pb.size)) {
            val na = pa[i].toLongOrNull()
            val nb = pb[i].toLongOrNull()
            val c = when {
                na != null && nb != null -> na.compareTo(nb)
                na != null -> -1
                nb != null -> 1
                else -> pa[i].compareTo(pb[i])
            }
            if (c != 0) return c
        }
        return pa.size.compareTo(pb.size)
    }

    fun isNewer(candidate: String, current: String) = compareVersions(candidate, current) > 0

    private fun split(v: String): Pair<List<Long>, String?> {
        val s = v.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val dash = s.indexOf('-')
        val main = if (dash >= 0) s.substring(0, dash) else s
        val pre = if (dash >= 0) s.substring(dash + 1) else null
        val nums = main.split('.').map { part -> part.takeWhile { it.isDigit() }.toLongOrNull() ?: 0L }
        return nums to pre
    }

    /**
     * The jar to download: ends in `.jar` and isn't a sources jar. If there are several, the one built for
     * [mcVersion] (e.g. `dungeonroutes-mc26.3-0.3.0.jar`). Null if none fits or it's ambiguous.
     */
    fun pickAsset(assets: List<ReleaseAsset>, mcVersion: String): ReleaseAsset? {
        val jars = assets.filter { it.name.endsWith(".jar") && !it.name.endsWith("-sources.jar") && !it.name.endsWith("-dev.jar") }
        if (jars.size <= 1) return jars.firstOrNull()
        // The MC version must not be part of a longer version: 26.3 must not match 26.3.1 or 126.3.
        val re = Regex("(?<![0-9.])${Regex.escape(mcVersion)}(?![.]?[0-9])")
        return jars.filter { re.containsMatchIn(it.name.removeSuffix(".jar")) }
            .singleOrNull()
    }
}
