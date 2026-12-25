package com.cityroute.core

import kotlin.math.abs
import kotlin.math.roundToInt

data class Instruction(val metres: Double, val text: String)

object Guidance {
    /** The next place the driver has to do something other than carry straight on. */
    fun next(route: Route, current: Int, position: LatLon?): Instruction? {
        val first = route.steps.getOrNull(current) ?: return null
        var metres = first.arc.segment.length
        if (position != null) {
            val snap = Tracker.snap(first.arc.points, position)
            if (snap.distance < 40) metres -= snap.along
        }
        var i = current
        while (i + 1 < route.steps.size) {
            val a = route.steps[i].arc
            val b = route.steps[i + 1].arc
            val turn = Geo.turn(a.endBearing, b.startBearing)
            val back = a.segment.id == b.segment.id && a.forward != b.forward
            val name = b.segment.name.ifEmpty { "unnamed road" }
            if (back || abs(turn) > 150) return Instruction(metres, "Turn around on $name")
            if (turn > 40) return Instruction(metres, "Turn right onto $name")
            if (turn < -40) return Instruction(metres, "Turn left onto $name")
            if (a.segment.name != b.segment.name) return Instruction(metres, "Continue onto $name")
            metres += b.segment.length
            i++
        }
        return Instruction(metres, "Finish")
    }

    fun distance(metres: Double) =
        if (metres < 995) "${(metres / 10).roundToInt() * 10} m" else "%.1f km".format(metres / 1000)
}
