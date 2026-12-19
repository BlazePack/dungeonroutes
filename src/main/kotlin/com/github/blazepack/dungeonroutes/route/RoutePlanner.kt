package com.github.blazepack.dungeonroutes.route

import java.util.ArrayDeque

/**
 * Splits a dungeon between the party.
 *
 * 1. The blood rushers (set by [RunType]: Mage, Mage + Archer, or Mage + Archer + Healer) get the shortest door path
 *    from Entrance to Blood.
 * 2. Every other room is shared out between the clearers by growing one connected territory per player,
 *    always letting the player with the least work so far claim the next room. Rooms are weighted by
 *    size, secrets and type, so a player stuck with a puzzle or the miniboss gets fewer rooms.
 * 3. Each territory is turned into an ordered walk (depth first, short dead ends before long branches).
 *
 * The result depends only on the map and the party (sorted by name), so every client running the mod
 * computes the same plan; [RoutePlan.code] lets players confirm that.
 */
object RoutePlanner {

    fun weightOf(room: RouteRoom, s: PlannerSettings): Double {
        if (room.kind == RoomKind.FAIRY) return 0.3
        val extra = when (room.kind) {
            RoomKind.PUZZLE -> 1.5
            RoomKind.TRAP -> 1.5
            RoomKind.MINIBOSS -> 1.0
            else -> 0.0
        }
        return room.size + room.secrets * s.secretWeight + extra
    }

    /** Lower is better. Lets Tank/Healer lean towards puzzles and Berserk/Archer towards fights. */
    private fun affinity(role: Role, kind: RoomKind): Int = when (role) {
        Role.HEALER, Role.TANK -> if (kind == RoomKind.PUZZLE) 0 else 1
        Role.BERSERK, Role.ARCHER -> if (kind == RoomKind.MINIBOSS || kind == RoomKind.TRAP) 0 else 1
        else -> 1
    }

