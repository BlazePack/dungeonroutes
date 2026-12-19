// Copied from Devonian (GPL-3.0), github.com/Synnerz/devonian
package com.github.blazepack.dungeonroutes.render.text

import com.github.blazepack.dungeonroutes.render.BufferedImageRenderer
import com.github.blazepack.dungeonroutes.render.TextRendererImpl
import java.awt.image.BufferedImage

class TextRenderer(name: String) : BufferedImageRenderer<TextRenderer.RenderParams>(name) {
    override fun drawImage(img: BufferedImage, param: RenderParams): BufferedImage = TextRendererImpl.drawImage(img, param)

    class RenderParams(
        val renderParams: StylizedTextHud.TextRenderParams,
        val lines: List<StringParser.LayoutLineData>,
        width: Float,
        ascent: Float,
        descent: Float,
        fontSize: Float,
        val noAAHint: Boolean = false,
        val ids: List<Int> = List(lines.size) { it }
    ) : StylizedTextHud.TextRenderMetrics(
        width,
        ascent,
        descent,
        fontSize,
    )
}