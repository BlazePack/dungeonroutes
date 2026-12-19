package com.github.blazepack.dungeonroutes.features

import com.github.synnerz.devonian.api.dungeon.DungeonScanner
import com.github.synnerz.devonian.api.events.ClientThreadServerTickEvent
import com.github.synnerz.devonian.api.events.WorldChangeEvent
import com.github.blazepack.dungeonroutes.boot.MapOverlayFeature
import com.github.blazepack.dungeonroutes.boot.RouteGuideFeature
import com.github.synnerz.devonian.features.dungeons.map.DungeonMap
import com.github.synnerz.devonian.features.dungeons.map.DungeonMapRenderData
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.ceil
import kotlin.math.max

/**
 * Paints the route split onto Devonian's own dungeon map: each room is tinted with the colour of the class
 * that clears it and labelled with that class (and your step number on your own rooms).
 *
 * Called (through the loader) from a mixin at the end of Devonian's map renderer, using the same layout maths it uses, so the
 * tints line up with the map at any size, padding or room-size setting.
 */
object MapOverlay {
    private val F: MapOverlayFeature get() = MapOverlayFeature

    private val RUSH = Color(255, 70, 70)

    fun onEvent(event: Any) {
        // The route HUD normally drives planning; if it's turned off, keep the plan going from here.
        when (event) {
            is ClientThreadServerTickEvent -> if (!RouteGuideFeature.isEnabled()) RouteGuide.tickPlan()
            is WorldChangeEvent -> if (!RouteGuideFeature.isEnabled()) RouteState.reset()
        }
    }

    /** Ask Devonian to repaint its map, e.g. after the plan changed. */
    fun refresh() {
        try {
            DungeonMap.redrawMap(DungeonScanner.rooms.toList(), DungeonScanner.doors.toList())
        } catch (_: Throwable) {
        }
    }

    fun paint(img: BufferedImage?, param: DungeonMapRenderData) {
        if (img == null || !F.isEnabled()) return
        val plan = RouteState.plan
        if (plan.error != null) return
        val o = param.options

        val maxDim = max(o.dungeonWidth, o.dungeonHeight)
        if (maxDim <= 0) return
        val total = maxDim + o.padding * 2
        val fw = img.width / total
        val fh = img.height / total
        val ox = ((maxDim - o.dungeonWidth) / 2.0 + o.padding) * fw
        val oy = ((maxDim - o.dungeonHeight) / 2.0 + o.padding) * fh
        val off = (1.0 - o.roomWidth) * 0.5
        val cw = ceil(fw * o.roomWidth).toInt() + 1
        val ch = ceil(fh * o.roomWidth).toInt() + 1
        val gap = ceil(fw * off * 2.0).toInt() + 1

        fun cellX(x: Int) = (fw * (x + off) + ox).toInt()
        fun cellY(z: Int) = (fh * (z + off) + oy).toInt()

        val style = F.SETTING_STYLE.get()
        val tint = style == 0 || style == 1
        val label = style == 0 || style == 2
        val me = plan.routeFor(RouteState.selfName())
        val myOrder = me?.clearRooms?.mapIndexed { i, r -> r.id to i + 1 }?.toMap() ?: emptyMap()
        val rushIds = plan.bloodPath.map { it.id }.toSet()
        val bloodRusher = plan.routes.firstOrNull { it.isRusher && it.clearRooms.isEmpty() } ?: plan.routes.firstOrNull { it.isRusher }

        val g = img.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val fontPx = max(7, (fh * o.roomWidth * 0.22).toInt())
            g.font = Font(Font.SANS_SERIF, Font.BOLD, fontPx)
            val fm = g.fontMetrics

            val seen = HashSet<Any>()
            for (data in param.rooms) {
                val room = data?.room ?: continue
                if (!seen.add(room)) continue
                if (!room.explored && !o.renderUnknownRooms && !F.SETTING_HIDDEN.get()) continue
                val id = RouteState.idOf(room) ?: continue
                val owner = plan.ownerOf(id)
                val isBlood = plan.bloodPath.lastOrNull()?.id == id
                val who = owner ?: (if (isBlood) bloodRusher else null) ?: continue
                val mine = who.player.name == me?.player?.name
                if (F.SETTING_ONLY_MINE.get() && !mine) continue
                val done = RouteState.isRoomDone(id)
                val cells = room.comps.map { (it.cx / 2) to (it.cz / 2) }.distinct()
                val cellSet = cells.toSet()
                val base = RouteState.classOf(who.player.role).color

                if (tint && !done && !isBlood) {
                    val a = if (mine) minOf(255, F.SETTING_TINT.get() + 40) else F.SETTING_TINT.get()
                    g.color = Color(base.red, base.green, base.blue, a)
                    for ((x, z) in cells) {
                        g.fillRect(cellX(x), cellY(z), cw, ch)
                        if ((x + 1 to z) in cellSet) g.fillRect(cellX(x) + cw - 1, cellY(z), gap, ch)
                        if ((x to z + 1) in cellSet) g.fillRect(cellX(x), cellY(z) + ch - 1, cw, gap)
                    }
                }

                // Blood rush path: thin red frame so rushers can see the way to Blood.
                if (id in rushIds && !done) {
                    g.color = RUSH
                    g.stroke = BasicStroke(max(1f, fw.toFloat() * 0.03f))
                    for ((x, z) in cells) g.drawRect(cellX(x) + 1, cellY(z) + 1, cw - 3, ch - 3)
                }

                if (label && !done) {
                    val n = myOrder[id]
                    val text = when {
                        isBlood -> "${who.player.role.short} (blood)"
                        mine && n != null && F.SETTING_NUMBERS.get() -> "${who.player.role.short} $n"
                        else -> who.player.role.short
                    }
                    // bottom of the room's lowest-left cell, under Devonian's name / secret count
                    val (lx, lz) = cells.maxWith(compareBy<Pair<Int, Int>> { it.second }.thenByDescending { it.first })
                    val tx = cellX(lx) + (cw - fm.stringWidth(text)) / 2
                    val ty = cellY(lz) + ch - fm.descent - 2
                    g.color = Color(0, 0, 0, 200)
                    for ((dx, dy) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) g.drawString(text, tx + dx, ty + dy)
                    g.color = if (tint) Color.WHITE else base.brighter()
                    g.drawString(text, tx, ty)
                }
            }
        } finally {
            g.dispose()
        }
    }
}
