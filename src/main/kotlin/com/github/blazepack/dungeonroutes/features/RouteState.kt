package com.github.blazepack.dungeonroutes.features

import com.github.blazepack.dungeonroutes.route.*
import com.github.synnerz.devonian.api.dungeon.DungeonClass
import com.github.synnerz.devonian.api.dungeon.DungeonRoom
import com.github.synnerz.devonian.api.dungeon.DungeonScanner
import com.github.synnerz.devonian.api.dungeon.Dungeons
import com.github.synnerz.devonian.api.dungeon.mapEnums.CheckmarkTypes
import com.github.synnerz.devonian.api.dungeon.mapEnums.RoomTypes

/**
 * Bridges Devonian's dungeon scanner to the pure route planner and holds the current plan.
 *
 * Before the run starts the plan is recomputed about once a second (the map and party are still
 * filling in). Once Mort hands out the map and the whole layout has been scanned, the plan is locked
 * so nobody's route changes mid-run. `/dv routes recalc` unlocks and recomputes it.
 */
object RouteState {
    var plan: RoutePlan = RoutePlan.failed("Not in a dungeon")
        private set
    var locked = false
        private set

    /** Devonian room objects by planner id, for live progress (checkmarks). */
    private var source: Map<Int, DungeonRoom> = emptyMap()

    private val lockListeners = mutableListOf<(RoutePlan) -> Unit>()
    fun onLock(cb: (RoutePlan) -> Unit) { lockListeners.add(cb) }

    fun reset() {
        plan = RoutePlan.failed("Waiting for the map scan")
        locked = false
        source = emptyMap()
    }

    fun unlock() { locked = false }

    fun update(settings: PlannerSettings) {
        // A new run (Devonian resets `started` on world change) unlocks the previous plan.
        if (locked && !Dungeons.started.value) locked = false
        if (locked) return
        val (rooms, adjacency, src) = snapshot()
        source = src
        plan = RoutePlanner.plan(rooms, adjacency, players(), settings)

        val scanDone = DungeonScanner.availablePos.isEmpty()
        if (plan.error == null && scanDone && Dungeons.started.value) {
            locked = true
            lockListeners.forEach { it(plan) }
        }
    }

    // ---- progress ----

    fun isDone(step: RouteStep): Boolean {
        val room = source[step.room.id] ?: return false
        return when (step.duty) {
            Duty.BLOOD_RUSH ->
                if (step.room.kind == RoomKind.BLOOD) Dungeons.bloodCleared.value
                else room.explored
            Duty.CLEAR -> room.checkmark == CheckmarkTypes.WHITE ||
                    room.checkmark == CheckmarkTypes.GREEN ||
                    (room.type == RoomTypes.PUZZLE && room.checkmark == CheckmarkTypes.FAILED)
        }
    }

    fun isRoomDone(roomId: Int): Boolean {
        val room = source[roomId] ?: return false
        return room.checkmark == CheckmarkTypes.WHITE || room.checkmark == CheckmarkTypes.GREEN
    }

    fun selfName(): String = Dungeons.selfPlayer.name

    // ---- conversion ----

    fun roleOf(c: DungeonClass): Role = when (c) {
        DungeonClass.Archer -> Role.ARCHER
        DungeonClass.Berserk -> Role.BERSERK
        DungeonClass.Mage -> Role.MAGE
        DungeonClass.Healer -> Role.HEALER
        DungeonClass.Tank -> Role.TANK
        DungeonClass.Unknown -> Role.UNKNOWN
    }

    fun classOf(r: Role): DungeonClass = when (r) {
        Role.ARCHER -> DungeonClass.Archer
        Role.BERSERK -> DungeonClass.Berserk
        Role.MAGE -> DungeonClass.Mage
        Role.HEALER -> DungeonClass.Healer
        Role.TANK -> DungeonClass.Tank
        Role.UNKNOWN -> DungeonClass.Unknown
    }

    private fun players(): List<RoutePlayer> =
        Dungeons.players.values.map { RoutePlayer(it.name, roleOf(it.role)) }

    private fun kindOf(t: RoomTypes): RoomKind = when (t) {
        RoomTypes.ENTRANCE -> RoomKind.ENTRANCE
        RoomTypes.BLOOD -> RoomKind.BLOOD
        RoomTypes.FAIRY -> RoomKind.FAIRY
        RoomTypes.PUZZLE -> RoomKind.PUZZLE
        RoomTypes.TRAP -> RoomKind.TRAP
        RoomTypes.YELLOW -> RoomKind.MINIBOSS
        RoomTypes.RARE -> RoomKind.RARE
        RoomTypes.NORMAL -> RoomKind.NORMAL
        RoomTypes.UNKNOWN -> RoomKind.UNKNOWN
    }

    private data class Snapshot(
        val rooms: List<RouteRoom>,
        val adjacency: Map<Int, Set<Int>>,
        val source: Map<Int, DungeonRoom>,
    )

    private fun snapshot(): Snapshot {
        val slots = DungeonScanner.rooms.toList()
        val idOf = HashMap<DungeonRoom, Int>()
        val rooms = ArrayList<RouteRoom>()
        val src = HashMap<Int, DungeonRoom>()

        for (room in slots.filterNotNull().distinct()) {
            if (room.comps.isEmpty()) continue
            val cells = room.comps.map { (it.cx / 2) to (it.cz / 2) }.distinct()
            val first = cells.minWith(compareBy<Pair<Int, Int>> { it.second }.thenBy { it.first })
            val id = first.second * 6 + first.first
            val kind = kindOf(room.type)
            idOf[room] = id
            src[id] = room
            rooms.add(
                RouteRoom(
                    id = id,
                    name = room.name ?: kind.name.lowercase().replaceFirstChar { it.uppercase() },
                    kind = kind,
                    size = cells.size,
                    secrets = room.totalSecrets,
                    gridX = first.first,
                    gridZ = first.second,
                    cells = cells,
                )
            )
        }

        val adjacency = HashMap<Int, MutableSet<Int>>()
        for (door in DungeonScanner.doors.toList()) {
            if (door == null) continue
            val linked = door.comp.toComponent().getNeighboringRooms()
                .mapNotNull { slots.getOrNull(it.getRoomIdx()) }
                .mapNotNull { idOf[it] }
                .distinct()
            if (linked.size != 2) continue
            val (a, b) = linked
            adjacency.getOrPut(a) { mutableSetOf() }.add(b)
            adjacency.getOrPut(b) { mutableSetOf() }.add(a)
        }

        return Snapshot(rooms, adjacency, src)
    }
}
