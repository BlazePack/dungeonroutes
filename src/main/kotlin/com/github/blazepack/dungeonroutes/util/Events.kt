package com.github.blazepack.dungeonroutes.util

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import org.slf4j.LoggerFactory
import java.util.concurrent.CopyOnWriteArrayList

/*
 * A small event bus in the shape of Devonian's, so the code copied from Devonian can keep its
 * `EventBus.on<SomeEvent> { }.setEnabled(state)` style. Every event here is posted on the client thread.
 */

interface Event

abstract class CancellableEvent : Event {
    var cancelled = false
        private set

    fun cancel() {
        cancelled = true
    }
}

/** Posts the event; returns true if a listener cancelled it. */
fun Event.post(): Boolean = EventBus.post(this)

object EventBus {
    private val log = LoggerFactory.getLogger("dungeonroutes")

    class Listener<T : Event>(val type: Class<T>, val cb: (T) -> Unit) {
        @Volatile
        var enabled = true

        fun setEnabled(state: State<Boolean>) = apply {
            enabled = state.value
            state.listen { enabled = it }
        }

        fun remove() {
            listeners.remove(this)
        }
    }

    private val listeners = CopyOnWriteArrayList<Listener<*>>()

    /** Client ticks since the game started; Devonian counted server ticks, close enough for "a few ticks later". */
    @Volatile
    var ticks = 0
        private set

    fun serverTicks(@Suppress("UNUSED_PARAMETER") clientThread: Boolean = false): Int = ticks

    fun tick() {
        ticks++
    }

    inline fun <reified T : Event> on(noinline cb: (T) -> Unit): Listener<T> = add(Listener(T::class.java, cb))

    fun <T : Event> add(l: Listener<T>): Listener<T> = l.also { listeners.add(it) }

    fun post(event: Event): Boolean {
        for (l in listeners) {
            if (!l.enabled || !l.type.isInstance(event)) continue
            try {
                @Suppress("UNCHECKED_CAST")
                (l as Listener<Event>).cb(event)
            } catch (e: VirtualMachineError) {
                throw e
            } catch (e: Throwable) {
                log.error("Dungeon Routes: error in a {} listener", event.javaClass.simpleName, e)
            }
        }
        return (event as? CancellableEvent)?.cancelled ?: false
    }
}

abstract class MessageEvent(val message: String) : Event {
    fun matches(criteria: Regex): List<String>? {
        val m = criteria.matchEntire(message) ?: return null
        return m.groupValues.drop(1)
    }
}

class TickEvent(val minecraft: Minecraft, val ticks: Int) : Event
class WorldChangeEvent : Event
class AreaEvent(val area: String?) : Event
class RenderOverlayEvent(val ctx: GuiGraphicsExtractor) : Event

/** A packet, posted on the client thread right after the game has applied it. */
class PacketReceivedEvent(val packet: Packet<*>) : Event

open class ChatEvent(message: String, val text: Component) : MessageEvent(message)
class ActionbarEvent(message: String, val text: Component) : MessageEvent(message)
class TabUpdateEvent(message: String, val text: Component) : MessageEvent(message)
class ScoreboardEvent(message: String) : MessageEvent(message)

class PartyChatEvent(message: String, text: Component, val name: String, val userMessage: String) : ChatEvent(message, text) {
    fun matchesUserMessage(criteria: Regex): List<String>? {
        val m = criteria.matchEntire(userMessage) ?: return null
        return m.groupValues.drop(1)
    }

    companion object {
        private val partyChatRegex = "^Party > (?:\\[[^]]+] )?(?<name>\\w{1,16}): (?<msg>.+)$".toRegex()

        fun from(message: String, text: Component): PartyChatEvent? {
            val m = partyChatRegex.matchEntire(message) ?: return null
            return PartyChatEvent(message, text, m.groups["name"]?.value ?: "", m.groups["msg"]?.value ?: "")
        }
    }
}
