package com.github.blazepack.dungeonroutes.config

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class ConfigTest {
    private fun slider(key: String) = DecimalSlider(key, 0.8, 0.0, 1.0, null, null, "Test", "Test", null)
    private fun intSlider(key: String) = IntSlider(key, 40, 10, 100, null, null, "Test", "Test", null)
    private fun selection(key: String) = Selection(key, 0, listOf("a", "b", "c"), null, null, "Test", "Test", null)

    @Test
    fun settingsMadeAfterLoadReadTheirSavedValues() {
        val dir = Files.createTempDirectory("dr-config")
        val file = dir.resolve("dungeonroutes.json")
        Config.fileOverride = file

        // A v0.4.0 file: sliders were saved back as 0 by the old loading bug, so they are ignored.
        Files.writeString(file, """{"old${'$'}room": 0.0, "old${'$'}icon": 0, "old${'$'}sel": 2}""")
        Config.load()
        assertEquals(0.8, slider("old\$room").get())
        assertEquals(40, intSlider("old\$icon").get())
        assertEquals(2, selection("old\$sel").get())
        Config.save()

        // A current file: values load in range, including for settings made after Config.load().
        Files.writeString(file, """{"configVersion": 2, "new${'$'}room": 0.5, "new${'$'}icon": 70, "new${'$'}sel": 1}""")
        Config.load()
        assertEquals(0.5, slider("new\$room").get())
        assertEquals(70, intSlider("new\$icon").get())
        assertEquals(1, selection("new\$sel").get())
    }
}
