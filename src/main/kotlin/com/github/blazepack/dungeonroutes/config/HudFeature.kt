package com.github.blazepack.dungeonroutes.config

import com.github.blazepack.dungeonroutes.util.BoundingBox
import com.github.blazepack.dungeonroutes.util.StringUtils.camelCaseToSentence
import com.google.gson.JsonObject
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.max
import kotlin.math.min

/** A feature that draws on the HUD at a position and scale you set in the HUD editor. */
abstract class HudFeature(
    configName: String,
    description: String,
    category: String = "General",
    area: String? = null,
    displayName: String = configName.camelCaseToSentence(),
    subcategory: String = "General",
    defaultEnabled: Boolean = true,
    private val defaultX: Double = 10.0,
    private val defaultY: Double = 10.0,
) : Feature(configName, description, category, area, displayName, subcategory, defaultEnabled) {
    val window get() = minecraft.window
    val MARGIN = 2.0
    var x = defaultX
    var y = defaultY
    var scale = 1f
    private var coerced = false

    init {
        @Suppress("LeakingThis")
        EditHudButton(this, category, subcategory, configSwitch)
        load()
    }

    private val hudKey get() = "hud\$$configName"

    fun load() {
        val o = Config.raw(hudKey)?.takeIf { it.isJsonObject }?.asJsonObject ?: return
        o.get("x")?.asDouble?.let { x = it }
        o.get("y")?.asDouble?.let { y = it }
        o.get("scale")?.asFloat?.let { scale = it }
    }

    fun save() {
        Config.putRaw(hudKey, JsonObject().apply {
            addProperty("x", x)
            addProperty("y", y)
            addProperty("scale", scale)
        })
    }

    abstract fun getBounds(): BoundingBox

    fun inBounds(mx: Double, my: Double): Boolean = getBounds().inBounds(mx, my)

    abstract fun drawImpl(ctx: GuiGraphicsExtractor)

    /** Draws if enabled. The HUD editor calls [sampleDraw] instead. */
    open fun draw(ctx: GuiGraphicsExtractor) {
        if (HudEditor.isEditing) return
        if (!coerced) {
            coerced = true
            x = coerceX(x)
            y = coerceY(y)
        }
        drawImpl(ctx)
    }

    /** What the HUD editor shows for this element. */
    open fun sampleDraw(ctx: GuiGraphicsExtractor, mx: Int, my: Int, selected: Boolean) {
        val b = getBounds()
        val x0 = b.x.toInt()
        val y0 = b.y.toInt()
        val x1 = (b.x + b.w).toInt()
        val y1 = (b.y + b.h).toInt()
        if (!isToggledOn()) ctx.fill(x0, y0, x1, y1, 0x50FF0000)
        val c = if (selected) -1 else 0xFF888888.toInt()
        ctx.fill(x0, y0, x1, y0 + 1, c)
        ctx.fill(x0, y1 - 1, x1, y1, c)
        ctx.fill(x0, y0, x0 + 1, y1, c)
        ctx.fill(x1 - 1, y0, x1, y1, c)
    }

    open fun onMouseScroll(dir: Double) {
        scale = (scale + (if (dir > 0) 0.02f else -0.02f)).coerceIn(0.1f, 10f)
        save()
    }

    open fun moveTo(nx: Double, ny: Double) {
        x = coerceX(nx)
        y = coerceY(ny)
        save()
    }

    fun resetPosition() {
        x = defaultX
        y = defaultY
        scale = 1f
        save()
    }

    open fun coerceX(v: Double): Double = max(MARGIN, min(window.guiScaledWidth - MARGIN, v))
    open fun coerceY(v: Double): Double = max(MARGIN, min(window.guiScaledHeight - MARGIN, v))
}
