package com.github.blazepack.dungeonroutes.util

import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import org.slf4j.LoggerFactory

/**
 * Who is in your party and whether you lead it.
 *
 * With the Hypixel Mod API mod installed (most Skyblock players have it, Devonian uses it too) this asks
 * Hypixel directly. Without it, it follows the party messages in chat, which covers Party Finder groups.
 */
object Party {
    private val log = LoggerFactory.getLogger("dungeonroutes")

    var inParty = false
        private set
    var isLeader = false
        private set
    /** Party members' names (lowercase), not counting you. Filled from chat, or from Hypixel's party info. */
    val members = linkedSetOf<String>()

    class PartyLeaveEvent : Event

    private const val RANK = "(?:\\[[^]]+] )?"
    private val joinedOther = "^You have joined $RANK(\\w{1,16})'s party!$".toRegex()
    private val otherJoined = "^$RANK(\\w{1,16}) joined the party\\.$".toRegex()
    private val pfJoined = "^Party Finder > $RANK(\\w{1,16}) joined the dungeon group!.*$".toRegex()
    private val otherLeft = "^$RANK(\\w{1,16}) has (?:been removed from the party|left the party)\\.$".toRegex()
    private val otherKicked = "^$RANK(\\w{1,16}) was removed from your party because they disconnected\\.$".toRegex()
    private val kickedOffline = "^Kicked $RANK(\\w{1,16}) because they were offline\\.$".toRegex()
    private val transferred = "^The party was transferred to $RANK(\\w{1,16}) (?:by|because) .*$".toRegex()
    private val promotedLeader = "^$RANK\\w{1,16} has promoted $RANK(\\w{1,16}) to Party Leader$".toRegex()
    private val leftMessages = listOf(
        "^You left the party\\.$".toRegex(),
        "^$RANK\\w{1,16} has disbanded the party!$".toRegex(),
        "^The party was disbanded because .*$".toRegex(),
        "^You have been kicked from the party by .*$".toRegex(),
        "^You are not currently in a party\\.$".toRegex(),
    )

    private val selfName get() = Minecraft.getInstance().player?.name?.string ?: ""

    private fun leave() {
        val was = inParty
        inParty = false
        isLeader = false
        members.clear()
        if (was) PartyLeaveEvent().post()
    }

    fun initialize() {
        EventBus.on<ChatEvent> { event ->
            val msg = event.message
            if (leftMessages.any { it.matches(msg) }) return@on leave()
            joinedOther.matchEntire(msg)?.let {
                inParty = true
                isLeader = false
                members.clear()
                members.add(it.groupValues[1].lowercase())
                return@on
            }
            (otherJoined.matchEntire(msg) ?: pfJoined.matchEntire(msg))?.let {
                val name = it.groupValues[1]
                if (name.equals(selfName, true)) return@on
                if (!inParty) {
                    // Someone joined us, so we made this party.
                    inParty = true
                    isLeader = true
                }
                members.add(name.lowercase())
                return@on
            }
            (otherLeft.matchEntire(msg) ?: otherKicked.matchEntire(msg) ?: kickedOffline.matchEntire(msg))?.let {
                members.remove(it.groupValues[1].lowercase())
                return@on
            }
            (transferred.matchEntire(msg) ?: promotedLeader.matchEntire(msg))?.let {
                isLeader = it.groupValues[1].equals(selfName, true)
            }
        }
        EventBus.on<PartyChatEvent> { event ->
            // Anyone talking in party chat is in our party.
            if (!event.name.equals(selfName, true)) members.add(event.name.lowercase())
            inParty = true
        }

        if (FabricLoader.getInstance().isModLoaded("hypixel-mod-api")) {
            try {
                HypixelParty.register(::fromHypixel)
            } catch (e: Throwable) {
                log.warn("Dungeon Routes: couldn't use the Hypixel Mod API, following party chat instead", e)
            }
        }
        EventBus.on<ChatEvent> { event ->
            if (event.message.contains("party", ignoreCase = true)) HypixelParty.request()
        }
    }

    private fun fromHypixel(inParty: Boolean, leader: Boolean, names: List<String>) {
        Minecraft.getInstance().execute {
            if (!inParty) return@execute leave()
            this.inParty = true
            isLeader = leader
            members.clear()
            names.filter { !it.equals(selfName, true) }.forEach { members.add(it.lowercase()) }
        }
    }
}

/** Kept apart so nothing touches the Hypixel Mod API classes unless that mod is installed. */
private object HypixelParty {
    @Volatile
    private var registered = false
    private var lastRequest = 0L

    fun register(cb: (Boolean, Boolean, List<String>) -> Unit) {
        val api = net.hypixel.modapi.HypixelModAPI.getInstance()
        api.createHandler(net.hypixel.modapi.packet.impl.clientbound.ClientboundPartyInfoPacket::class.java) { p ->
            if (!p.isInParty) return@createHandler cb(false, false, emptyList())
            val self = Minecraft.getInstance().player?.uuid
            var leader = false
            val names = p.memberMap.mapNotNull { (uuid, member) ->
                if (uuid == self && member.role == net.hypixel.modapi.packet.impl.clientbound.ClientboundPartyInfoPacket.PartyRole.LEADER) leader = true
                Minecraft.getInstance().connection?.getPlayerInfo(uuid)?.profile?.name
            }
            cb(true, leader, names)
        }
        api.createHandler(net.hypixel.modapi.packet.impl.clientbound.ClientboundHelloPacket::class.java) { request(force = true) }
        registered = true
    }

    fun request(force: Boolean = false) {
        if (!registered) return
        val now = System.currentTimeMillis()
        if (!force && now - lastRequest < 3000) return
        lastRequest = now
        try {
            net.hypixel.modapi.HypixelModAPI.getInstance().sendPacket(net.hypixel.modapi.packet.impl.serverbound.ServerboundPartyInfoPacket())
        } catch (_: Throwable) {
        }
    }
}
