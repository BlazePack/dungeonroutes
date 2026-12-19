package com.github.blazepack.dungeonroutes.config

import com.github.blazepack.dungeonroutes.util.StringUtils.replaceCodes
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * `/dungeonroutes settings`: every setting, by category. Drawn by hand (no vanilla widgets) so it doesn't
 * break when Minecraft renames its widget classes.
 */
class SettingsScreen(private val parent: Screen?) : Screen(Component.literal("Dungeon Routes")) {
    private sealed interface Row
    private data class Header(val text: String) : Row
    private data class Item(val s: Setting<*>, val isFeature: Boolean) : Row

    private var category = Config.categories.keys.firstOrNull() ?: ""
    private var rows = listOf<Row>()
    private var scroll = 0.0
    private var sliding: Setting<*>? = null
    private var editing: Setting<*>? = null
    private var editText = ""
    private var mx = 0
    private var my = 0

    private val sideW = 110
    private val rowH = 20
    private val top = 28
    private val listX get() = sideW + 12
    private val listW get() = min(width - listX - 10, 420)
    private val controlW = 130
    private val controlX get() = listX + listW - controlW

    override fun init() {
        buildRows()
    }

    override fun removed() {
        Config.save()
    }

    override fun onClose() {
        if (parent != null) minecraft.setScreenAndShow(parent) else minecraft.gui.setScreen(null)
    }

    override fun isPauseScreen() = false

    private fun buildRows() {
        val list = mutableListOf<Row>()
        // Group by subcategory (in the order they first appear); a feature's on/off switch goes first.
        Config.categories[category].orEmpty().groupBy { it.subcategory }.forEach { (sub, items) ->
            list.add(Header(sub))
            items.sortedBy { if (it.parent == null && it is Switch) 0 else 1 }.forEach { s ->
                list.add(Item(s, s.parent == null && s is Switch))
            }
        }
        rows = list
        scroll = 0.0
    }

    private fun contentH() = rows.size * rowH
    private fun maxScroll() = max(0, contentH() - (height - top - 30)).toDouble()

    private fun rowY(i: Int) = top + i * rowH - scroll.toInt()

    override fun extractRenderState(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        mx = mouseX
        my = mouseY
        ctx.fill(0, 0, width, height, 0xC0101010.toInt())
        ctx.text(font, "§b§lDungeon Routes §7settings", 10, 10, -1)

        // categories
        Config.categories.keys.forEachIndexed { i, c ->
            val y = top + i * 18
            val hover = mouseX in 6 until sideW && mouseY in y until y + 16
            ctx.fill(6, y, sideW, y + 16, if (c == category) 0xFF2B5D73.toInt() else if (hover) 0x40FFFFFF else 0x20FFFFFF)
            ctx.text(font, c, 12, y + 4, -1)
        }

        val bottom = height - 30
        ctx.enableScissor(listX, top, listX + listW, bottom)
        var hovered: Setting<*>? = null
        rows.forEachIndexed { i, row ->
            val y = rowY(i)
            if (y + rowH < top || y > bottom) return@forEachIndexed
            when (row) {
                is Header -> ctx.text(font, "§e${row.text}", listX, y + 8, -1)
                is Item -> {
                    val s = row.s
                    val hover = mouseX in listX until listX + listW && mouseY in y until y + rowH && mouseY in top until bottom
                    if (hover) hovered = s
                    ctx.fill(listX, y + 1, listX + listW, y + rowH - 1, if (hover) 0x30FFFFFF else 0x18FFFFFF)
                    val indent = if (row.isFeature) 4 else 12
                    val label = (if (row.isFeature) "§f§l" else "§f") + s.displayName
                    ctx.text(font, label.replaceCodes(), listX + indent, y + 6, -1)
                    drawControl(ctx, s, y)
                }
            }
        }
        ctx.disableScissor()

        // scroll bar
        val ms = maxScroll()
        if (ms > 0) {
            val trackH = bottom - top
            val barH = max(20, (trackH * trackH / contentH().toDouble()).toInt())
            val barY = top + ((trackH - barH) * (scroll / ms)).toInt()
            ctx.fill(listX + listW + 2, barY, listX + listW + 5, barY + barH, 0x80FFFFFF.toInt())
        }

        val tip = hovered?.description?.takeIf { it.isNotBlank() }
            ?: "Click to change · Right click a choice to go back · Esc to close"
        ctx.textWithWordWrap(font, Component.literal(tip.replaceCodes()), listX, bottom + 6, listW, 0xFFAAAAAA.toInt())
    }

