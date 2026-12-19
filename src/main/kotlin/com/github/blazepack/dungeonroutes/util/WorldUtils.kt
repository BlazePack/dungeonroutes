package com.github.blazepack.dungeonroutes.util

import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientChunkCache
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.floor

// Adapted from Devonian (GPL-3.0), github.com/Synnerz/devonian
object WorldUtils {
    val world: ClientLevel? get() = Minecraft.getInstance().level
    val chunkManager: ClientChunkCache? get() = world?.chunkSource

    private val knownChunks: MutableSet<Int> = Collections.newSetFromMap(ConcurrentHashMap())

    private fun zigzag(v: Int): Int = if (v >= 0) 2 * v else -2 * v - 1

    private fun szudzik(x: Int, z: Int): Int {
        val a = zigzag(x)
        val b = zigzag(z)
        return if (a >= b) a * a + a + b else b * b + a
    }

    fun initialize() {
        EventBus.on<PacketReceivedEvent> { event ->
            when (val packet = event.packet) {
                is ClientboundLevelChunkWithLightPacket -> knownChunks.add(szudzik(packet.x, packet.z))
                is ClientboundForgetLevelChunkPacket -> knownChunks.remove(szudzik(packet.pos.x, packet.pos.z))
            }
        }
        EventBus.on<WorldChangeEvent> { knownChunks.clear() }
    }

    fun isChunkLoaded(x: Double, z: Double): Boolean = isChunkLoaded(floor(x).toInt(), floor(z).toInt())

    fun isChunkLoaded(x: Int, z: Int): Boolean {
        val player = Minecraft.getInstance().player ?: return false
        val cx = x shr 4
        val cz = z shr 4
        val pcx = floor(player.x).toInt() shr 4
        val pcz = floor(player.z).toInt() shr 4
        return abs(cx - pcx) <= 7 && abs(cz - pcz) <= 7 &&
            knownChunks.contains(szudzik(cx, cz)) &&
            chunkManager?.getChunk(cx, cz, false)?.let { it.javaClass === LevelChunk::class.java } ?: false
    }

    fun getBlockState(x: Int, y: Int, z: Int): BlockState? = world?.getBlockState(BlockPos(x, y, z))

    fun getBlockId(block: Block): Int = BuiltInRegistries.BLOCK.getId(block)

    fun registryName(block: Block): String {
        val registry = BuiltInRegistries.BLOCK.getKey(block)
        return "${registry.namespace}:${registry.path}"
    }
}
