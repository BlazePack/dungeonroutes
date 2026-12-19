package com.github.blazepack.dungeonroutes.features

import com.github.synnerz.devonian.api.Scheduler
import org.slf4j.LoggerFactory

/**
 * Whether this copy of the module is the running one. Devonian's scheduler can't cancel tasks, so after a
 * live update the old module's pending tasks still fire; they check [active] and do nothing.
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