    private fun drawControl(ctx: GuiGraphicsExtractor, s: Setting<*>, y: Int) {
        val x = controlX
        val cy = y + 3
        val h = rowH - 6
        fun box(text: String, color: Int = 0xFF333333.toInt()) {
            ctx.fill(x, cy, x + controlW, cy + h, color)
            ctx.centeredText(font, text, x + controlW / 2, cy + 3, -1)
        }
        when (s) {
            is Switch -> box(if (s.get()) "ON" else "OFF", if (s.get()) 0xFF2E7D32.toInt() else 0xFF7D2E2E.toInt())
            is DecimalSlider -> slider(ctx, (s.get() - s.min) / (s.max - s.min), "%.2f".format(s.get()), x, cy, h)
            is IntSlider -> slider(ctx, (s.get() - s.min).toDouble() / (s.max - s.min), s.get().toString(), x, cy, h)
            is Selection -> box("< ${s.getCurrent()} >")
            is ColorPicker -> {
                val text = if (editing === s) editText + "_" else "%08X".format(s.get())
                ctx.fill(x, cy, x + controlW, cy + h, 0xFF333333.toInt())
                ctx.fill(x + 2, cy + 2, x + h, cy + h - 2, 0xFF000000.toInt())
                ctx.fill(x + 3, cy + 3, x + h - 1, cy + h - 3, s.get())
                ctx.text(font, "#$text", x + h + 4, cy + 3, -1)
            }
            is TextInput -> box(if (editing === s) editText + "_" else s.get().ifEmpty { "(empty)" }.take(20))
            is Button -> box(s.buttonTitle, 0xFF35507A.toInt())
            is EditHudButton -> box("Move / Resize", 0xFF35507A.toInt())
            else -> {}
        }
    }

    private fun slider(ctx: GuiGraphicsExtractor, f: Double, text: String, x: Int, y: Int, h: Int) {
        ctx.fill(x, y, x + controlW, y + h, 0xFF333333.toInt())
        val fx = x + (f.coerceIn(0.0, 1.0) * (controlW - 4)).toInt()
        ctx.fill(x, y, fx + 2, y + h, 0xFF2B5D73.toInt())
        ctx.fill(fx, y, fx + 4, y + h, -1)
        ctx.centeredText(font, text, x + controlW / 2, y + 3, -1)
    }

    private fun settingAt(x: Double, y: Double): Setting<*>? {
        if (x < listX || x > listX + listW || y < top || y > height - 30) return null
        val i = ((y - top + scroll) / rowH).toInt()
        return (rows.getOrNull(i) as? Item)?.s
    }

    private fun setSlider(s: Setting<*>, x: Double) {
        val f = ((x - controlX - 2) / (controlW - 4)).coerceIn(0.0, 1.0)
        when (s) {
            is DecimalSlider -> s.set(((s.min + f * (s.max - s.min)) * 100).roundToInt() / 100.0)
            is IntSlider -> s.set((s.min + f * (s.max - s.min)).roundToInt())
            else -> {}
        }
    }

    private fun commitEdit() {
        val s = editing ?: return
        editing = null
        when (s) {
            is ColorPicker -> editText.trim().removePrefix("#").let { t ->
                val v = t.toLongOrNull(16) ?: return
                s.set((if (t.length <= 6) v or 0xFF000000 else v).toInt())
            }
            is TextInput -> s.set(editText)
            else -> {}
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val x = event.x()
        val y = event.y()
        commitEdit()
        if (x < sideW) {
            Config.categories.keys.forEachIndexed { i, c ->
                val cy = top + i * 18
                if (y >= cy && y < cy + 16) {
                    category = c
                    buildRows()
                    return true
                }
            }
            return true
        }
        val s = settingAt(x, y) ?: return super.mouseClicked(event, doubleClick)
        val onControl = x >= controlX && x <= controlX + controlW
        val right = event.button() == InputConstants.MOUSE_BUTTON_RIGHT
        when (s) {
            is Switch -> s.toggle()
            is DecimalSlider, is IntSlider -> if (onControl) {
                sliding = s
                setSlider(s, x)
            }
            is Selection -> s.set(Math.floorMod(s.get() + if (right) -1 else 1, s.options.size))
            is ColorPicker -> if (onControl) {
                editing = s
                editText = "%08X".format(s.get())
            }
            is TextInput -> if (onControl) {
                editing = s
                editText = s.get()
            }
            is Button -> if (onControl) s.onClick()
            is EditHudButton -> if (onControl) minecraft.setScreenAndShow(HudEditor(this))
            else -> {}
        }
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        val s = sliding ?: return super.mouseDragged(event, dx, dy)
        setSlider(s, event.x())
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        sliding = null
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, h: Double, v: Double): Boolean {
        scroll = (scroll - v * rowH * 2).coerceIn(0.0, maxScroll())
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (editing != null) {
            when (event.key()) {
                InputConstants.KEY_ESCAPE -> editing = null
                InputConstants.KEY_RETURN -> commitEdit()
                InputConstants.KEY_BACKSPACE -> editText = editText.dropLast(1)
            }
            return true
        }
        return super.keyPressed(event)
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (editing == null) return super.charTyped(event)
        if (event.isAllowedChatCharacter && editText.length < 64) editText += event.codepointAsString()
        return true
    }
}
