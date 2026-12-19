package com.github.blazepack.dungeonroutes.util

import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

/** Runs callbacks on the client thread a number of ticks later. Driven by the module's tick. */
object Scheduler {
    private data class Task(val due: Int, val cb: () -> Unit, val id: Int)

    private val tasks = PriorityBlockingQueue(10, compareBy<Task>({ it.due }, { it.id }))
    private val tick = AtomicInteger(0)
    private val ids = AtomicInteger(0)

    @JvmOverloads
    fun scheduleTask(delay: Int = 1, cb: () -> Unit) {
        tasks.add(Task(tick.get() + delay, cb, ids.incrementAndGet()))
    }

    fun tick() {
        val now = tick.incrementAndGet()
        while (true) {
            val t = tasks.peek() ?: break
            if (t.due > now) break
            tasks.poll()
            t.cb()
        }
    }

    fun clear() = tasks.clear()
}
