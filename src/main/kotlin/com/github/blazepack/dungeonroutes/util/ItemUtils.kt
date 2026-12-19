package com.github.blazepack.dungeonroutes.util

import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack

object ItemUtils {
    /** Skyblock item id from the item's custom data, e.g. "SPIRIT_LEAP". */
    fun skyblockId(itemStack: ItemStack): String? {
        val tag = itemStack.get(DataComponents.CUSTOM_DATA)?.copyTag() ?: return null
        val id = tag.getString("id")
        if (id.isEmpty) return null
        return id.get()
    }
}
