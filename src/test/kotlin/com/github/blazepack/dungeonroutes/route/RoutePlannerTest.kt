package com.github.blazepack.dungeonroutes.route

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoutePlannerTest {
    private val fullParty = listOf(
        RoutePlayer("Zed", Role.MAGE),
        RoutePlayer("amy", Role.ARCHER),
        RoutePlayer("Bob", Role.BERSERK),
        RoutePlayer("Cat", Role.HEALER),
        RoutePlayer("Dan", Role.TANK),
    )

    /** Builds a random spanning tree over a 6x6 grid, like a Catacombs floor 7 layout. */
    private fun randomMap(seed: Int): Pair<List<RouteRoom>, Map<Int, Set<Int>>> {
        val rnd = Random(seed)
        val ids = (0 until 36).toList()
        val adj = ids.associateWith { mutableSetOf<Int>() }
        val visited = mutableSetOf(0)
        val frontier = mutableListOf<Pair<Int, Int>>()
        fun push(id: Int) {
            val x = id % 6; val z = id / 6
            listOf(x - 1 to z, x + 1 to z, x to z - 1, x to z + 1)
                .filter { (a, b) -> a in 0..5 && b in 0..5 }
                .forEach { (a, b) -> frontier.add(id to b * 6 + a) }
        }
        push(0)
        while (visited.size < 36) {
            val (from, to) = frontier.removeAt(rnd.nextInt(frontier.size))
            if (to in visited) continue
            visited.add(to); adj[from]!!.add(to); adj[to]!!.add(from); push(to)
        }
        // blood = farthest leaf from entrance
        val dist = mutableMapOf(0 to 0); val q = ArrayDeque(listOf(0))
        while (q.isNotEmpty()) { val c = q.removeFirst(); adj[c]!!.forEach { if (it !in dist) { dist[it] = dist[c]!! + 1; q.add(it) } } }
        val bloodId = dist.maxBy { it.value }.key
        val puzzleIds = ids.filter { it != 0 && it != bloodId }.shuffled(rnd).take(4).toSet()
        val rooms = ids.map { id ->
            val kind = when {
                id == 0 -> RoomKind.ENTRANCE
                id == bloodId -> RoomKind.BLOOD
                id in puzzleIds -> RoomKind.PUZZLE
                else -> RoomKind.NORMAL
            }
            RouteRoom(id, "Room$id", kind, 1, rnd.nextInt(0, 6), id % 6, id / 6)
        }
        return rooms to adj
    }

    @Test
    fun everyRoomAssignedExactlyOnce() {
        repeat(200) { seed ->
            val (rooms, adj) = randomMap(seed)
            val plan = RoutePlanner.plan(rooms, adj, fullParty)
            assertNull(plan.error)
            val cleared = plan.routes.flatMap { it.clearRooms.map { r -> r.id } }
            assertEquals(cleared.size, cleared.toSet().size, "room cleared twice (seed $seed)")
            val expected = rooms.filter { it.kind != RoomKind.ENTRANCE && it.kind != RoomKind.BLOOD }.map { it.id }.toSet()
            assertEquals(expected, cleared.toSet(), "seed $seed")
            assertTrue(plan.unassigned.isEmpty())
        }
    }

    @Test
    fun mageAndArcherRushBloodByShortestPath() {
        val (rooms, adj) = randomMap(7)
        val plan = RoutePlanner.plan(rooms, adj, fullParty, PlannerSettings(runType = RunType.MAGE_ARCHER))
        val mage = plan.routeFor("Zed")!!
        val arch = plan.routeFor("amy")!!
        assertTrue(mage.isRusher && arch.isRusher)
        assertTrue(mage.clearRooms.isEmpty(), "mage should stay at blood by default")
        assertTrue(arch.clearRooms.isNotEmpty(), "second rusher helps clear afterwards")
        assertEquals(RoomKind.BLOOD, plan.bloodPath.last().kind)
        // consecutive rooms on the path must share a door
        var prev = 0
        plan.bloodPath.forEach { assertTrue(it.id in adj[prev]!!); prev = it.id }
        listOf("Bob", "Cat", "Dan").forEach { assertTrue(!plan.routeFor(it)!!.isRusher) }
    }

    @Test
    fun workloadIsReasonablyBalanced() {
        var worst = 0.0
        repeat(200) { seed ->
            val (rooms, adj) = randomMap(seed)
            val plan = RoutePlanner.plan(rooms, adj, fullParty)
            val loads = plan.routes.filter { it.clearRooms.isNotEmpty() }.map { it.load }
            worst = maxOf(worst, loads.max() / loads.min())
        }
        println("worst max/min load ratio over 200 maps: %.2f".format(worst))
        assertTrue(worst < 3.0, "imbalance too high: $worst")
    }

    @Test
    fun deterministicRegardlessOfPartyOrder() {
        val (rooms, adj) = randomMap(42)
        val a = RoutePlanner.plan(rooms, adj, fullParty)
        val b = RoutePlanner.plan(rooms.shuffled(Random(1)), adj, fullParty.reversed())
        assertEquals(a.code, b.code)
    }

    @Test
    fun routesStayCompact() {
        // Next room should be next door to something the player already walked through
        // (their own rooms, Entrance, or the blood path the rushers open). Count rooms further than one
        // extra room away as "long walks".
        var total = 0; var adjacent = 0; var longWalks = 0
        repeat(200) { seed ->
            val (rooms, adj) = randomMap(seed)
            val plan = RoutePlanner.plan(rooms, adj, fullParty)
            plan.routes.forEach { r ->
                val seen = mutableSetOf(0)
                seen.addAll(plan.bloodPath.map { it.id })
                r.clearRooms.forEach { room ->
                    total++
                    val n1 = adj[room.id]!!
                    if (n1.any { it in seen }) adjacent++
                    else if (n1.none { a -> adj[a]!!.any { it in seen } }) longWalks++
                    seen.add(room.id)
                }
            }
        }
        println("next-door rooms: $adjacent / $total, long walks: $longWalks")
        assertTrue(adjacent.toDouble() / total > 0.9)
        assertTrue(longWalks.toDouble() / total < 0.04)
    }

    @Test
    fun runTypesAndFloorDefaults() {
        assertEquals(RunType.MAGE_ARCHER_HEALER, RunType.defaultFor(7, true))
        assertEquals(RunType.MAGE_ARCHER, RunType.defaultFor(3, true))
        assertEquals(RunType.MAGE, RunType.defaultFor(7, false))
        assertEquals(RunType.MAGE, RunType.defaultFor(0, false))

        val (rooms, adj) = randomMap(11)
        val mah = RoutePlanner.plan(rooms, adj, fullParty, PlannerSettings(runType = RunType.MAGE_ARCHER_HEALER))
        assertEquals(setOf("Zed", "amy", "Cat"), mah.routes.filter { it.isRusher }.map { it.player.name }.toSet())
        val m = RoutePlanner.plan(rooms, adj, fullParty, PlannerSettings(runType = RunType.MAGE))
        assertEquals(setOf("Zed"), m.routes.filter { it.isRusher }.map { it.player.name }.toSet())
    }

    @Test
    fun handlesSmallPartiesAndMissingMage() {
        val (rooms, adj) = randomMap(3)
        val solo = RoutePlanner.plan(rooms, adj, listOf(RoutePlayer("Solo", Role.BERSERK)))
        assertEquals(34, solo.routes.single().clearRooms.size)
        assertTrue(solo.routes.single().isRusher)

        val noMage = RoutePlanner.plan(rooms, adj, fullParty.filter { it.role != Role.MAGE })
        assertTrue(noMage.routeFor("amy")!!.isRusher, "archer falls back to primary rusher")
    }

    @Test
    fun failsCleanlyBeforeScanFinishes() {
        val (rooms, adj) = randomMap(1)
        val plan = RoutePlanner.plan(rooms.filter { it.kind != RoomKind.BLOOD }, adj, fullParty)
        assertTrue(plan.error != null)
    }
}
