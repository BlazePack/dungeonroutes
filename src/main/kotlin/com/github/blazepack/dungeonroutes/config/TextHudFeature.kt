package com.github.blazepack.dungeonroutes.config

import com.github.blazepack.dungeonroutes.render.text.StylizedTextHud
import com.github.blazepack.dungeonroutes.util.BoundingBox
import net.minecraft.client.gui.GuiGraphicsExtractor

/** A HUD element that shows lines of text (with & colour codes). */
abstract class TextHudFeature(
    configName: String,
    description: String,
    category: String,
    area: String? = null,
    displayName: String,
    subcategory: String = "General",
    defaultEnabled: Boolean = true,
    defaultX: Double = 10.0,
    defaultY: Double = 10.0,
) : HudFeature(configName, description, category, area, displayName, subcategory, defaultEnabled, defaultX, defaultY) {
    private val hud = StylizedTextHud(configName).also {
        it.backdrop = StylizedTextHud.Backdrop.Full
        it.shadow = StylizedTextHud.Shadow.Drop
    }

    abstract fun getEditText(): List<String>

    fun setLines(lines: List<String>) {
        hud.setLines(lines)
    }

    private fun sync() {
        hud.x = x
        hud.y = y
        hud.scale = scale
    }

    override fun getBounds(): BoundingBox {
        sync()
        val b = hud.getBounds()
        return if (b.w < 1 || b.h < 1) BoundingBox(x, y, 100.0 * scale, 30.0 * scale) else b
    }

    override fun drawImpl(ctx: GuiGraphicsExtractor) {
        sync()
        hud.draw(ctx)
    }

    override fun sampleDraw(ctx: GuiGraphicsExtractor, mx: Int, my: Int, selected: Boolean) {
        sync()
        hud.storeLines()
        hud.setLines(getEditText())
        hud.draw(ctx)
        hud.resetLines()
        super.sampleDraw(ctx, mx, my, selected)
    }
}
