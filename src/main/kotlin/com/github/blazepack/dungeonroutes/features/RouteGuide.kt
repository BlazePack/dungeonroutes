package com.github.blazepack.dungeonroutes.features

import com.github.blazepack.dungeonroutes.route.*
import com.github.synnerz.devonian.api.ChatUtils
import com.github.synnerz.devonian.api.Party
import com.github.synnerz.devonian.api.Scheduler
import com.github.synnerz.devonian.api.dungeon.Dungeons
import com.github.synnerz.devonian.api.dungeon.FloorType
import com.github.synnerz.devonian.api.events.ChatChannelEvent
import com.github.synnerz.devonian.api.events.ClientThreadServerTickEvent
import com.github.synnerz.devonian.api.events.EventBus
import com.github.synnerz.devonian.api.events.RenderOverlayEvent
import com.github.synnerz.devonian.api.events.WorldChangeEvent
import com.github.synnerz.devonian.commands.DevonianCommand
import com.github.synnerz.devonian.config.Categories
import com.github.synnerz.devonian.hud.texthud.TextHudFeature

/**
 * HUD that tells you which rooms are yours, in order, ticking them off as they get cleared.
 */
object RouteGuide : TextHudFeature(
    "dungeonRouteGuide",
    "Tells each player which rooms to clear based on their class. Mage (and an optional second player) blood rushes, everyone else gets an ordered list of rooms. Uses the full scanned map, including rooms nobody has opened yet.",
    Categories.DUNGEONS,
    "catacombs",
    subcategory = "HUD",
    displayName = "Class Route Guide",
    cheeto = true,
    searchTags = setOf("route", "blood rush", "split", "class"),
) {
    private val runTypeOptions = listOf("Auto (by floor)") + RunType.entries.map { it.label }

    private val SETTING_RUN_TYPE = addSelection(
        "runType",
        0,
        runTypeOptions,
        "Who blood rushes. Auto: M7 = Mage + Archer + Healer, M1-M6 = Mage + Archer, normal floors = Mage. If you are party leader and pick something else, your mod tells the rest of the party so everyone gets the same plan.",
        "Run Type",
    )
    private val SETTING_RUSHER_CLEARS = addSwitch(
        "rusherClears",
        false,
        "Also give the blood rusher a share of rooms (off = they stay at Blood and clear it).",
        "Blood Rusher Also Clears",
    )
    private val SETTING_SECRETS = addSwitch(
        "countSecrets",
        true,
        "Count secrets when balancing how much work each player gets.",
        "Balance By Secrets",
    )
    private val SETTING_AFFINITY = addSwitch(
        "affinity",
        true,
        "Tank/Healer lean towards puzzles, Berserk/Archer towards miniboss and trap rooms.",
        "Class Preferences",
    )
    private val SETTING_MAX_LINES = addIntSlider(
        "maxLines",
        8,
        3, 15,
        "How many rooms of your route to show at once.",
        "Rooms Shown",
    )
    private val SETTING_TEAM = addSwitch(
        "teamSummary",
        true,
        "Show one line per teammate with what they are doing.",
        "Show Team Summary",
    )
    private val SETTING_CHAT_SUMMARY = addSwitch(
        "chatSummary",
        true,
        "When the run starts, print everyone's route in your chat (only you see it).",
        "Print Routes In Chat",
    )
    private val SETTING_ANNOUNCE = addSwitch(
        "announce",
        false,
        "When the run starts and you are party leader, post each player's route in party chat so players without the mod see it too.",
        "Announce Routes In Party Chat",
    )

    /** Run type picked by the party leader (received through party chat or set with /dv routes mode). */
    var partyRunType: RunType? = null
        private set
    private var broadcastThisRun = false

    private fun configRunType(): RunType? = SETTING_RUN_TYPE.get().let { if (it <= 0) null else RunType.entries.getOrNull(it - 1) }

    fun floorDefault(): RunType = RunType.defaultFor(Dungeons.floor.floorNum, Dungeons.floor.masterMode)

    fun effectiveRunType(): RunType = partyRunType ?: configRunType() ?: floorDefault()

    fun settings() = PlannerSettings(
        runType = effectiveRunType(),
        primaryRusherClears = SETTING_RUSHER_CLEARS.get(),
        secretWeight = if (SETTING_SECRETS.get()) 0.25 else 0.0,
        useAffinities = SETTING_AFFINITY.get(),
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
                val shown = steps.subList(from, minOf(steps.size, from + SETTING_MAX_LINES.get()))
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

        if (SETTING_TEAM.get()) {
            plan.routes.filter { it.player.name != mine?.player?.name }.forEach { r ->
                val left = r.steps.count { !RouteState.isDone(it) }
                val job = if (r.isRusher) "rush${if (r.clearRooms.isNotEmpty()) " + ${r.clearRooms.size}" else ""}" else "${r.clearRooms.size} rooms"
                lines.add("${roleColor(r.player.role)}${r.player.role.short} &7${r.player.name}: $job &8($left left)")
            }
        }
        return lines
    }

    private fun strip(s: String) = s.replace(Regex("&[0-9a-fk-or]"), "")

    override fun getEditText(): List<String> = listOf(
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
            Scheduler.scheduleTask(20 + i * 25) { ChatUtils.command("pc $line") }
        }
    }

    init {
        DevonianCommand.command.subcommand("routes") { _, args ->
            val words = (args.getOrNull(0) as? String)?.trim()?.split(Regex("\\s+")) ?: emptyList()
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
            1
        }
            .greedyString("action")
            .suggest("action", "show", "recalc", "announce", "mode auto", "mode m", "mode ma", "mode mah")

        // A run type from an old party shouldn't leak into the next one.
        EventBus.on<Party.PartyLeaveEvent> { partyRunType = null }

        RouteState.onLock { plan ->
            if (!isEnabled()) return@onLock
            if (SETTING_CHAT_SUMMARY.get()) printPlan(plan)
            if (SETTING_ANNOUNCE.get() && Party.isLeader) announcePlan(plan)
        }
    }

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

    override fun initialize() {
        on<ClientThreadServerTickEvent> {
            tickPlan()
            setLines(buildLines())
        }

        on<WorldChangeEvent> {
            RouteState.reset()
            broadcastThisRun = false
        }

        on<ChatChannelEvent.PartyChatEvent> { event ->
            val (code) = event.matchesUserMessage(runTypeRegex) ?: return@on
            if (event.name.equals(RouteState.selfName(), ignoreCase = true)) return@on
            val t = RunType.byCode(code) ?: return@on
            applyRunType(t, event.name)
        }

        on<RenderOverlayEvent> {
            draw(it.ctx)
        }
    }
}
