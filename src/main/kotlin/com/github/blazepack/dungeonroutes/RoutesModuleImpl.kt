package com.github.blazepack.dungeonroutes

import com.github.blazepack.dungeonroutes.boot.RoutesModule
import com.github.blazepack.dungeonroutes.boot.Sources
import com.github.blazepack.dungeonroutes.features.Life
import com.github.blazepack.dungeonroutes.features.MapOverlay
import com.github.blazepack.dungeonroutes.features.PartyModCheck
import com.github.blazepack.dungeonroutes.features.RouteGuide
import com.github.synnerz.devonian.api.ChatUtils
import com.github.synnerz.devonian.features.dungeons.map.DungeonMapRenderData
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import java.awt.image.BufferedImage

/**
 * The swappable part of Dungeon Routes. The loader (`boot` package) creates one of these at startup and a
 * new one, from a newer jar, on `/dungeonroutes update`.
 */
class RoutesModuleImpl : RoutesModule {
    private var version = "?"

    override fun start(version: String) {
        this.version = version
        Life.active = true
        RouteGuide.start()
    }

    override fun stop() {
        Life.active = false
    }

    override fun exportState(): Map<String, String> = buildMap {
        RouteGuide.partyRunTypeCode?.let { put("partyRunType", it) }
        if (PartyModCheck.verified.isNotEmpty()) put("verified", PartyModCheck.verified.joinToString(","))
    }

    override fun importState(state: Map<String, String>) {
        state["partyRunType"]?.let { RouteGuide.partyRunTypeCode = it }
        state["verified"]?.let { v -> PartyModCheck.verified.addAll(v.split(',').filter { it.isNotBlank() }) }
    }

    override fun onEvent(source: String, event: Any) {
        when (source) {
            Sources.GUIDE -> RouteGuide.onEvent(event)
            Sources.OVERLAY -> MapOverlay.onEvent(event)
            Sources.MOD_CHECK -> PartyModCheck.onEvent(event)
        }
    }

    override fun paintMap(img: BufferedImage?, param: DungeonMapRenderData) = MapOverlay.paint(img, param)

    override fun dvCommand(name: String, args: List<Any>): Int = when (name) {
        "routes" -> RouteGuide.command(words(args.getOrNull(0) as? String))
        "routescheck" -> PartyModCheck.checkParty()
        else -> 0
    }

    private fun words(s: String?) = s?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() } ?: emptyList()

    override fun hudEditText(): List<String> = RouteGuide.editText()

    private val dispatcher = CommandDispatcher<FabricClientCommandSource>().apply {
        register(
            literal("dungeonroutes")
                .executes { help(); 1 }
                .then(literal("show").executes { RouteGuide.command(listOf("show")) })
                .then(literal("recalc").executes { RouteGuide.command(listOf("recalc")) })
                .then(literal("announce").executes { RouteGuide.command(listOf("announce")) })
                .then(
                    literal("mode")
                        .executes { RouteGuide.command(listOf("mode")) }
                        .then(
                            argument("type", StringArgumentType.word())
                                .suggests { _, b -> listOf("auto", "m", "ma", "mah").filter { it.startsWith(b.remaining.lowercase()) }.forEach(b::suggest); b.buildFuture() }
                                .executes { RouteGuide.command(listOf("mode", StringArgumentType.getString(it, "type"))) }
                        )
                )
                .then(literal("check").executes { PartyModCheck.checkParty() })
                .then(literal("version").executes { ChatUtils.sendMessage("&bDungeon Routes &fv$version", true); 1 })
                .then(literal("help").executes { help(); 1 })
        )
    }

    private fun help() {
        listOf(
            "&b&lDungeon Routes &7v$version",
            "&f/dungeonroutes show &7print everyone's route",
            "&f/dungeonroutes recalc &7recompute the route",
            "&f/dungeonroutes announce &7post routes in party chat",
            "&f/dungeonroutes mode <auto|m|ma|mah> &7set the run type",
            "&f/dungeonroutes check &7check who in the party has the mod",
            "&f/dungeonroutes update &7download and apply the newest release",
            "&f/dungeonroutes update check &7only check for a newer release",
        ).forEach { ChatUtils.sendMessage(it) }
    }

    override fun commands(): CommandDispatcher<FabricClientCommandSource> = dispatcher
}
