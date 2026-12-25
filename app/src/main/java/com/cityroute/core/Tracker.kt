package com.cityroute.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

data class Snap(val distance: Double, val along: Double, val bearing: Double)

/** Marks which parts of the route the truck has driven, from GPS fixes. */
class Tracker(val route: Route) {
    private val covered = route.steps.map { BooleanArray(ceil(it.arc.segment.length / BIN).toInt().coerceAtLeast(1)) }
    private var lastStep = -1
    private var lastAlong = 0.0

    /** First step not yet driven at or after the truck's position. */
    var current = 0
        private set

    fun done(step: Int) = covered[step].count { it } >= covered[step].size * 0.8

    val plowProgress: Double
        get() {
            var total = 0.0; var driven = 0.0
            route.steps.forEachIndexed { i, s ->
                if (s.plow) {
                    total += s.arc.segment.length
                    driven += s.arc.segment.length * if (done(i)) 1.0 else
                        covered[i].count { it }.toDouble() / covered[i].size
                }
            }
            return if (total == 0.0) 0.0 else driven / total
        }

    /** [heading] is null when the truck is not moving, which marks nothing. */
    fun update(position: LatLon, heading: Double?) {
        if (heading == null || route.steps.isEmpty()) return
        fun candidate(i: Int): Snap? {
            val snap = snap(route.steps[i].arc.points, position)
            return snap.takeIf { it.distance <= REACH && abs(Geo.turn(heading, it.bearing)) <= 60 }
        }
        // Follow the route first; fall back to anywhere if the driver went their own way.
        val ahead = (maxOf(0, current - 1)..minOf(route.steps.size - 1, current + 6))
        val pick = ahead.firstNotNullOfOrNull { i -> if (done(i)) null else candidate(i)?.let { i to it } }
            ?: lastStep.takeIf { it >= 0 }?.let { i -> candidate(i)?.let { i to it } }
            ?: route.steps.indices.filter { !done(it) }
                .mapNotNull { i -> candidate(i)?.let { i to it } }
                .minByOrNull { it.second.distance }
            ?: return
        val (step, snap) = pick
        val length = route.steps[step].arc.segment.length
        var from = snap.along - BIN / 2
        if (step == lastStep && snap.along - lastAlong in 0.0..MAX_GAP) from = lastAlong
        else if (step == lastStep + 1 && lastStep >= 0) {
            // Turned a corner between fixes: finish the old block and start the new one.
            val old = route.steps[lastStep].arc.segment.length
            if (old - lastAlong + snap.along <= MAX_GAP) {
                mark(lastStep, lastAlong, old)
                from = 0.0
            }
        }
        if (snap.along < REACH) from = 0.0
        mark(step, from, if (length - snap.along < REACH / 2) length else snap.along)
        lastStep = step
        lastAlong = snap.along
        current = step
        while (current < route.steps.size - 1 && done(current)) current++
    }

    private fun mark(step: Int, from: Double, to: Double) {
        val bins = covered[step]
        val size = route.steps[step].arc.segment.length / bins.size
        for (i in bins.indices) {
            val mid = (i + 0.5) * size
            if (mid >= from - 1 && mid <= to + 1) bins[i] = true
        }
    }

    /** Driven stretches, for drawing. */
    fun coveredLines(): List<List<LatLon>> = route.steps.indices.flatMap { i ->
        val bins = covered[i]
        val arc = route.steps[i].arc
        val size = arc.segment.length / bins.size
        val lines = mutableListOf<List<LatLon>>()
        var start = -1
        for (b in 0..bins.size) {
            if (b < bins.size && bins[b]) { if (start < 0) start = b }
            else if (start >= 0) {
                lines.add(slice(arc.points, start * size, b * size))
                start = -1
            }
        }
        lines
    }

    /** Keeps what was already driven when the route is re-planned on the same streets. */
    fun carryOver(old: Tracker) {
        val used = HashSet<Int>()
        route.steps.forEachIndexed { i, step ->
            val match = old.route.steps.indices.firstOrNull {
                val arc = old.route.steps[it].arc
                it !in used && arc.segment.id == step.arc.segment.id && arc.forward == step.arc.forward &&
                    old.covered[it].any { bin -> bin }
            } ?: return@forEachIndexed
            used.add(match)
            old.covered[match].copyInto(covered[i])
        }
        while (current < route.steps.size - 1 && done(current)) current++
    }

    /** Compact form for saving. */
    fun encode() = "$current;" + covered.joinToString(",") { c -> c.joinToString("") { if (it) "1" else "0" } }

    fun restore(saved: String) {
        val (at, bits) = saved.split(";", limit = 2).takeIf { it.size == 2 } ?: return
        val parts = bits.split(",")
        if (parts.size != covered.size) return
        parts.forEachIndexed { i, p -> if (p.length == covered[i].size) p.forEachIndexed { j, ch -> covered[i][j] = ch == '1' } }
        current = at.toIntOrNull()?.coerceIn(0, maxOf(0, route.steps.size - 1)) ?: 0
    }

    companion object {
        private const val BIN = 8.0
        private const val REACH = 18.0
        private const val MAX_GAP = 90.0

        fun snap(line: List<LatLon>, p: LatLon): Snap {
            val k = Geo.scale(p.lat) * 111320
            var best = Snap(Double.MAX_VALUE, 0.0, 0.0)
            var along = 0.0
            for (i in 0 until line.size - 1) {
                val ax = (line[i].lon - p.lon) * k; val ay = (line[i].lat - p.lat) * 111320
                val dx = (line[i + 1].lon - line[i].lon) * k; val dy = (line[i + 1].lat - line[i].lat) * 111320
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val d = hypot(ax + t * dx, ay + t * dy)
                val length = Geo.distance(line[i], line[i + 1])
                if (d < best.distance) best = Snap(d, along + t * length, Geo.bearing(line[i], line[i + 1]))
                along += length
            }
            return best
        }

        fun slice(line: List<LatLon>, from: Double, to: Double): List<LatLon> {
            val result = mutableListOf(Geo.pointAt(line, from))
            var along = 0.0
            for (i in 1 until line.size - 1) {
                along += Geo.distance(line[i - 1], line[i])
                if (along > from && along < to) result.add(line[i])
            }
            result.add(Geo.pointAt(line, to))
            return result
        }
    }
}
