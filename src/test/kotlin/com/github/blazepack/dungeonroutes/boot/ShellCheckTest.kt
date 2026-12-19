package com.github.blazepack.dungeonroutes.boot

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShellCheckTest {
    private val dir: Path = Files.createTempDirectory("shellcheck")
    private val p = "com/github/blazepack/dungeonroutes"

    private fun jar(name: String, entries: Map<String, String>): Path {
        val f = dir.resolve(name)
        ZipOutputStream(Files.newOutputStream(f)).use { z ->
            for ((k, v) in entries) {
                z.putNextEntry(ZipEntry(k))
                z.write(v.toByteArray())
                z.closeEntry()
            }
        }
        return f
    }

    private fun base(version: String) = mapOf(
        "fabric.mod.json" to """{"schemaVersion":1,"id":"dungeonroutes","version":"$version","depends":{"devonian":"*"}}""",
        "dungeonroutes.mixins.json" to "{}",
        "$p/boot/Boot.class" to "boot",
        "$p/mixin/DevonianMixin.class" to "mixin",
        "$p/RoutesModuleImpl.class" to "module $version",
        "$p/features/RouteGuide.class" to "guide $version",
    )

    @Test
    fun moduleOnlyChangeCanSwapLive() {
        val a = jar("a.jar", base("0.3.0"))
        val b = jar("b.jar", base("0.3.1"))
        assertEquals(emptyList(), ShellCheck.loaderChanges(a, b))
    }

    @Test
    fun loaderChangeIsDetected() {
        val a = jar("a.jar", base("0.3.0"))
        val b = jar("b.jar", base("0.3.1") + ("$p/boot/Boot.class" to "boot v2"))
        assertEquals(listOf("$p/boot/Boot.class"), ShellCheck.loaderChanges(a, b))
    }

    @Test
    fun newLoaderClassMixinOrNestedJarIsDetected() {
        val a = jar("a.jar", base("0.3.0"))
        val b = jar(
            "b.jar",
            base("0.3.1") + mapOf(
                "$p/boot/NewThing.class" to "x",
                "$p/mixin/OtherMixin.class" to "y",
                "META-INF/jars/lib.jar" to "z",
            ),
        )
        assertEquals(
            listOf("$p/boot/NewThing.class", "$p/mixin/OtherMixin.class", "META-INF/jars/lib.jar").sorted(),
            ShellCheck.loaderChanges(a, b),
        )
    }

    @Test
    fun fabricModJsonChangeBesidesVersionIsDetected() {
        val a = jar("a.jar", base("0.3.0"))
        val changed = base("0.3.1") + ("fabric.mod.json" to """{"schemaVersion":1,"id":"dungeonroutes","version":"0.3.1","depends":{"devonian":">=1.39"}}""")
        val b = jar("b.jar", changed)
        assertTrue("fabric.mod.json" in ShellCheck.loaderChanges(a, b))
    }
}
