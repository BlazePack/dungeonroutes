package com.github.blazepack.dungeonroutes.features

import com.github.blazepack.dungeonroutes.config.Feature
import com.github.blazepack.dungeonroutes.config.TextHudFeature
import com.github.blazepack.dungeonroutes.util.EventBus
import com.github.blazepack.dungeonroutes.util.Party
import com.github.blazepack.dungeonroutes.util.PartyChatEvent
import com.github.blazepack.dungeonroutes.util.RenderOverlayEvent
import com.github.blazepack.dungeonroutes.util.TickEvent
import com.github.blazepack.dungeonroutes.util.ChatEvent
import com.github.blazepack.dungeonroutes.util.WorldChangeEvent

object RouteGuideFeature : TextHudFeature(
    "dungeonRouteGuide",
    "Tells each player which rooms to clear based on their class. Mage (and an optional second player) blood rushes, everyone else gets an ordered list of rooms. Uses the full scanned map, including rooms nobody has opened yet.",
    "Routes",
    "catacombs",
    displayName = "Class Route Guide",
    subcategory = "Route Guide",
    defaultY = 125.0,
) {
    /** Index 0 is Auto; index n is RunType.entries[n - 1]. */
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
    val SETTING_SECRETS = addSwitch("countSecrets", true, "Count secrets when balancing how much work each player gets.", "Balance By Secrets")
    val SETTING_AFFINITY = addSwitch("affinity", true, "Tank/Healer lean towards puzzles, Berserk/Archer towards miniboss and trap rooms.", "Class Preferences")
    val SETTING_MAX_LINES = addIntSlider("maxLines", 8, 3, 15, "How many rooms of your route to show at once.", "Rooms Shown")
    val SETTING_TEAM = addSwitch("teamSummary", true, "Show one line per teammate with what they are doing.", "Show Team Summary")
    val SETTING_CHAT_SUMMARY = addSwitch("chatSummary", true, "When the run starts, print everyone's route in your chat (only you see it).", "Print Routes In Chat")
    val SETTING_ANNOUNCE = addSwitch(
        "announce",
        false,
        "When the run starts and you are party leader, post each player's route in party chat so players without the mod see it too.",
        "Announce Routes In Party Chat",
    )

    override fun getEditText(): List<String> = RouteGuide.editText()

    override fun initialize() {
        // Planning runs whether or not the HUD is shown: the map overlay needs the plan too.
        EventBus.on<TickEvent> { RouteGuide.onTick() }
        EventBus.on<WorldChangeEvent> { RouteGuide.onWorldChange() }
        EventBus.on<PartyChatEvent> { RouteGuide.onPartyChat(it) }
        EventBus.on<Party.PartyLeaveEvent> { RouteGuide.onPartyLeave() }
        on<RenderOverlayEvent> { draw(it.ctx) }
    }
}

object MapOverlayFeature : Feature(
    "dungeonRouteMapOverlay",
    "Shows the class route split on the dungeon map: rooms are tinted with the colour of the class that should clear them and labelled with the class.",
    "Routes",
    displayName = "Class Routes On Map",
    subcategory = "Map Overlay",
) {
    val SETTING_STYLE = addSelection("style", 0, listOf("Tint + class label", "Tint only", "Class label only"), "How to show who clears each room.", "Style")
    val SETTING_TINT = addIntSlider("tintAlpha", 110, 30, 255, "How strong the class colour tint is.", "Tint Strength")
    val SETTING_ONLY_MINE = addSwitch("onlyMine", false, "Only mark your own rooms.", "Only My Rooms")
    val SETTING_HIDDEN = addSwitch("hidden", true, "Also mark rooms the map isn't showing yet (unopened rooms).", "Mark Unopened Rooms")
    val SETTING_NUMBERS = addSwitch("numbers", true, "Add your step number to your own rooms, e.g. \"Bers 3\".", "Number My Rooms")
    val SETTING_RUSH_PATH = addSwitch("rushPath", true, "Outline the rooms on the way to Blood in red.", "Show Blood Rush Path")

    init {
        configSwitch.onChange { MapOverlay.refresh() }
        listOf(SETTING_STYLE, SETTING_TINT, SETTING_ONLY_MINE, SETTING_HIDDEN, SETTING_NUMBERS, SETTING_RUSH_PATH).forEach { s -> s.onChange { MapOverlay.refresh() } }
    }
}

object ModCheckFeature : Feature(
    "dungeonRoutesModCheck",
    "When someone joins your party, tells you if they have Dungeon Routes installed. Optionally kicks players who don't (only when you are party leader).",
    "Party Finder",
    displayName = "Route Guide Mod Check",
    subcategory = "Mod Check",
) {
    val SETTING_ANNOUNCE_SELF = addSwitch(
        "announceSelf",
        true,
        "Say a short line in party chat when you join a party so the leader's mod knows you have it. Turning this off makes you look like you don't have the mod.",
        "Let Others Detect My Mod",
    )
    val SETTING_WARN = addSwitch("warn", true, "Show a chat message when a joiner does or doesn't have the mod.", "Show Mod Check Result")
    val SETTING_AUTO_KICK = addSwitch("autoKick", false, "Kick players who join without the mod. Only works when you are party leader.", "Auto Kick Players Without Mod")
    val SETTING_WAIT = addIntSlider("waitSeconds", 8, 3, 30, "How long to wait for a joiner's mod to answer before deciding they don't have it.", "Wait Time (seconds)")
    val SETTING_EXPLAIN = addSwitch("explainKick", true, "Say in party chat why the player is being kicked.", "Explain Kicks In Party Chat")

    override fun initialize() {
        // Always listening (announcing yourself works even with the check itself off).
        EventBus.on<ChatEvent> { PartyModCheck.onChat(it) }
    }
}
