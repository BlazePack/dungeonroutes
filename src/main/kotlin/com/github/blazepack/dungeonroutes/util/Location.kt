package com.github.blazepack.dungeonroutes.util

// Adapted from Devonian (GPL-3.0), github.com/Synnerz/devonian
object Location {
    private val areaRegex = "^(?:Area|Dungeon): ([\\w ']+)$".toRegex()
    var area: String? = null
        private set
    val stateArea = BasicState<String?>(null)

    fun stateInArea(vararg area: String?) = stateArea.map { area.contains(it) }

    fun changeArea(loc: String?) {
        val l = loc?.lowercase()
        if (area == l) return
        area = l
        AreaEvent(l).post()
        stateArea.value = l
    }

    fun initialize() {
        EventBus.on<TabUpdateEvent> { event ->
            val newArea = event.matches(areaRegex)?.getOrNull(0) ?: return@on
            changeArea(newArea)
        }
        EventBus.on<WorldChangeEvent> { changeArea(null) }
    }
}
