// Copied from Devonian (GPL-3.0), github.com/Synnerz/devonian, and trimmed to what the map and routes need
// (players and classes, floor, run start, boss entry). Score tracking and secret events were left out.
package com.github.blazepack.dungeonroutes.dungeon

import com.github.blazepack.dungeonroutes.util.AreaEvent
import com.github.blazepack.dungeonroutes.util.BasicState
import com.github.blazepack.dungeonroutes.util.ChatEvent
import com.github.blazepack.dungeonroutes.util.EventBus
import com.github.blazepack.dungeonroutes.util.Location
import com.github.blazepack.dungeonroutes.util.Scheduler
import com.github.blazepack.dungeonroutes.util.ScoreboardEvent
import com.github.blazepack.dungeonroutes.util.StringUtils
import com.github.blazepack.dungeonroutes.util.TabUpdateEvent
import com.github.blazepack.dungeonroutes.util.TickEvent
import com.github.blazepack.dungeonroutes.util.WorldChangeEvent
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.PlayerInfo
import java.util.concurrent.ConcurrentHashMap

object Dungeons {
    private val playerInfoRegex = "^\\[\\d+] (?:\\[YOUTUBE] )?(\\w+)(?:.+?)? \\((\\w+) ?([0IVXLCDM]+)?\\)$".toRegex()
    private val dungeonFloorRegex = "^ * . The Catacombs \\((\\w+)\\)$".toRegex()
    private val bossMessageRegex = "^\\[BOSS] (.+?): (.+?)$".toRegex()
    private val disconnectRegex = "^ ☠ (\\w+) disconnected and became a ghost\\.$".toRegex()
    private val reconnectRegex = "^ ☠ (\\w+) reconnected\\.$".toRegex()
    private val puzzlesCountRegex = "^Puzzles: \\((\\d+)\\)$".toRegex()

    private var wasInDungeons = false

    private val minecraft get() = Minecraft.getInstance()

    private fun newSelf(): DungeonPlayer {
        val prof = minecraft.gameProfile
        return DungeonPlayer(prof.name, PlayerInfo(prof, false), DungeonClass.Unknown, 0, false)
    }

    var selfPlayer = newSelf()
    private var scannedSelf = false
    val players = linkedMapOf(selfPlayer.name to selfPlayer)
    val playerClasses = ConcurrentHashMap(mapOf(selfPlayer.name to selfPlayer.role))
    val selfClass = BasicState(selfPlayer.role)
    val currentRoom = BasicState<DungeonRoom?>(null)
    private var needReset = true
    private var worldId = 0

    var floor = FloorType.None
    val floorState = BasicState(FloorType.None)

    val totalPuzzles = BasicState(0)
    val totalRoomSecrets = BasicState(0)

    val inBoss = BasicState(false)
    val bloodCleared = BasicState(false)
    val started = BasicState(false)
    val inBloodRush = BasicState(false)
    val foundRoomsAdded = mutableSetOf<Int>()

