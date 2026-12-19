package com.github.blazepack.dungeonroutes.route

/**
 * Pure data model for the route planner. Nothing in this package touches Minecraft or
 * Devonian, so the planner can be unit tested and gives the same answer on every client.
 */

enum class Role(val short: String) {
    ARCHER("Arch"),
    BERSERK("Bers"),
    MAGE("Mage"),
    HEALER("Heal"),
    TANK("Tank"),
    UNKNOWN("?");
}

enum class RoomKind {
    ENTRANCE,
    BLOOD,
    FAIRY,
    PUZZLE,
    TRAP,
    MINIBOSS,
    RARE,
    NORMAL,
    UNKNOWN;
}

/**
 * One room on the map.
 *
 * @param id stable id (Devonian room index of the room's first component), identical on every client
 * @param gridX column of the room's first component, 0..5
 * @param gridZ row of the room's first component, 0..5
 * @param size number of 1x1 cells the room covers (1..4)
 */
data class RouteRoom(
    val id: Int,
    val name: String,
    val kind: RoomKind,
    val size: Int,
    val secrets: Int,
    val gridX: Int,
    val gridZ: Int,
    val cells: List<Pair<Int, Int>> = listOf(gridX to gridZ),
) {
    /** Map label such as "B3": column letter, row number. */
    val gridLabel: String
        get() = "${'A' + gridX}${gridZ + 1}"
}

data class RoutePlayer(val name: String, val role: Role)

/** Which classes blood rush. The first class opens Blood; the others rush with it, then help clear. */
enum class RunType(val label: String, val code: String, val rushRoles: List<Role>) {
    MAGE("Mage rush", "M", listOf(Role.MAGE)),
    MAGE_ARCHER("Mage + Archer rush", "MA", listOf(Role.MAGE, Role.ARCHER)),
    MAGE_ARCHER_HEALER("Mage + Archer + Healer rush", "MAH", listOf(Role.MAGE, Role.ARCHER, Role.HEALER));

    companion object {
        fun byCode(code: String) = entries.find { it.code.equals(code, ignoreCase = true) }

        /** Floor defaults: M7 = Mage + Archer + Healer, M1-M6 = Mage + Archer, everything else = Mage. */
        fun defaultFor(floorNum: Int, masterMode: Boolean): RunType = when {
            masterMode && floorNum == 7 -> MAGE_ARCHER_HEALER
            masterMode && floorNum in 1..6 -> MAGE_ARCHER
            else -> MAGE
        }
    }
}

data class PlannerSettings(
    val runType: RunType = RunType.MAGE,
    /** Class that opens Blood if nobody plays the run type's first class. */
    val fallbackRushRole: Role = Role.ARCHER,
    /** If true the player who opens Blood also gets a share of rooms (useful in small parties). */
    val primaryRusherClears: Boolean = false,
    /** Weight added per secret when balancing workloads. */
    val secretWeight: Double = 0.25,
    /** Let class affinities (e.g. Tank/Healer take puzzles) break ties. */
    val useAffinities: Boolean = true,
)

enum class Duty { BLOOD_RUSH, CLEAR }

data class RouteStep(val room: RouteRoom, val duty: Duty)

data class PlayerRoute(
    val player: RoutePlayer,
    val steps: List<RouteStep>,
    val load: Double,
) {
    val isRusher: Boolean get() = steps.any { it.duty == Duty.BLOOD_RUSH }
    val clearRooms: List<RouteRoom> get() = steps.filter { it.duty == Duty.CLEAR }.map { it.room }
    val rushRooms: List<RouteRoom> get() = steps.filter { it.duty == Duty.BLOOD_RUSH }.map { it.room }
}

data class RoutePlan(
    val routes: List<PlayerRoute>,
    val bloodPath: List<RouteRoom>,
    val unassigned: List<RouteRoom>,
    val error: String? = null,
) {
    fun routeFor(name: String) = routes.find { it.player.name.equals(name, ignoreCase = true) }

    fun ownerOf(roomId: Int): PlayerRoute? =
        routes.find { r -> r.steps.any { it.duty == Duty.CLEAR && it.room.id == roomId } }

    /** Short code players can compare in party chat to check everyone computed the same plan. */
    val code: String
        get() {
            val s = routes.joinToString("|") { r -> r.player.name.lowercase() + ":" + r.steps.joinToString(",") { "${it.room.id}${it.duty.name[0]}" } }
            return "%04X".format(s.hashCode() and 0xFFFF)
        }

    companion object {
        fun failed(reason: String) = RoutePlan(emptyList(), emptyList(), emptyList(), reason)
    }
}
