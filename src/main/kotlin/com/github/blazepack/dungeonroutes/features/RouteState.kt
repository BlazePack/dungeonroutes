package com.github.blazepack.dungeonroutes.features

import com.github.blazepack.dungeonroutes.route.*
import com.github.blazepack.dungeonroutes.dungeon.ComponentPosition
import com.github.blazepack.dungeonroutes.dungeon.DungeonClass
import com.github.blazepack.dungeonroutes.dungeon.DungeonRoom
import com.github.blazepack.dungeonroutes.dungeon.DungeonScanner
import com.github.blazepack.dungeonroutes.dungeon.Dungeons
import com.github.blazepack.dungeonroutes.dungeon.mapEnums.CheckmarkTypes
import com.github.blazepack.dungeonroutes.dungeon.mapEnums.DoorTypes
import com.github.blazepack.dungeonroutes.dungeon.mapEnums.RoomTypes
import com.github.blazepack.dungeonroutes.util.WorldUtils

/**
 * Bridges the dungeon scanner (copied from Devonian) to the pure route planner and holds the current plan.
 *
 * Before the run starts the plan is recomputed about once a second (the map and party are still
 * filling in). Once Mort hands out the map and the whole layout has been scanned, the plan is locked
 * so nobody's route changes mid-run. `/dungeonroutes recalc` unlocks and recomputes it.
 */
object RouteState {
    @Volatile
    var plan: RoutePlan = RoutePlan.failed("Not in a dungeon")
        private set
    var locked = false
        private set

    /** Scanner room objects by planner id, for live progress (checkmarks). */
    @Volatile
    private var source: Map<Int, DungeonRoom> = emptyMap()

    /** Planner id of a scanned room: grid index of its top-left-most cell. Same on every client. */
    fun idOf(room: DungeonRoom): Int? {
        val cells = room.comps.map { (it.cx / 2) to (it.cz / 2) }
        if (cells.isEmpty()) return null
        val first = cells.minWith(compareBy<Pair<Int, Int>> { it.second }.thenBy { it.first })
        return first.second * 6 + first.first
    }

    private val lockListeners = mutableListOf<(RoutePlan) -> Unit>()
    fun onLock(cb: (RoutePlan) -> Unit) { lockListeners.add(cb) }

    fun reset() {
        plan = RoutePlan.failed("Waiting for the map scan")
        locked = false
        source = emptyMap()
    }

    fun unlock() { locked = false }

    fun update(settings: PlannerSettings) {
        // A new run (`started` resets on world change) unlocks the previous plan.
        if (locked && !Dungeons.started.value) locked = false
        if (locked) return
        val (rooms, adjacency, src) = snapshot()
        source = src
        plan = RoutePlanner.plan(rooms, adjacency, players(), settings)

        val scanDone = DungeonScanner.availablePos.isEmpty()
        if (plan.error == null && scanDone && Dungeons.started.value && bloodSource != BloodSource.GUESS) {
            locked = true
            lockListeners.forEach { it(plan) }
        }
    }

    // ---- progress ----

