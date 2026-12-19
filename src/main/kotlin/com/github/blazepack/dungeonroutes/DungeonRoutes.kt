package com.github.blazepack.dungeonroutes

import com.github.blazepack.dungeonroutes.features.PartyModCheck
import com.github.blazepack.dungeonroutes.features.RouteGuide
import com.github.blazepack.dungeonroutes.features.MapOverlay
import com.github.synnerz.devonian.Devonian
import net.fabricmc.api.ClientModInitializer
import org.slf4j.LoggerFactory

object DungeonRoutes : ClientModInitializer {
    private val logger = LoggerFactory.getLogger("dungeonroutes")

    override fun onInitializeClient() {
        logger.info("Dungeon Routes loaded")
    }

    /** Called from a mixin right before Devonian initialises its features, so ours show up in /dv. */
    fun preInit() {
        Devonian.addFeatureInstance(RouteGuide)
        Devonian.addFeatureInstance(MapOverlay)
        Devonian.addFeatureInstance(PartyModCheck)
    }
}
