// Copied from Devonian (GPL-3.0), github.com/Synnerz/devonian
package com.github.blazepack.dungeonroutes.map

import com.github.blazepack.dungeonroutes.dungeon.DungeonDoor

data class DungeonMapRenderData(
    val rooms: List<DungeonMapRoomRenderData?>,
    val doors: List<DungeonDoor?>,
    val options: DungeonMapRenderOptions,
    val renderScale: Int,
)