package com.github.blazepack.dungeonroutes.boot

import com.github.synnerz.devonian.api.Party
import com.github.synnerz.devonian.api.events.ChatChannelEvent
import com.github.synnerz.devonian.api.events.ChatEvent
import com.github.synnerz.devonian.api.events.ClientThreadServerTickEvent
import com.github.synnerz.devonian.api.events.EventBus
import com.github.synnerz.devonian.api.events.RenderOverlayEvent
import com.github.synnerz.devonian.api.events.WorldChangeEvent
import com.github.synnerz.devonian.commands.DevonianCommand
import com.github.synnerz.devonian.config.Categories
import com.github.synnerz.devonian.features.Feature
import com.github.synnerz.devonian.hud.texthud.TextHudFeature

/*
 * The Devonian features live in the loader because Devonian can't forget a feature once it is added
 * (its settings, config entries and listeners stay registered). They only hold the settings and forward
 * events to the current module, which does the real work and can be swapped live.
 *
 * Adding or changing a setting here is a loader change: `/dungeonroutes update` notices it and asks for a restart.
 */

/** Source names passed to [RoutesModule.onEvent]. */
object Sources {
    const val GUIDE = "guide"
    const val OVERLAY = "overlay"
    const val MOD_CHECK = "modcheck"
}

object RouteGuideFeature : TextHudFeature(
    "dungeonRouteGuide",
    "Tells each player which rooms to clear based on their class. Mage (and an optional second player) blood rushes, everyone else gets an ordered list of rooms. Uses the full scanned map, including rooms nobody has opened yet.",
    Categories.DUNGEONS,
    "catacombs",
    subcategory = "HUD",
    displayName = "Class Route Guide",
    cheeto = true,
    searchTags = setOf("route", "blood rush", "split", "class"),
) {
    /** Index 0 is Auto; index n is RunType.entries[n - 1] in the module. */
    val SETTING_RUN_TYPE = addSelection(
        "runType",
        0,
        listOf("Auto (by floor)", "Mage rush", "Mage + Archer rush", "Mage + Archer + Healer rush"),
        "Who blood rushes. Auto: M7 = Mage + Archer + Healer, M1-M6 = Mage + Archer, normal floors = Mage. If you are party leader and pick something else, your mod tells the rest of the party so everyone gets the same plan.",
        "Run Type",
    )
    val SETTING_RUSHER_CLEARS = addSwitch(
        "rusherClears",
        false,
        "Also give the blood rusher a share of rooms (off = they stay at Blood and clear it).",
        "Blood Rusher Also Clears",
    )
    val SETTING_SECRETS = addSwitch(
        "countSecrets",
        true,
        "Count secrets when balancing how much work each player gets.",
        "Balance By Secrets",
    )
    val SETTING_AFFINITY = addSwitch(
        "affinity",
        true,
        "Tank/Healer lean towards puzzles, Berserk/Archer towards miniboss and trap rooms.",
        "Class Preferences",
    )
    val SETTING_MAX_LINES = addIntSlider(
        "maxLines",
        8,
        3, 15,
        "How many rooms of your route to show at once.",
        "Rooms Shown",
    )
    val SETTING_TEAM = addSwitch(
        "teamSummary",
        true,
        "Show one line per teammate with what they are doing.",
        "Show Team Summary",
    )
    val SETTING_CHAT_SUMMARY = addSwitch(
        "chatSummary",
        true,
        "When the run starts, print everyone's route in your chat (only you see it).",
        "Print Routes In Chat",
    )
    val SETTING_ANNOUNCE = addSwitch(
        "announce",
        false,
        "When the run starts and you are party leader, post each player's route in party chat so players without the mod see it too.",
        "Announce Routes In Party Chat",
    )

    override fun getEditText(): List<String> =
        Boot.call("hud edit text", null) { it.hudEditText() } ?: listOf("&b&lRoute Guide", "&7(loading)")

    init {
        DevonianCommand.command.subcommand("routes") { _, args -> Boot.call("/dv routes", 0) { it.dvCommand("routes", args) } }
            .greedyString("action")
            .suggest("action", "show", "recalc", "announce", "mode auto", "mode m", "mode ma", "mode mah")

        // Always on (not tied to the feature toggle), like before the split.
        EventBus.on<Party.PartyLeaveEvent> { Boot.event(Sources.GUIDE, it) }
    }

    override fun initialize() {
        on<ClientThreadServerTickEvent> { Boot.event(Sources.GUIDE, it) }
        on<WorldChangeEvent> { Boot.event(Sources.GUIDE, it) }
        on<ChatChannelEvent.PartyChatEvent> { Boot.event(Sources.GUIDE, it) }
        on<RenderOverlayEvent> { draw(it.ctx) }
    }
}