    fun plan(
        rooms: List<RouteRoom>,
        adjacency: Map<Int, Set<Int>>,
        players: List<RoutePlayer>,
        settings: PlannerSettings = PlannerSettings(),
    ): RoutePlan {
        if (players.isEmpty()) return RoutePlan.failed("No players found yet")
        val byId = rooms.associateBy { it.id }
        val entrance = rooms.firstOrNull { it.kind == RoomKind.ENTRANCE } ?: return RoutePlan.failed("Entrance not scanned yet")
        val blood = rooms.firstOrNull { it.kind == RoomKind.BLOOD } ?: return RoutePlan.failed("Blood room not scanned yet")

        fun neighbors(id: Int): List<Int> = (adjacency[id] ?: emptySet()).filter { it in byId }.sorted()

        // BFS from entrance
        val dist = HashMap<Int, Int>()
        val parent = HashMap<Int, Int>()
        val queue = ArrayDeque<Int>()
        dist[entrance.id] = 0
        queue.add(entrance.id)
        while (queue.isNotEmpty()) {
            val cur = queue.poll()
            for (n in neighbors(cur)) {
                if (n in dist) continue
                dist[n] = dist[cur]!! + 1
                parent[n] = cur
                queue.add(n)
            }
        }
        if (blood.id !in dist) return RoutePlan.failed("No door path from Entrance to Blood yet")

        val bloodPath = ArrayList<RouteRoom>()
        run {
            var cur = blood.id
            while (cur != entrance.id) {
                bloodPath.add(byId[cur]!!)
                cur = parent[cur]!!
            }
            bloodPath.reverse()
        }

        val party = players.sortedBy { it.name.lowercase() }
        val rushRoles = settings.runType.rushRoles
        val primary = party.firstOrNull { it.role == rushRoles.first() }
            ?: party.firstOrNull { it.role == settings.fallbackRushRole }
            ?: party.first()
        val extraRushers = LinkedHashSet<RoutePlayer>()
        for (role in rushRoles.drop(1)) {
            party.firstOrNull { it != primary && it !in extraRushers && it.role == role }?.let { extraRushers.add(it) }
        }

        val pathWeight = bloodPath.sumOf { weightOf(it, settings) }
        val clearers = party.filter { it != primary || settings.primaryRusherClears || party.size == 1 }
        val loads = HashMap<RoutePlayer, Double>()
        for (p in clearers) {
            loads[p] = when (p) {
                primary -> pathWeight
                in extraRushers -> pathWeight * 0.5
                else -> 0.0
            }
        }

        // Region growing
        val pool = rooms.filter { it.id != entrance.id && it.id != blood.id }.map { it.id }.toMutableSet()
        val claimed = mutableSetOf(entrance.id, blood.id)
        val regions = clearers.associateWith { mutableListOf<Int>() }
        val distOf = { id: Int -> dist[id] ?: Int.MAX_VALUE }

        fun claim(p: RoutePlayer, id: Int) {
            pool.remove(id)
            claimed.add(id)
            regions[p]!!.add(id)
            loads[p] = loads[p]!! + weightOf(byId[id]!!, settings)
        }

        /** Rooms reachable from [start] through unclaimed rooms only: how much a territory could still grow. */
        fun openBranchSize(start: Int): Int {
            val seen = hashSetOf(start)
            val q = ArrayDeque<Int>()
            q.add(start)
            while (q.isNotEmpty()) {
                val c = q.poll()
                for (n in neighbors(c)) if (n in pool && seen.add(n)) q.add(n)
            }
            return seen.size
        }

        /** Door distance from the player's territory (or Entrance) to every room. */
        fun distFromRegion(p: RoutePlayer): Map<Int, Int> {
            val sources = regions[p]!!.ifEmpty { listOf(entrance.id) }
            val d = HashMap<Int, Int>()
            val q = ArrayDeque<Int>()
            sources.forEach { d[it] = 0; q.add(it) }
            while (q.isNotEmpty()) {
                val c = q.poll()
                for (n in neighbors(c)) if (n !in d) { d[n] = d[c]!! + 1; q.add(n) }
            }
            return d
        }

        fun ownCandidates(p: RoutePlayer): List<Int> {
            val region = regions[p]!!
            if (region.isEmpty()) {
                // Start a territory next to the entrance if possible, otherwise next to anything claimed.
                val nearEntrance = neighbors(entrance.id).filter { it in pool }
                if (nearEntrance.isNotEmpty()) return nearEntrance
                return pool.filter { id -> neighbors(id).any { it in claimed } }
            }
            return region.flatMap { neighbors(it) }.filter { it in pool }.distinct()
        }

        fun pickBest(p: RoutePlayer, candidates: List<Int>): Int {
            val region = regions[p]!!
            if (region.isEmpty()) {
                // First room: take the opening with the most room to grow behind it.
                return candidates.minWith(
                    compareByDescending<Int> { openBranchSize(it) }.thenBy { distOf(it) }.thenBy { it }
                )
            }
            val last = region.last()
            val lastNeighbors = neighbors(last).toSet()
            return candidates.minWith(
                compareBy<Int> { if (it in lastNeighbors) 0 else 1 }
                    .thenBy { if (settings.useAffinities) affinity(p.role, byId[it]!!.kind) else 0 }
                    .thenBy { distOf(it) }
                    .thenBy { it }
            )
        }

        /** A boxed-in player walks through someone else's rooms to the nearest open room. */
        fun jumpTarget(p: RoutePlayer): Int? {
            val reachable = pool.filter { id -> neighbors(id).any { it in claimed } }
            if (reachable.isEmpty()) return null
            val d = distFromRegion(p)
            return reachable.minWith(
                compareBy<Int> { d[it] ?: Int.MAX_VALUE }
                    .thenByDescending { openBranchSize(it) }
                    .thenBy { it }
            )
        }

        while (pool.isNotEmpty() && clearers.isNotEmpty()) {
            val order = clearers.sortedWith(compareBy<RoutePlayer> { loads[it]!! }.thenBy { it.name.lowercase() })
            val maxLoad = order.maxOf { loads[it]!! }
            var done = false
            for (p in order) {
                val cands = ownCandidates(p)
                if (cands.isNotEmpty()) {
                    claim(p, pickBest(p, cands))
                    done = true
                    break
                }
                // Boxed in and clearly behind everyone else: let them jump instead of idling.
                if (loads[p]!! < maxLoad * 0.65) {
                    val t = jumpTarget(p) ?: continue
                    claim(p, t)
                    done = true
                    break
                }
            }
            if (done) continue

            // Nobody can grow: hand the closest leftover room to the least loaded player.
            val p = order.first()
            val target = jumpTarget(p) ?: pool.minWith(compareBy<Int> { distOf(it) }.thenBy { it })
            claim(p, target)
        }

        val routes = party.map { p ->
            val steps = ArrayList<RouteStep>()
            if (p == primary || p in extraRushers) bloodPath.forEach { steps.add(RouteStep(it, Duty.BLOOD_RUSH)) }
            regions[p]?.let { region -> orderRegion(region, ::neighbors, distOf).forEach { steps.add(RouteStep(byId[it]!!, Duty.CLEAR)) } }
            PlayerRoute(p, steps, loads[p] ?: pathWeight)
        }

        return RoutePlan(routes, bloodPath, pool.mapNotNull { byId[it] })
    }

    /** Depth-first walk through one territory, visiting short dead ends before long branches. */
    internal fun orderRegion(region: List<Int>, neighbors: (Int) -> List<Int>, dist: (Int) -> Int): List<Int> {
        val inRegion = region.toSet()
        val visited = LinkedHashSet<Int>()

        fun branchSize(start: Int): Int {
            val seen = HashSet<Int>(visited)
            val q = ArrayDeque<Int>()
            q.add(start)
            seen.add(start)
            var n = 0
            while (q.isNotEmpty()) {
                val c = q.poll()
                n++
                for (x in neighbors(c)) if (x in inRegion && seen.add(x)) q.add(x)
            }
            return n
        }

        fun dfs(id: Int) {
            visited.add(id)
            while (true) {
                val next = neighbors(id).filter { it in inRegion && it !in visited }
                if (next.isEmpty()) return
                val child = next.minWith(compareBy<Int> { branchSize(it) }.thenBy { it })
                dfs(child)
            }
        }

        while (visited.size < inRegion.size) {
            val start = inRegion.filter { it !in visited }.minWith(compareBy<Int> { dist(it) }.thenBy { it })
            dfs(start)
        }
        return visited.toList()
    }
}