    fun isDone(step: RouteStep): Boolean {
        if (step.duty == Duty.BLOOD_RUSH && step.room.kind == RoomKind.BLOOD) return Dungeons.bloodCleared.value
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
        val idByRoom = HashMap<DungeonRoom, Int>()
        val rooms = ArrayList<RouteRoom>()
        val src = HashMap<Int, DungeonRoom>()

        for (room in slots.filterNotNull().distinct()) {
            val id = idOf(room) ?: continue
            val cells = room.comps.map { (it.cx / 2) to (it.cz / 2) }.distinct()
            val first = (id % 6) to (id / 6)
            val kind = kindOf(room.type)
            idByRoom[room] = id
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

        val adjacency: MutableMap<Int, MutableSet<Int>> = HashMap()
        fun link(a: Int, b: Int) {
            if (a == b) return
            adjacency.getOrPut(a) { mutableSetOf() }.add(b)
            adjacency.getOrPut(b) { mutableSetOf() }.add(a)
        }

        // Doors the scanner already knows about.
        for (door in DungeonScanner.doors.toList()) {
            if (door == null) continue
            val linked = door.comp.toComponent().getNeighboringRooms()
                .mapNotNull { slots.getOrNull(it.getRoomIdx()) }
                .mapNotNull { idByRoom[it] }
                .distinct()
            if (linked.size == 2) link(linked[0], linked[1])
        }

        // The world scan can miss wither/blood doors until they show up on the map item, which only
        // happens once someone gets near them. Check the gap between every pair of neighbouring rooms ourselves:
        // between two rooms the gap is empty air unless there is a door in it.
        for (gz in 0 until 6) for (gx in 0 until 6) {
            val a = slots.getOrNull(gz * 6 + gx) ?: continue
            val idA = idByRoom[a] ?: continue
            for ((dx, dz) in listOf(1 to 0, 0 to 1)) {
                val nx = gx + dx
                val nz = gz + dz
                if (nx > 5 || nz > 5) continue
                val b = slots.getOrNull(nz * 6 + nx) ?: continue
                if (a === b) continue
                val idB = idByRoom[b] ?: continue
                if (adjacency[idA]?.contains(idB) == true) continue
                val doorComp = ComponentPosition(gx * 2 + dx, gz * 2 + dz)
                val world = doorComp.toWorld()
                if (!WorldUtils.isChunkLoaded(world.x, world.z)) continue
                if (DungeonScanner.getHighestY(world.x, world.z) > 0) link(idA, idB)
            }
        }

        inferBlood(rooms, adjacency, slots, idByRoom)

        return Snapshot(rooms, adjacency, src)
    }

    /**
     * How the Blood room was found for the current plan. The scanner only names a room once it has read the
     * room's blocks, and Hypixel doesn't give the Blood room's insides away until its door opens, so its
     * name usually arrives late (when the map item turns it red). Until then we work it out ourselves.
     */
    enum class BloodSource { SCANNED, BLOOD_DOOR, GUESS }

    @Volatile
    var bloodSource: BloodSource? = null
        private set

    private fun inferBlood(
        rooms: MutableList<RouteRoom>,
        adjacency: MutableMap<Int, MutableSet<Int>>,
        slots: List<DungeonRoom?>,
        idByRoom: Map<DungeonRoom, Int>,
    ) {
        bloodSource = null
        if (rooms.any { it.kind == RoomKind.BLOOD }) {
            bloodSource = BloodSource.SCANNED
            return
        }
        val byId = rooms.associateBy { it.id }
        val entranceId = rooms.firstOrNull { it.kind == RoomKind.ENTRANCE }?.id

        fun markBlood(id: Int, src: BloodSource) {
            val i = rooms.indexOfFirst { it.id == id }
            if (i < 0) return
            rooms[i] = rooms[i].copy(name = "Blood", kind = RoomKind.BLOOD)
            bloodSource = src
        }

        // 1) The blood door (red terracotta) is in the world from the start, and the scanner reads its type as
        //    soon as its chunk is in range. Blood is the room behind it: the one that isn't on our side.
        for (door in DungeonScanner.doors.toList()) {
            if (door == null) continue
            if (door.type != DoorTypes.BLOOD && !door.wasBlood) continue
            val cells = door.comp.toComponent().getNeighboringRooms().filter { it.x in 0..10 && it.z in 0..10 }
            if (cells.size != 2) continue
            val ids = cells.map { c ->
                val room = slots.getOrNull(c.getRoomIdx())
                val id = room?.let { idByRoom[it] }
                if (id != null) id else {
                    // Nothing scanned there yet: add a placeholder 1x1 room so the planner can route to it.
                    val gx = c.x / 2
                    val gz = c.z / 2
                    val nid = gz * 6 + gx
                    if (byId[nid] == null && rooms.none { it.id == nid })
                        rooms.add(RouteRoom(nid, "Blood", RoomKind.UNKNOWN, 1, 0, gx, gz))
                    nid
                }
            }
            val (a, b) = ids
            adjacency.getOrPut(a) { mutableSetOf() }.add(b)
            adjacency.getOrPut(b) { mutableSetOf() }.add(a)
            fun score(id: Int): Int {
                val r = rooms.first { it.id == id }
                var s = 0
                if (r.kind == RoomKind.ENTRANCE) s -= 100
                if (r.kind == RoomKind.UNKNOWN) s += 10 // not identified yet: Blood is never identified early
                if (r.size == 1) s += 5
                s -= (adjacency[id]?.size ?: 0) // Blood has only the one door
                return s
            }
            markBlood(if (score(a) >= score(b)) a else b, BloodSource.BLOOD_DOOR)
            return
        }

        // 2) No blood door seen yet: Blood is a 1x1 dead end that hasn't been identified. Take the one furthest
        //    from the Entrance (the usual layout). The plan isn't locked while this is only a guess.
        if (entranceId == null) return
        val dist = HashMap<Int, Int>()
        val queue = ArrayDeque<Int>()
        dist[entranceId] = 0
        queue.add(entranceId)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (n in adjacency[cur] ?: emptySet()) {
                if (n in dist) continue
                dist[n] = dist[cur]!! + 1
                queue.add(n)
            }
        }
        val guess = rooms
            .filter { it.kind == RoomKind.UNKNOWN && it.size == 1 && (adjacency[it.id]?.size ?: 0) == 1 && it.id in dist }
            .maxByOrNull { dist[it.id]!! }
            ?: return
        markBlood(guess.id, BloodSource.GUESS)
    }
}
