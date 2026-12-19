package com.github.blazepack.dungeonroutes.config

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import com.mojang.blaze3d.platform.InputConstants

/** Drag HUD elements to move them, scroll over one to resize it, R over one to reset it. */
class HudEditor(private val parent: Screen?) : Screen(Component.literal("Dungeon Routes HUD")) {
    private var dragging: HudFeature? = null
    private var dragDX = 0.0
    private var dragDY = 0.0
    private var mouseX = 0.0
    private var mouseY = 0.0

    private val huds get() = Config.features.filterIsInstance<HudFeature>()

    override fun init() {
        isEditing = true
    }

    override fun removed() {
        isEditing = false
        Config.save()
    }

    override fun onClose() {
        if (parent != null) minecraft.setScreenAndShow(parent) else minecraft.gui.setScreen(null)
    }

    private fun hovered() = huds.lastOrNull { it.inBounds(mouseX, mouseY) }

    override fun extractRenderState(ctx: GuiGraphicsExtractor, mx: Int, my: Int, delta: Float) {
        mouseX = mx.toDouble()
        mouseY = my.toDouble()
        ctx.fill(0, 0, width, height, 0x60000000)
        val hov = dragging ?: hovered()
        huds.forEach { it.sampleDraw(ctx, mx, my, it === hov) }
        ctx.centeredText(font, "Drag to move · Scroll to resize · R to reset · Esc to go back", width / 2, height - 14, -1)
        hov?.let { ctx.centeredText(font, it.displayName + if (!it.isToggledOn()) " (off)" else "", width / 2, height - 26, 0xFFAAAAAA.toInt()) }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val h = huds.lastOrNull { it.inBounds(event.x(), event.y()) } ?: return super.mouseClicked(event, doubleClick)
        dragging = h
        dragDX = event.x() - h.x
        dragDY = event.y() - h.y
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        val h = dragging ?: return super.mouseDragged(event, dx, dy)
        h.moveTo(event.x() - dragDX, event.y() - dragDY)
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        dragging = null
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mx: Double, my: Double, h: Double, v: Double): Boolean {
        val hud = huds.lastOrNull { it.inBounds(mx, my) } ?: return false
        if (v != 0.0) hud.onMouseScroll(v)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (event.key() == InputConstants.KEY_R) {
            hovered()?.resetPosition()
            return true
        }
        return super.keyPressed(event)
    }

    override fun isPauseScreen() = false

    companion object {
        @Volatile
        var isEditing = false
    }
}
