// Copied from Devonian (GPL-3.0), github.com/Synnerz/devonian
package com.github.blazepack.dungeonroutes.render.text

import com.github.blazepack.dungeonroutes.render.text.StylizedTextHud.*

interface DataProvider {
    var x: Double
    var y: Double
    var scale: Float
    var anchor: Anchor
    var align: Align
    var shadow: Shadow
    var backdrop: Backdrop
}

class StaticProvider(
    override var x: Double,
    override var y: Double,
    override var scale: Float,
    override var anchor: Anchor,
    override var align: Align,
    override var shadow: Shadow,
    override var backdrop: Backdrop
) : DataProvider