    fun initialize() {
        DungeonScanner.init()
        DungeonMapScanner

        EventBus.on<TabUpdateEvent> { event ->
            event.matches(puzzlesCountRegex)?.let {
                totalPuzzles.value = it[0].toInt()
                return@on
            }

            val match = event.matches(playerInfoRegex) ?: return@on
            val (name, role) = match

            val id = worldId
            Scheduler.scheduleTask {
                if (id != worldId) return@scheduleTask
                val player = players.getOrPut(name) {
                    playerClasses[name] = DungeonClass.Unknown
                    DungeonPlayer(name, minecraft.connection?.getPlayerInfo(name), DungeonClass.Unknown, 0, false)
                }
                // nick
                if (players.size > 1 && !scannedSelf) {
                    players.remove(selfPlayer.name)
                    playerClasses.remove(selfPlayer.name)
                    player.profileInfo = selfPlayer.profileInfo
                    selfPlayer = player
                }
                scannedSelf = true

                if (role == "DEAD") player.isDead = true
                else {
                    player.isDead = false
                    player.isDisconnected = false
                    val c = DungeonClass.from(role)
                    player.role = c
                    playerClasses[name] = c
                    if (players.firstEntry().key == player.name) selfClass.value = c

                    val level = match.getOrNull(2)
                    if (!level.isNullOrEmpty()) player.classLevel = StringUtils.parseRoman(level)
                }
            }
        }.setEnabled(Location.stateInArea("catacombs"))

        EventBus.on<TickEvent> {
            val mc = minecraft
            selfPlayer.tick()

            mc.level?.players()?.forEach {
                val ping = mc.connection?.getPlayerInfo(it.uuid)?.latency ?: return@forEach
                if (ping == -1) return@forEach

                val player = players[it.name.string] ?: return@forEach
                player.entity = it
            }
        }.setEnabled(Location.stateInArea("catacombs"))

        EventBus.on<AreaEvent> { event ->
            val area = event.area
            if (area == "kuudra") wasInDungeons = false
            if (area == null || area != "catacombs") {
                if (!needReset) return@on
                DungeonScanner.reset()
                DungeonMapScanner.reset()
                reset()
                needReset = false
            } else {
                needReset = true
                wasInDungeons = true
            }
        }

        EventBus.on<WorldChangeEvent> {
            DungeonScanner.reset()
            DungeonMapScanner.reset()
            reset()
            needReset = false
        }

        EventBus.on<ScoreboardEvent> { event ->
            event.matches(dungeonFloorRegex)?.let {
                floor = FloorType.from(it[0])
                floorState.value = floor
            }
        }

        EventBus.on<ChatEvent> { event ->
            if (event.message == "[NPC] Mort: Here, I found this map when I first entered the dungeon.") {
                started.value = true
                wasInDungeons = false
                return@on
            }

            event.matches(disconnectRegex)?.let {
                if (it[0] == minecraft.gameProfile.name) wasInDungeons = true
                else players.remove(it[0])?.let { p ->
                    players[it[0]] = p
                    p.isDisconnected = true
                }
                return@on
            }

            val (name, message) = event.matches(bossMessageRegex) ?: return@on
            val boss = DungeonBoss.from(name) ?: return@on
            if (boss == DungeonBoss.Scarf && floor.floorNum != 2) return@on

            if (boss != DungeonBoss.Watcher) {
                inBoss.value = true
                bloodCleared.value = true
            } else if (message == "You have proven yourself. You may pass.") bloodCleared.value = true
        }.setEnabled(Location.stateInArea("catacombs"))

        EventBus.on<ChatEvent> { event ->
            val (name) = event.matches(reconnectRegex) ?: return@on
            if (name != minecraft.gameProfile.name) return@on

            // kuudra uses the same message
            if (!wasInDungeons) return@on

            started.value = true
            needReset = true
            Location.changeArea("catacombs")
        }
    }

    private fun reset() {
        selfPlayer = newSelf()
        scannedSelf = false
        players.clear()
        players[selfPlayer.name] = selfPlayer
        playerClasses.clear()
        playerClasses[selfPlayer.name] = selfPlayer.role
        selfClass.value = selfPlayer.role
        currentRoom.value = null
        worldId++

        floor = FloorType.None
        floorState.value = FloorType.None
        totalPuzzles.value = 0
        inBoss.value = false
        bloodCleared.value = false
        started.value = false
        totalRoomSecrets.value = 0
        inBloodRush.value = false
        foundRoomsAdded.clear()
    }

    enum class DungeonBoss(val displayName: String) {
        Watcher("The Watcher"),
        Bonzo("Bonzo"),
        Scarf("Scarf"),
        Professor("The Professor"),
        Thorn("Thorn"),
        Livid("Livid"),
        Sadan("Sadan"),
        Maxor("Maxor"),
        Storm("Storm"),
        Goldor("Goldor"),
        Necron("Necron"),
        WitherKing("Wither King");

        companion object {
            private val map = entries.associateBy { it.displayName }
            fun from(name: String) = map[name]
        }
    }
}
