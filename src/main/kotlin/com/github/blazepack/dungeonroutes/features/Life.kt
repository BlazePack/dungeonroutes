package com.github.blazepack.dungeonroutes.features

import com.github.blazepack.dungeonroutes.util.Scheduler
import org.slf4j.LoggerFactory

/**
 * Whether this copy of the module is the running one. After a live update the old module stops getting
 * ticks, but [active] also guards anything it scheduled.
 */
object Life {
    private val log = LoggerFactory.getLogger("dungeonroutes")

    @Volatile
    var active = false

    fun later(ticks: Int, block: () -> Unit) {
        Scheduler.scheduleTask(ticks) {
            if (!active) return@scheduleTask
            try {
                block()
            } catch (e: VirtualMachineError) {
                throw e
            } catch (e: Throwable) {
                log.error("Dungeon Routes: scheduled task failed", e)
            }
        }
    }
}
