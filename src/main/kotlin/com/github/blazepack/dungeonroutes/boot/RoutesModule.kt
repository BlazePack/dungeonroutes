package com.github.blazepack.dungeonroutes.boot

import com.github.synnerz.devonian.features.dungeons.map.DungeonMapRenderData
import com.mojang.brigadier.CommandDispatcher
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import java.awt.image.BufferedImage

/**
 * Everything the loader asks of the swappable part of the mod. Implemented by `RoutesModuleImpl`, which
 * must have a no-arg constructor. Changing this interface is a loader change (needs a restart).
 */
interface RoutesModule {
    /** Called once, before any other call, on the client thread. */
    fun start(version: String)

    /** Called once when this module is replaced. Stop scheduled work; listeners in the loader just stop calling us. */
    fun stop()

    /** State handed to the next module on a live update. */
    fun exportState(): Map<String, String>

    fun importState(state: Map<String, String>)

    /** A Devonian event forwarded by one of the loader's features; [source] is one of [Sources]. */
    fun onEvent(source: String, event: Any)

    /** Paint on Devonian's dungeon map image (called from the map renderer mixin). */
    fun paintMap(img: BufferedImage?, param: DungeonMapRenderData)

    /** A `/dv <name>` subcommand registered by the loader. */
    fun dvCommand(name: String, args: List<Any>): Int

    /** Example lines for Devonian's HUD editor. */
    fun hudEditText(): List<String>

    /**
     * The module's own `/dungeonroutes ...` commands, rooted at the literal `dungeonroutes`. The loader
     * forwards everything except `update` here, so the tree can change with each update.
     */
    fun commands(): CommandDispatcher<FabricClientCommandSource>
}
