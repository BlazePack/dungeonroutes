package com.github.blazepack.dungeonroutes.util

import com.github.blazepack.dungeonroutes.util.StringUtils.replaceCodes
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

object ChatUtils {
    const val prefix = "&8&l[&b&lRoutes&8&l]&r"

    fun sendMessage(message: Component) {
        Minecraft.getInstance().execute {
            Minecraft.getInstance().player?.sendSystemMessage(message)
        }
    }

    @JvmOverloads
    fun sendMessage(message: String, withPrefix: Boolean = false) {
        val toAdd = if (withPrefix) "$prefix " else ""
        sendMessage(Component.literal("$toAdd$message".replaceCodes()))
    }

    /** Sends a command to the server, without the leading slash. */
    fun command(command: String) {
        Minecraft.getInstance().execute {
            Minecraft.getInstance().connection?.sendCommand(command)
        }
    }
}
