package com.github.blazepack.dungeonroutes.features

import com.github.blazepack.dungeonroutes.route.*
import com.github.synnerz.devonian.api.ChatUtils
import com.github.synnerz.devonian.api.Party
import com.github.synnerz.devonian.api.dungeon.Dungeons
import com.github.synnerz.devonian.api.dungeon.FloorType
import com.github.synnerz.devonian.api.events.ChatChannelEvent
import com.github.synnerz.devonian.api.events.ClientThreadServerTickEvent
import com.github.synnerz.devonian.api.events.WorldChangeEvent
import com.github.blazepack.dungeonroutes.boot.RouteGuideFeature

/**
 * HUD that tells you which rooms are yours, in order, ticking them off as they get cleared.
 */
object RouteGuide {
    private val F: RouteGuideFeature get() = RouteGuideFeature

    /** Run type picked by the party leader (received through party chat or set with /dv routes mode). */
    var partyRunType: RunType? = null
    private var broadcastThisRun = false

    private fun configRunType(): RunType? = F.SETTING_RUN_TYPE.get().let { if (it <= 0) null else RunType.entries.getOrNull(it - 1) }

    fun floorDefault(): RunType = RunType.defaultFor(Dungeons.floor.floorNum, Dungeons.floor.masterMode)

    fun effectiveRunType(): RunType = partyRunType ?: configRunType() ?: floorDefault()

    fun settings() = PlannerSettings(
        runType = effectiveRunType(),
        primaryRusherClears = F.SETTING_RUSHER_CLEARS.get(),
        secretWeight = if (F.SETTING_SECRETS.get()) 0.25 else 0.0,
        useAffinities = F.SETTING_AFFINITY.get(),
    )

    private const val RUN_TYPE_TAG = "[Routes] run type:"
    private val runTypeRegex = Regex("^\\[Routes] run type: (\\w+).*$")

    private fun broadcastRunType(t: RunType) {
        if (!Party.inParty) return
        ChatUtils.command("pc $RUN_TYPE_TAG ${t.code} (${t.label})")
    }

    private fun applyRunType(t: RunType?, from: String) {
        if (partyRunType == t) return
        partyRunType = t
        RouteState.unlock()
        RouteState.update(settings())
        ChatUtils.sendMessage("&bRoute Guide: run type is now &f${effectiveRunType().label} &7(set by $from)", true)
    }

    fun roleColor(r: Role) = RouteState.classOf(r).colorCode

    fun kindTag(k: RoomKind) = when (k) {
        RoomKind.PUZZLE -> " &d(puzzle)"
        RoomKind.TRAP -> " &6(trap)"
        RoomKind.MINIBOSS -> " &e(miniboss)"
        RoomKind.FAIRY -> " &d(fairy)"
        RoomKind.BLOOD -> " &c(blood)"
        else -> ""
    }

    private fun buildLines(): List<String> {
        val plan = RouteState.plan
        val lines = mutableListOf<String>()
        lines.add("&b&lRoute Guide" + if (plan.error == null) " &8#${plan.code}" + (if (RouteState.locked) "" else " &7(preview)") else "")
        lines.add("&7Run: &f${effectiveRunType().label}")
        if (plan.error != null) {
            lines.add("&7${plan.error}")
            return lines
        }

        val mine = plan.routeFor(RouteState.selfName())
        if (mine == null) {
            lines.add("&7You're not in the plan yet")
        } else {
            val steps = mine.steps
            val nextIdx = steps.indexOfFirst { !RouteState.isDone(it) }
            val c = roleColor(mine.player.role)
            val job = when {
                mine.isRusher && mine.clearRooms.isEmpty() -> "blood rush, then clear Blood"
                mine.isRusher -> "blood rush, then ${mine.clearRooms.size} rooms"
                else -> "${mine.clearRooms.size} rooms"
            }
            lines.add("${c}${mine.player.role.short} &7· $job")

            if (nextIdx == -1) {
                lines.add("&a✔ All your rooms are done!")
            } else {
                val from = (nextIdx - 1).coerceAtLeast(0)
                val shown = steps.subList(from, minOf(steps.size, from + F.SETTING_MAX_LINES.get()))
                shown.forEachIndexed { i, step ->
                    val idx = from + i
                    val label = "${step.room.name} &8${step.room.gridLabel}${kindTag(step.room.kind)}"
                    val prefix = if (step.duty == Duty.BLOOD_RUSH) "&c» " else ""
                    lines.add(
                        when {
                            idx < nextIdx || RouteState.isDone(step) -> "&a✔ &7$prefix${strip(label)}"
                            idx == nextIdx -> "&e➜ &f$prefix$label"
                            else -> "&7${idx + 1}. $prefix$label"
                        }
                    )
                }
                val hidden = steps.size - (from + shown.size)
                if (hidden > 0) lines.add("&8…and $hidden more")
            }
        }

        if (F.SETTING_TEAM.get()) {
            plan.routes.filter { it.player.name != mine?.player?.name }.forEach { r ->
                val left = r.steps.count { !RouteState.isDone(it) }
                val job = if (r.isRusher) "rush${if (r.clearRooms.isNotEmpty()) " + ${r.clearRooms.size}" else ""}" else "${r.clearRooms.size} rooms"
                lines.add("${roleColor(r.player.role)}${r.player.role.short} &7${r.player.name}: $job &8($left left)")
            }
        }
        return lines
    }

    private fun strip(s: String) = s.replace(Regex("&[0-9a-fk-or]"), "")