object MapOverlayFeature : Feature(
    "dungeonRouteMapOverlay",
    "Shows the class route split on Devonian's dungeon map: rooms are tinted with the colour of the class that should clear them and labelled with the class.",
    Categories.DUNGEON_MAP,
    "catacombs",
    subcategory = "Markers",
    displayName = "Class Routes On Map",
    cheeto = true,
    searchTags = setOf("route", "split", "class", "tint"),
) {
    val SETTING_STYLE = addSelection(
        "style",
        0,
        listOf("Tint + class label", "Tint only", "Class label only"),
        "How to show who clears each room.",
        "Style",
    )
    val SETTING_TINT = addIntSlider(
        "tintAlpha",
        110,
        30, 255,
        "How strong the class colour tint is.",
        "Tint Strength",
    )
    val SETTING_ONLY_MINE = addSwitch(
        "onlyMine",
        false,
        "Only mark your own rooms.",
        "Only My Rooms",
    )
    val SETTING_HIDDEN = addSwitch(
        "hidden",
        true,
        "Also mark rooms the map isn't showing yet (unopened rooms).",
        "Mark Unopened Rooms",
    )
    val SETTING_NUMBERS = addSwitch(
        "numbers",
        true,
        "Add your step number to your own rooms, e.g. \"Bers 3\".",
        "Number My Rooms",
    )

    override fun initialize() {
        on<ClientThreadServerTickEvent> { Boot.event(Sources.OVERLAY, it) }
        on<WorldChangeEvent> { Boot.event(Sources.OVERLAY, it) }
    }
}

object ModCheckFeature : Feature(
    "dungeonRoutesModCheck",
    "When someone joins your party, tells you if they have Dungeon Routes installed. Optionally kicks players who don't (only when you are party leader).",
    Categories.PARTY_FINDER,
    subcategory = "General",
    displayName = "Route Guide Mod Check",
    searchTags = setOf("kick", "mod check", "route", "party finder"),
) {
    val SETTING_ANNOUNCE_SELF = addSwitch(
        "announceSelf",
        true,
        "Say a short line in party chat when you join a party so the leader's mod knows you have it. Turning this off makes you look like you don't have the mod.",
        "Let Others Detect My Mod",
    )
    val SETTING_WARN = addSwitch(
        "warn",
        true,
        "Show a chat message when a joiner does or doesn't have the mod.",
        "Show Mod Check Result",
    )
    val SETTING_AUTO_KICK = addSwitch(
        "autoKick",
        false,
        "Kick players who join without the mod. Only works when you are party leader.",
        "Auto Kick Players Without Mod",
    )
    val SETTING_WAIT = addIntSlider(
        "waitSeconds",
        8,
        3, 30,
        "How long to wait for a joiner's mod to answer before deciding they don't have it.",
        "Wait Time (seconds)",
    )
    val SETTING_EXPLAIN = addSwitch(
        "explainKick",
        true,
        "Say in party chat why the player is being kicked.",
        "Explain Kicks In Party Chat",
    )

    init {
        DevonianCommand.command.subcommand("routescheck") { _, args -> Boot.call("/dv routescheck", 0) { it.dvCommand("routescheck", args) } }
    }

    override fun initialize() {
        on<ChatEvent> { Boot.event(Sources.MOD_CHECK, it) }
        on<ChatChannelEvent.PartyChatEvent> { Boot.event(Sources.MOD_CHECK, it) }
    }
}
