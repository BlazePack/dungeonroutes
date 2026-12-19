// Copied from Devonian (GPL-3.0), github.com/Synnerz/devonian
package com.github.blazepack.dungeonroutes.render.text

import net.minecraft.client.gui.GuiGraphicsExtractor

abstract class IStylizedTextHudRenderer(val name: String) {
    lateinit var parent: StylizedTextHud
    open fun onFontUpdate(fontSize: Float) {}
    open fun onUpdate() {}
    abstract fun onUpdateLine(str: String, params: StylizedTextHud.TextRenderParams): StylizedTextHud.LineData
    open fun updateCleanup(metrics: StylizedTextHud.TextRenderMetrics) {}
    open fun onUpdateImage(params: StylizedTextHud.TextRenderParams) {}
    abstract fun getRenderMetrics(): StylizedTextHud.TextRenderMetrics
    abstract fun getRenderedLines(): Int
    abstract fun renderText(ctx: GuiGraphicsExtractor)
    abstract fun renderLine(ctx: GuiGraphicsExtractor, id: Int, pos: Int, color: Int)
    open fun dispose() {}
    open fun invalidate() {}
}