    fun editText(): List<String> = listOf(
        "&b&lRoute Guide &8#1A2B",
        "&6Bers &7· 6 rooms",
        "&a✔ &7Cathedral B2",
        "&e➜ &fWater Board &8C2 &d(puzzle)",
        "&73. Atlas &8C3",
        "&74. Mural &8D3",
        "&3Mage &7Someone: rush &8(4 left)",
    )

    fun routeSummary(r: PlayerRoute): String {
        val parts = mutableListOf<String>()
        if (r.isRusher) parts.add("&cBlood rush: " + r.rushRooms.joinToString(" &7→ &c") { it.name })
        if (r.clearRooms.isNotEmpty()) parts.add("&fRooms: " + r.clearRooms.mapIndexed { i, room -> "&7${i + 1}.&f${room.name}" }.joinToString(" "))
        return "${roleColor(r.player.role)}${r.player.role.short} ${r.player.name}&7: " + parts.joinToString(" &8| ")
    }

    fun printPlan(plan: RoutePlan) {
        if (plan.error != null) {
            ChatUtils.sendMessage("&cRoute Guide: ${plan.error}", true)
            return
        }
        ChatUtils.sendMessage("&b&lRoute Guide &8#${plan.code} &7(compare codes with your team)", true)
        plan.routes.forEach { ChatUtils.sendMessage(routeSummary(it)) }
    }

    /** One short party-chat line per player, spaced out to stay under Hypixel's chat cooldown. */
    fun announcePlan(plan: RoutePlan) {
        if (plan.error != null) return
        val lines = plan.routes.map { r ->
            val body = buildString {
                if (r.isRusher) append("Blood rush")
                if (r.clearRooms.isNotEmpty()) {
                    if (isNotEmpty()) append(" then ")
                    append(r.clearRooms.joinToString(" > ") { it.name })
                }
            }
            "[Routes #${plan.code}] ${r.player.role.short} ${r.player.name}: $body".take(250)
        }
        lines.forEachIndexed { i, line ->
            Life.later(20 + i * 25) { ChatUtils.command("pc $line") }
        }
    }

    /** `/dv routes [show|recalc|announce|mode <auto|m|ma|mah>]` and `/dungeonroutes <same>`. */
    fun command(words: List<String>): Int {
        when (words.getOrNull(0)?.lowercase()) {
            "recalc" -> {
                RouteState.unlock()
                RouteState.update(settings())
                ChatUtils.sendMessage("&bRoute Guide: recalculated", true)
                printPlan(RouteState.plan)
            }
            "announce" -> announcePlan(RouteState.plan)
            "mode" -> {
                val arg = words.getOrNull(1)?.lowercase()
                if (arg == null) {
                    ChatUtils.sendMessage("&bRoute Guide: run type is &f${effectiveRunType().label}&7. Use &f/dv routes mode <auto|m|ma|mah>", true)
                } else if (arg == "auto") {
                    applyRunType(null, "you")
                    if (Party.isLeader) broadcastRunType(floorDefault())
                } else {
                    val t = RunType.byCode(arg)
                    if (t == null) {
                        ChatUtils.sendMessage("&cUnknown run type. Use m (Mage), ma (Mage + Archer) or mah (Mage + Archer + Healer).", true)
                    } else {
                        applyRunType(t, "you")
                        if (Party.isLeader) broadcastRunType(t)
                        else if (Party.inParty) ChatUtils.sendMessage("&7Only the party leader's choice is shared with the party.", true)
                    }
                }
            }
            else -> printPlan(RouteState.plan)
        }
        return 1
    }

    fun start() {
        RouteState.onLock { plan ->
            if (!F.isEnabled()) return@onLock
            if (F.SETTING_CHAT_SUMMARY.get()) printPlan(plan)
            if (F.SETTING_ANNOUNCE.get() && Party.isLeader) announcePlan(plan)
        }
    }

    /** Run type shared by the party leader, kept across a live update. */
    var partyRunTypeCode: String?
        get() = partyRunType?.code
        set(v) { partyRunType = v?.let { RunType.byCode(it) } }

    private var ticks = 0

    /** Recompute twice a second until the plan is locked, so the route is ready as soon as the map is scanned. */
    fun tickPlan() {
        if (++ticks % 10 != 0) return
        // The leader shares a non-default run type once per run, before Mort starts it.
        if (!broadcastThisRun && Party.isLeader && Dungeons.floor != FloorType.None) {
            broadcastThisRun = true
            val t = partyRunType ?: configRunType()
            if (t != null && t != floorDefault()) broadcastRunType(t)
        }
        RouteState.update(settings())
        val code = RouteState.plan.let { if (it.error == null) it.code else "" }
        if (code != lastCode) {
            lastCode = code
            MapOverlay.refresh()
        }
    }

    private var lastCode = ""

    fun onEvent(event: Any) {
        when (event) {
            is ClientThreadServerTickEvent -> {
                tickPlan()
                F.setLines(buildLines())
            }
            is WorldChangeEvent -> {
                RouteState.reset()
                broadcastThisRun = false
            }
            is ChatChannelEvent.PartyChatEvent -> {
                val (code) = event.matchesUserMessage(runTypeRegex) ?: return
                if (event.name.equals(RouteState.selfName(), ignoreCase = true)) return
                val t = RunType.byCode(code) ?: return
                applyRunType(t, event.name)
            }
            // A run type from an old party shouldn't leak into the next one.
            is Party.PartyLeaveEvent -> partyRunType = null
        }
    }
}
