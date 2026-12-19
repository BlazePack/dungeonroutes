package com.github.blazepack.dungeonroutes.features

import com.github.blazepack.dungeonroutes.route.Duty
import com.github.blazepack.dungeonroutes.route.RoomKind
import com.github.blazepack.dungeonroutes.route.RouteRoom
import com.github.synnerz.devonian.api.dungeon.Dungeons
import com.github.synnerz.devonian.api.dungeon.FloorType
import com.github.synnerz.devonian.api.events.RenderOverlayEvent
import com.github.synnerz.devonian.config.Categories
import com.github.synnerz.devonian.hud.HudFeature
import com.github.synnerz.devonian.utils.BoundingBox
import com.github.synnerz.devonian.utils.render.Render2D
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.awt.Color

/**
 * Small map that colours every room by the class that owns it and numbers your own rooms in order.
 * The blood rush path is outlined in red.
 */
object RouteMap : HudFeature(
    "dungeonRouteMap",
    "Mini map of the route split: rooms are coloured by the class that clears them and your rooms are numbered in order.",
    Categories.DUNGEONS,
    "catacombs",
    subcategory = "HUD",
    displayName = "Class Route Map",
    cheeto = true,
    searchTags = setOf("route", "map", "split"),
) {
    private val SETTING_ONLY_MINE = addSwitch(
        "onlyMine",
        false,
        "Grey out rooms that are not yours.",
        "Only Highlight My Rooms",
    )
    private val SETTING_HIDE_DONE = addSwitch(
        "dimDone",
        true,
        "Darken rooms once they are cleared.",
        "Dim Cleared Rooms",
    )

    private const val SIZE = 100.0
    private val BG = Color(0, 0, 0, 140)
    private val ENTRANCE = Color(20, 160, 20)
    private val BLOOD = Color(200, 20, 20)
    private val UNOWNED = Color(90, 90, 90)
    private val DONE = Color(45, 45, 45)
    private val RUSH = Color(255, 60, 60)

    override fun getBounds(): BoundingBox = BoundingBox(x, y, SIZE * scale, SIZE * scale)

    private fun withAlpha(c: Color, a: Int) = Color(c.red, c.green, c.blue, a)

    override fun drawImpl(ctx: GuiGraphicsExtractor) {
        val plan = RouteState.plan
        val w = (SIZE * scale).toFloat()
        Render2D.drawRect(ctx, x.toFloat(), y.toFloat(), w, w, BG)
        if (plan.error != null) {
            Render2D.drawString(ctx, "&7${plan.error}", x.toFloat() + 3f, y.toFloat() + 3f, 0.6f * scale)
            return
        }

        val floor = Dungeons.floor.takeIf { it != FloorType.None }
        val dim = (floor?.maxDim ?: 6).coerceAtLeast(1)
        val cell = w / dim
        val pad = cell * 0.08f
        val me = plan.routeFor(RouteState.selfName())
        val myOrder = me?.steps?.filter { it.duty == Duty.CLEAR }?.mapIndexed { i, s -> s.room.id to i + 1 }?.toMap() ?: emptyMap()
        val rushIds = plan.bloodPath.map { it.id }.toSet()

        val allRooms: List<RouteRoom> = (plan.routes.flatMap { r -> r.steps.map { it.room } } + plan.bloodPath + plan.unassigned)
            .distinctBy { it.id }
        val entranceAndBlood = plan.bloodPath.lastOrNull()

        fun colorFor(room: RouteRoom): Color {
            if (room.kind == RoomKind.ENTRANCE) return ENTRANCE
            if (room.kind == RoomKind.BLOOD) return BLOOD
            if (SETTING_HIDE_DONE.get() && RouteState.isRoomDone(room.id)) return DONE
            val owner = plan.ownerOf(room.id) ?: return UNOWNED
            val base = RouteState.classOf(owner.player.role).color
            val mine = owner.player.name == me?.player?.name
            return when {
                mine -> withAlpha(base, 255)
                SETTING_ONLY_MINE.get() -> UNOWNED
                else -> withAlpha(base, 110)
            }
        }

        fun drawRoom(room: RouteRoom, color: Color) {
            val cells = room.cells.toSet()
            for ((cx, cz) in cells) {
                val px = x.toFloat() + cx * cell
                val pz = y.toFloat() + cz * cell
                Render2D.drawRect(ctx, px + pad, pz + pad, cell - pad * 2, cell - pad * 2, color)
                // join to neighbouring cells of the same room
                if ((cx + 1 to cz) in cells) Render2D.drawRect(ctx, px + cell - pad, pz + pad, pad * 2, cell - pad * 2, color)
                if ((cx to cz + 1) in cells) Render2D.drawRect(ctx, px + pad, pz + cell - pad, cell - pad * 2, pad * 2, color)
            }
            if (room.id in rushIds) {
                for ((cx, cz) in cells) {
                    Render2D.drawWireRect(ctx, x.toFloat() + cx * cell + pad, y.toFloat() + cz * cell + pad, cell - pad * 2, cell - pad * 2, RUSH, maxOf(1f, pad * 0.6f))
                }
            }
        }

        // the entrance is not part of any route, so draw it from the first rush step's neighbour if we know it
        allRooms.forEach { drawRoom(it, colorFor(it)) }
        if (entranceAndBlood == null) return

        val textScale = (cell / 22f).coerceIn(0.4f, 1.5f)
        myOrder.forEach { (id, n) ->
            val room = allRooms.find { it.id == id } ?: return@forEach
            val (cx, cz) = room.cells.minWith(compareBy<Pair<Int, Int>> { it.second }.thenBy { it.first })
            val label = if (RouteState.isRoomDone(id)) "&a✔" else "&f$n"
            val tw = minecraft.font.width(label.replace(Regex("&."), "")) * textScale
            Render2D.drawString(
                ctx, label,
                x.toFloat() + cx * cell + (cell - tw) / 2f,
                y.toFloat() + cz * cell + (cell - 8f * textScale) / 2f,
                textScale,
            )
        }
    }

    override fun sampleDraw(ctx: GuiGraphicsExtractor, mx: Int, my: Int, selected: Boolean) {
        val w = (SIZE * scale).toFloat()
        Render2D.drawRect(ctx, x.toFloat(), y.toFloat(), w, w, BG)
        Render2D.drawString(ctx, "&bClass Route Map", x.toFloat() + 4f, y.toFloat() + 4f, scale)
        super.sampleDraw(ctx, mx, my, selected)
    }

    override fun initialize() {
        on<RenderOverlayEvent> { draw(it.ctx) }
    }
}
