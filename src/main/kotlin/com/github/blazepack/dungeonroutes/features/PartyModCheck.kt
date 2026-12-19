package com.github.blazepack.dungeonroutes.features

import com.github.synnerz.devonian.api.ChatUtils
import com.github.synnerz.devonian.api.Party
import com.github.synnerz.devonian.api.Scheduler
import com.github.synnerz.devonian.api.events.ChatChannelEvent
import com.github.synnerz.devonian.api.events.ChatEvent
import com.github.synnerz.devonian.commands.DevonianCommand
import com.github.synnerz.devonian.config.Categories
import com.github.synnerz.devonian.features.Feature
import kotlin.random.Random

/**
 * Tells the party leader whether players who join have Dungeon Routes, and can kick the ones who don't.
 *
 * How it knows: every copy of the mod says a short line in party chat when its player joins a party
 * ("[Routes] ✔ ..."), and answers when someone runs `/dv routes check`. If a joiner stays silent past the
 * wait time, they don't have the mod (or it is turned off).
 */
object PartyModCheck : Feature(
    "dungeonRoutesModCheck",
    "When someone joins your party, tells you if they have Dungeon Routes installed. Optionally kicks players who don't (only when you are party leader).",
    Categories.PARTY_FINDER,
    subcategory = "General",
    displayName = "Route Guide Mod Check",
    searchTags = setOf("kick", "mod check", "route", "party finder"),
) {
    private val SETTING_ANNOUNCE_SELF = addSwitch(
        "announceSelf",
        true,
        "Say a short line in party chat when you join a party so the leader's mod knows you have it. Turning this off makes you look like you don't have the mod.",
        "Let Others Detect My Mod",
    )
    private val SETTING_WARN = addSwitch(
        "warn",
        true,
        "Show a chat message when a joiner does or doesn't have the mod.",
        "Show Mod Check Result",
    )
    private val SETTING_AUTO_KICK = addSwitch(
        "autoKick",
        false,
        "Kick players who join without the mod. Only works when you are party leader.",
        "Auto Kick Players Without Mod",
    )
    private val SETTING_WAIT = addIntSlider(
        "waitSeconds",
        8,
        3, 30,
        "How long to wait for a joiner's mod to answer before deciding they don't have it.",
        "Wait Time (seconds)",
    )
    private val SETTING_EXPLAIN = addSwitch(
        "explainKick",
        true,
        "Say in party chat why the player is being kicked.",
        "Explain Kicks In Party Chat",
    )

    private const val VERSION = "1"
    private const val HELLO = "[Routes] ✔ using Dungeon Routes v$VERSION"
    private const val PING = "[Routes] mod check: reply if you have Dungeon Routes"

    private val pfJoinRegex = Regex("^Party Finder > (\\w{1,16}) joined the dungeon group! \\(\\w+ Level \\d+\\)$")
    private val partyJoinRegex = Regex("^(?:\\[[^]]+] )?(\\w{1,16}) joined the party\\.$")
    private val selfJoinedRegex = Regex("^You have joined (?:\\[[^]]+] )?(\\w{1,16})'s party!$")

    /** Players we know have the mod (lowercase names). */
    private val verified = mutableSetOf<String>()
    /** Joiners still waiting for an answer, with the generation of the check that started for them. */
    private val pending = mutableMapOf<String, Int>()
    private var generation = 0
    private var lastHello = 0L

    private fun selfName() = minecraft.player?.name?.string ?: ""

    fun hasMod(name: String) = name.lowercase() in verified

    private fun sayHello() {
        if (!SETTING_ANNOUNCE_SELF.get()) return
        val now = System.currentTimeMillis()
        if (now - lastHello < 4000) return
        lastHello = now
        ChatUtils.command("pc $HELLO")
    }

    private fun onJoiner(name: String) {
        if (name.equals(selfName(), ignoreCase = true)) {
            // We joined someone's group: tell their mod we have it.
            Scheduler.scheduleTask(30) { sayHello() }
            return
        }
        val key = name.lowercase()
        verified.remove(key)
        val gen = ++generation
        pending[key] = gen
        Scheduler.scheduleTask(SETTING_WAIT.get() * 20) { onTimeout(name, gen) }
    }

    private fun onTimeout(name: String, gen: Int) {
        val key = name.lowercase()
        if (pending[key] != gen) return
        pending.remove(key)
        if (!isEnabled()) return
        if (SETTING_WARN.get()) ChatUtils.sendMessage("&c✖ $name doesn't have Dungeon Routes", true)
        if (!SETTING_AUTO_KICK.get() || !Party.isLeader) return

        if (SETTING_EXPLAIN.get()) ChatUtils.command("pc Kicking $name: this party needs the Dungeon Routes mod")
        Scheduler.scheduleTask(if (SETTING_EXPLAIN.get()) 15 else 1) { ChatUtils.command("p kick $name") }
    }

    private fun onHello(name: String) {
        val key = name.lowercase()
        val wasPending = pending.remove(key) != null
        val isNew = verified.add(key)
        if (SETTING_WARN.get() && (wasPending || isNew)) ChatUtils.sendMessage("&a✔ $name has Dungeon Routes", true)
    }

    init {
        DevonianCommand.command.subcommand("routescheck") { _, _ ->
            if (!Party.inParty) {
                ChatUtils.sendMessage("&cYou're not in a party", true)
                return@subcommand 0
            }
            val names = Party.members.keys.mapNotNull { minecraft.connection?.getPlayerInfo(it)?.profile?.name }
                .filter { !it.equals(selfName(), ignoreCase = true) }
            names.forEach { onJoiner(it) }
            ChatUtils.command("pc $PING")
            ChatUtils.sendMessage("&bChecking ${names.size} party member(s) for Dungeon Routes…", true)
            1
        }
    }

    override fun initialize() {
        on<ChatEvent> { event ->
            val msg = event.message
            pfJoinRegex.matchEntire(msg)?.let { onJoiner(it.groupValues[1]); return@on }
            partyJoinRegex.matchEntire(msg)?.let { onJoiner(it.groupValues[1]); return@on }
            if (selfJoinedRegex.matches(msg)) Scheduler.scheduleTask(30) { sayHello() }
        }

        on<ChatChannelEvent.PartyChatEvent> { event ->
            if (event.name.equals(selfName(), ignoreCase = true)) return@on
            val text = event.userMessage
            when {
                text.startsWith("[Routes] ✔") -> onHello(event.name)
                text.startsWith(PING) -> Scheduler.scheduleTask(10 + Random.nextInt(40)) { lastHello = 0L; sayHello() }
            }
        }
    }
}
