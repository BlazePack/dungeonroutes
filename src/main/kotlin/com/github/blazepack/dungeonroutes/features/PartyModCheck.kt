package com.github.blazepack.dungeonroutes.features

import com.github.synnerz.devonian.api.ChatUtils
import com.github.synnerz.devonian.api.Party
import com.github.synnerz.devonian.Devonian
import com.github.synnerz.devonian.api.events.ChatChannelEvent
import com.github.synnerz.devonian.api.events.ChatEvent
import com.github.blazepack.dungeonroutes.boot.ModCheckFeature
import kotlin.random.Random

/**
 * Tells the party leader whether players who join have Dungeon Routes, and can kick the ones who don't.
 *
 * How it knows: every copy of the mod says a short line in party chat when its player joins a party
 * ("[Routes] ✔ ..."), and answers when someone runs `/dv routes check`. If a joiner stays silent past the
 * wait time, they don't have the mod (or it is turned off).
 */
object PartyModCheck {
    private val F: ModCheckFeature get() = ModCheckFeature

    private const val VERSION = "1"
    private const val HELLO = "[Routes] ✔ using Dungeon Routes v$VERSION"
    private const val PING = "[Routes] mod check: reply if you have Dungeon Routes"

    private val pfJoinRegex = Regex("^Party Finder > (\\w{1,16}) joined the dungeon group! \\(\\w+ Level \\d+\\)$")
    private val partyJoinRegex = Regex("^(?:\\[[^]]+] )?(\\w{1,16}) joined the party\\.$")
    private val selfJoinedRegex = Regex("^You have joined (?:\\[[^]]+] )?(\\w{1,16})'s party!$")

    /** Players we know have the mod (lowercase names). */
    val verified = mutableSetOf<String>()
    /** Joiners still waiting for an answer, with the generation of the check that started for them. */
    private val pending = mutableMapOf<String, Int>()
    private var generation = 0
    private var lastHello = 0L

    private fun selfName() = Devonian.minecraft.player?.name?.string ?: ""

    fun hasMod(name: String) = name.lowercase() in verified

    private fun sayHello() {
        if (!F.SETTING_ANNOUNCE_SELF.get()) return
        val now = System.currentTimeMillis()
        if (now - lastHello < 4000) return
        lastHello = now
        ChatUtils.command("pc $HELLO")
    }

    private fun onJoiner(name: String) {
        if (name.equals(selfName(), ignoreCase = true)) {
            // We joined someone's group: tell their mod we have it.
            Life.later(30) { sayHello() }
            return
        }
        val key = name.lowercase()
        verified.remove(key)
        val gen = ++generation
        pending[key] = gen
        Life.later(F.SETTING_WAIT.get() * 20) { onTimeout(name, gen) }
    }

    private fun onTimeout(name: String, gen: Int) {
        val key = name.lowercase()
        if (pending[key] != gen) return
        pending.remove(key)
        if (!F.isEnabled()) return
        if (F.SETTING_WARN.get()) ChatUtils.sendMessage("&c✖ $name doesn't have Dungeon Routes", true)
        if (!F.SETTING_AUTO_KICK.get() || !Party.isLeader) return

        if (F.SETTING_EXPLAIN.get()) ChatUtils.command("pc Kicking $name: this party needs the Dungeon Routes mod")
        Life.later(if (F.SETTING_EXPLAIN.get()) 15 else 1) { ChatUtils.command("p kick $name") }
    }

    private fun onHello(name: String) {
        val key = name.lowercase()
        val wasPending = pending.remove(key) != null
        val isNew = verified.add(key)
        if (F.SETTING_WARN.get() && (wasPending || isNew)) ChatUtils.sendMessage("&a✔ $name has Dungeon Routes", true)
    }

    /** `/dv routescheck` and `/dungeonroutes check`: ask everyone in the party whether they have the mod. */
    fun checkParty(): Int {
        if (!Party.inParty) {
            ChatUtils.sendMessage("&cYou're not in a party", true)
            return 0
        }
        val names = Party.members.keys.mapNotNull { Devonian.minecraft.connection?.getPlayerInfo(it)?.profile?.name }
            .filter { !it.equals(selfName(), ignoreCase = true) }
        names.forEach { onJoiner(it) }
        ChatUtils.command("pc $PING")
        ChatUtils.sendMessage("&bChecking ${names.size} party member(s) for Dungeon Routes…", true)
        return 1
    }

    fun onEvent(event: Any) {
        when (event) {
            is ChatEvent -> {
                val msg = event.message
                pfJoinRegex.matchEntire(msg)?.let { onJoiner(it.groupValues[1]); return }
                partyJoinRegex.matchEntire(msg)?.let { onJoiner(it.groupValues[1]); return }
                if (selfJoinedRegex.matches(msg)) Life.later(30) { sayHello() }
            }
            is ChatChannelEvent.PartyChatEvent -> {
                if (event.name.equals(selfName(), ignoreCase = true)) return
                val text = event.userMessage
                when {
                    text.startsWith("[Routes] ✔") -> onHello(event.name)
                    text.startsWith(PING) -> Life.later(10 + Random.nextInt(40)) { lastHello = 0L; sayHello() }
                }
            }
        }
    }
}
