package com.github.blazepack.dungeonroutes

import com.github.blazepack.dungeonroutes.boot.RoutesModule
import com.github.blazepack.dungeonroutes.config.Config
import com.github.blazepack.dungeonroutes.config.HudEditor
import com.github.blazepack.dungeonroutes.config.SettingsScreen
import com.github.blazepack.dungeonroutes.dungeon.DungeonClass
import com.github.blazepack.dungeonroutes.dungeon.Dungeons
import com.github.blazepack.dungeonroutes.features.Life
import com.github.blazepack.dungeonroutes.features.MapOverlayFeature
import com.github.blazepack.dungeonroutes.features.ModCheckFeature
import com.github.blazepack.dungeonroutes.features.PartyModCheck
import com.github.blazepack.dungeonroutes.features.RouteGuide
import com.github.blazepack.dungeonroutes.features.RouteGuideFeature
import com.github.blazepack.dungeonroutes.map.DungeonMap
import com.github.blazepack.dungeonroutes.map.DungeonMapRoomPrediction
import com.github.blazepack.dungeonroutes.util.ActionbarEvent
import com.github.blazepack.dungeonroutes.util.ChatEvent
import com.github.blazepack.dungeonroutes.util.ChatUtils
import com.github.blazepack.dungeonroutes.util.EventBus
import com.github.blazepack.dungeonroutes.util.Location
import com.github.blazepack.dungeonroutes.util.PacketReceivedEvent
import com.github.blazepack.dungeonroutes.util.Party
import com.github.blazepack.dungeonroutes.util.PartyChatEvent
import com.github.blazepack.dungeonroutes.util.RenderOverlayEvent
import com.github.blazepack.dungeonroutes.util.Scheduler
import com.github.blazepack.dungeonroutes.util.ScoreboardEvent
import com.github.blazepack.dungeonroutes.util.StringUtils.clearCodes
import com.github.blazepack.dungeonroutes.util.TabUpdateEvent
import com.github.blazepack.dungeonroutes.util.TickEvent
import com.github.blazepack.dungeonroutes.util.WorldChangeEvent
import com.github.blazepack.dungeonroutes.util.WorldUtils
import com.github.blazepack.dungeonroutes.util.post
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument
import net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket

/**
 * The swappable part of Dungeon Routes. The loader (`boot` package) creates one of these at startup and a
 * new one, from a newer jar, on `/dungeonroutes update`.
 */
class RoutesModuleImpl : RoutesModule {
    private var version = "?"
    private val mc get() = Minecraft.getInstance()

    override fun start(version: String) {
        this.version = version
        Config.load()

        WorldUtils.initialize()
        Location.initialize()
        Party.initialize()
        Dungeons.initialize()

        // Create every feature (and its settings) so they show up in the settings screen.
        DungeonClass.entries
        DungeonMap
        DungeonMapRoomPrediction
        RouteGuideFeature
        MapOverlayFeature
        ModCheckFeature
        Config.features.forEach { it.init() }

        Life.active = true
        RouteGuide.start()
    }

    override fun stop() {
        Life.active = false
        Scheduler.clear()
        Config.save()
    }

    override fun exportState(): Map<String, String> = buildMap {
        RouteGuide.partyRunTypeCode?.let { put("partyRunType", it) }
        if (PartyModCheck.verified.isNotEmpty()) put("verified", PartyModCheck.verified.joinToString(","))
    }

    override fun importState(state: Map<String, String>) {
        state["partyRunType"]?.let { RouteGuide.partyRunTypeCode = it }
        state["verified"]?.let { v -> PartyModCheck.verified.addAll(v.split(',').filter { it.isNotBlank() }) }
    }

    override fun onTick() {
        EventBus.tick()
        Scheduler.tick()
        TickEvent(mc, EventBus.ticks).post()
        Config.saveIfDirty()
    }

    override fun onRenderHud(ctx: GuiGraphicsExtractor) {
        if (mc.gui.hud.isHidden) return
        RenderOverlayEvent(ctx).post()
    }

    private fun wanted(p: Packet<*>) =
        p is ClientboundMapItemDataPacket || p is ClientboundLevelChunkWithLightPacket || p is ClientboundForgetLevelChunkPacket ||
            p is ClientboundPlayerInfoUpdatePacket || p is ClientboundSetPlayerTeamPacket || p is ClientboundSetActionBarTextPacket

    override fun onPacket(packet: Packet<*>) {
        val list = if (packet is ClientboundBundlePacket) packet.subPackets().filter(::wanted) else listOf(packet).filter(::wanted)
        if (list.isEmpty()) return
        // Queued twice so it runs on the client thread after the game has handled the packet.
        mc.execute { mc.execute { list.forEach(::dispatch) } }
    }

    private val teamRegex = "^team_(\\d+)$".toRegex()

    private fun dispatch(packet: Packet<*>) {
        if (!Life.active) return
        PacketReceivedEvent(packet).post()
        when (packet) {
            is ClientboundPlayerInfoUpdatePacket -> {
                if (!packet.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME)) return
                packet.entries().forEach {
                    val name = it.displayName ?: return@forEach
                    TabUpdateEvent(name.string.clearCodes(), name).post()
                }
            }
            is ClientboundSetPlayerTeamPacket -> {
                val team = packet.parameters.orElse(null) ?: return
                val prefix = team.playerPrefix.string
                if (prefix.isEmpty()) return
                if (!packet.name.matches(teamRegex)) return
                ScoreboardEvent("$prefix${team.playerSuffix.string.trim()}".clearCodes()).post()
            }
            is ClientboundSetActionBarTextPacket -> ActionbarEvent(packet.text.string.clearCodes(), packet.text).post()
        }
    }

    override fun onChat(message: Component, overlay: Boolean) {
        val str = message.string.clearCodes()
        if (overlay) {
            ActionbarEvent(str, message).post()
            return
        }
        (PartyChatEvent.from(str, message) ?: ChatEvent(str, message)).post()
    }

    override fun onWorldChange() {
        WorldChangeEvent().post()
    }

    private fun open(screen: () -> net.minecraft.client.gui.screens.Screen) {
        // The chat screen closes right after a command runs, so open ours a tick later.
        Scheduler.scheduleTask(1) { mc.setScreenAndShow(screen()) }
    }

    private val dispatcher = CommandDispatcher<FabricClientCommandSource>().apply {
        register(
            literal("dungeonroutes")
                .executes { open { SettingsScreen(null) }; 1 }
                .then(literal("settings").executes { open { SettingsScreen(null) }; 1 })
                .then(literal("gui").executes { open { HudEditor(null) }; 1 })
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
                .then(literal("dumpmap").executes { DungeonMap.dumpMap(); ChatUtils.sendMessage("&7Map dump goes to the log on the next redraw", true); 1 })
                .then(literal("version").executes { ChatUtils.sendMessage("&bDungeon Routes &fv$version", true); 1 })
                .then(literal("help").executes { help(); 1 })
        )
    }

    private fun help() {
        listOf(
            "&b&lDungeon Routes &7v$version",
            "&f/dungeonroutes &7open the settings",
            "&f/dungeonroutes gui &7move and resize the map and route HUD",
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
