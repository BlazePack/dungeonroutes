package com.github.blazepack.dungeonroutes.boot

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleasesTest {
    private fun asset(name: String) = ReleaseAsset(name, "https://api.github.com/x/$name", "https://github.com/x/$name", 10, null)

    @Test
    fun comparesNumerically() {
        assertTrue(Releases.isNewer("0.10.0", "0.9.2"))
        assertTrue(Releases.isNewer("v0.3.0", "0.2.0"))
        assertTrue(Releases.isNewer("1.0", "0.99.99"))
        assertEquals(0, Releases.compareVersions("1.0", "1.0.0"))
        assertFalse(Releases.isNewer("0.2.0", "0.2.0"))
        assertFalse(Releases.isNewer("0.1.9", "0.2.0"))
    }

    @Test
    fun preReleaseIsOlderThanRelease() {
        assertTrue(Releases.isNewer("1.0.0", "1.0.0-beta"))
        assertFalse(Releases.isNewer("1.0.0-beta", "1.0.0"))
        assertTrue(Releases.isNewer("1.0.0-beta.2", "1.0.0-beta.1"))
        assertTrue(Releases.isNewer("1.0.0-beta.10", "1.0.0-beta.9"))
        assertTrue(Releases.isNewer("1.0.0-beta", "1.0.0-alpha"))
        assertTrue(Releases.isNewer("1.0.1-beta", "1.0.0"))
    }

    @Test
    fun ignoresBuildMetadata() {
        assertEquals(0, Releases.compareVersions("1.2.3+build.5", "1.2.3"))
        assertEquals(0, Releases.compareVersions("1.2.3+a", "1.2.3+b"))
    }

    @Test
    fun picksJarForMinecraftVersion() {
        val assets = listOf(
            asset("dungeonroutes-mc26.2-0.3.0.jar"),
            asset("dungeonroutes-mc26.3-0.3.0.jar"),
            asset("dungeonroutes-mc26.3-0.3.0-sources.jar"),
            asset("notes.txt"),
        )
        assertEquals("dungeonroutes-mc26.3-0.3.0.jar", Releases.pickAsset(assets, "26.3")?.name)
        assertEquals("dungeonroutes-mc26.2-0.3.0.jar", Releases.pickAsset(assets, "26.2")?.name)
        assertNull(Releases.pickAsset(assets, "26.1"))
    }

    @Test
    fun mcVersionMustMatchExactly() {
        val assets = listOf(asset("mod-mc26.3.1-1.0.jar"), asset("mod-mc26.3-1.0.jar"))
        assertEquals("mod-mc26.3-1.0.jar", Releases.pickAsset(assets, "26.3")?.name)
        assertEquals("mod-mc26.3.1-1.0.jar", Releases.pickAsset(assets, "26.3.1")?.name)
    }

    @Test
    fun singleJarIsUsedWhateverItsName() {
        assertEquals("mod.jar", Releases.pickAsset(listOf(asset("mod.jar"), asset("mod-sources.jar")), "26.3")?.name)
        assertNull(Releases.pickAsset(listOf(asset("readme.md")), "26.3"))
    }

    @Test
    fun parsesGitHubRelease() {
        val json = """
            {"tag_name":"v0.3.0","html_url":"https://github.com/BlazePack/dungeonroutes/releases/tag/v0.3.0",
             "draft":false,"prerelease":false,
             "assets":[
               {"name":"dungeonroutes-mc26.3-0.3.0.jar","url":"https://api.github.com/repos/BlazePack/dungeonroutes/releases/assets/1",
                "browser_download_url":"https://github.com/BlazePack/dungeonroutes/releases/download/v0.3.0/dungeonroutes-mc26.3-0.3.0.jar",
                "size":130000,"digest":"sha256:ABCDEF0123"},
               {"name":"x.jar","url":"u","browser_download_url":"d","size":1,"digest":null}
             ]}
        """.trimIndent()
        val r = Releases.parse(json)
        assertEquals("v0.3.0", r.tag)
        assertEquals("0.3.0", r.version)
        assertEquals(2, r.assets.size)
        val a = r.assets[0]
        assertEquals("https://api.github.com/repos/BlazePack/dungeonroutes/releases/assets/1", a.apiUrl)
        assertEquals(130000L, a.size)
        assertEquals("abcdef0123", a.sha256)
        assertNull(r.assets[1].sha256)
    }
}
