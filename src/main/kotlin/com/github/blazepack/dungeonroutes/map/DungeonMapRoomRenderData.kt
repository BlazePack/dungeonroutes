// Copied from Devonian (GPL-3.0), github.com/Synnerz/devonian
package com.github.blazepack.dungeonroutes.map

import com.github.blazepack.dungeonroutes.dungeon.ComponentPosition
import com.github.blazepack.dungeonroutes.dungeon.DungeonRoom
import com.github.blazepack.dungeonroutes.dungeon.mapEnums.RoomTypes

class DungeonMapRoomRenderData(val room: DungeonRoom) {
    var predictedTypes: Pair<ComponentPosition, List<RoomTypes>>? = null
}