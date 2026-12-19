package com.github.blazepack.dungeonroutes.boot

import com.mojang.brigadier.CommandDispatcher
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet

/**
 * Everything the loader asks of the swappable part of the mod. Implemented by `RoutesModuleImpl`, which
 * must have a no-arg constructor. Changing this interface is a loader change (needs a restart).
 */
interface RoutesModule {
    /** Called once, before any other call, on the client thread. */
    fun start(version: String)

    /** Called once when this module is replaced. */
    fun stop()

    /** State handed to the next module on a live update. */
    fun exportState(): Map<String, String>

    fun importState(state: Map<String, String>)

    /** End of every client tick. */
    fun onTick()

    /** While the HUD is drawn (after the boss bar, before chat). */
    fun onRenderHud(ctx: GuiGraphicsExtractor)

    /** Every packet from the server, on the network thread, before the game handles it. Must be quick. */
    fun onPacket(packet: Packet<*>)

    /** A chat message ([overlay] = action bar) from the server. */
    fun onChat(message: Component, overlay: Boolean)

    /** The client joined a different world (including leaving to the menu). */
    fun onWorldChange()

    /**
     * The module's own `/dungeonroutes ...` commands, rooted at the literal `dungeonroutes`. The loader
     * forwards everything except `update` here, so the tree can change with each update.
     */
    fun commands(): CommandDispatcher<FabricClientCommandSource>
}
