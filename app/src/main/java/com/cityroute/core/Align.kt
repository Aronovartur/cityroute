package com.cityroute.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Distance in pixels from every pixel to the nearest marked one (3-4 chamfer). */
class DistanceMap(val width: Int, val height: Int, marked: (Int, Int) -> Boolean) {
    private val d = IntArray(width * height)

    init {
        val far = 1 shl 28
        for (y in 0 until height) for (x in 0 until width) d[y * width + x] = if (marked(x, y)) 0 else far
        fun relax(i: Int, x: Int, y: Int, cost: Int) {
            if (x in 0 until width && y in 0 until height) d[i] = min(d[i], d[y * width + x] + cost)
        }
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            relax(i, x - 1, y, 3); relax(i, x, y - 1, 3); relax(i, x - 1, y - 1, 4); relax(i, x + 1, y - 1, 4)
        }
        for (y in height - 1 downTo 0) for (x in width - 1 downTo 0) {
            val i = y * width + x
            relax(i, x + 1, y, 3); relax(i, x, y + 1, 3); relax(i, x + 1, y + 1, 4); relax(i, x - 1, y + 1, 4)
        }
    }

    operator fun get(p: Pixel): Float {
        val x = p.x.toInt(); val y = p.y.toInt()
        return if (x in 0 until width && y in 0 until height) d[y * width + x] / 3f else Float.MAX_VALUE
    }
}

/**
 * Nudges a hand-made alignment until the real streets sit on the highlighted lines, so that
 * matching points tapped a little off do not lose streets.
 */
object Align {
    /**
     * Settles the picture from the tapped points. One badly placed point can warp a tilt
     * correction, so a flat fit is tried as well and the one that explains more wins.
     */
    fun settle(graph: RoadGraph, mask: Mask, anchors: List<Anchor>): Georeference? {
        val rough = listOfNotNull(
            Georeference.fit(anchors),
            if (anchors.size >= 4) Georeference.fit(anchors, tilt = false) else null,
        )
        return rough.map { refine(graph, mask, it) }
            .maxByOrNull { explained(graph, mask, it, Matcher.match(graph, mask, it)) }
    }

    fun refine(graph: RoadGraph, mask: Mask, rough: Georeference): Georeference {
        var left = mask.width; var right = -1; var top = mask.height; var bottom = -1
        for (y in 0 until mask.height step 2) for (x in 0 until mask.width step 2) if (mask[x, y]) {
            left = min(left, x); right = max(right, x); top = min(top, y); bottom = max(bottom, y)
        }
        if (right - left < 20 || bottom - top < 20) return rough

        val distance = DistanceMap(mask.width, mask.height) { x, y -> mask[x, y] }
        val perPixel = rough.metresPerPixel(Pixel((left + right) / 2.0, (top + bottom) / 2.0))
        // Streets within reach of the highlighted area.
        val samples = graph.segments.filter { !it.minor }.flatMap { s ->
            val n = max(2, ceil(s.length / 12).toInt())
            (0 until n).map { Geo.pointAt(s.points, s.length * (it + 0.5) / n) }
        }.filter {
            val p = rough.toPixel(it)
            p.x > left - 60 && p.x < right + 60 && p.y > top - 60 && p.y < bottom + 60
        }
        if (samples.size < 20) return rough

        val corners = listOf(
            Pixel(left.toDouble(), top.toDouble()), Pixel(right.toDouble(), top.toDouble()),
            Pixel(right.toDouble(), bottom.toDouble()), Pixel(left.toDouble(), bottom.toDouble()),
        )
        val places = corners.map { rough.toPlace(it) }
        fun build(shift: DoubleArray) = Georeference.fit(
            corners.mapIndexed { i, c -> Anchor(Pixel(c.x + shift[2 * i], c.y + shift[2 * i + 1]), places[i]) },
        )
        // [tight] pixels count in full, so either line of a double line satisfies a street between them.
        fun score(ref: Georeference, tight: Float): Double {
            var total = 0.0
            for (place in samples) {
                val d = distance[ref.toPixel(place)]
                if (d < tight * 3) total += if (d <= tight) 1.0 else (tight * 3 - d) / (tight * 2.0)
            }
            return total
        }

        val tight = (6 / perPixel).toFloat().coerceIn(2f, 8f)
        val limit = 90 / perPixel

        // Slide the whole picture around and remember the promising spots.
        val reach = (60 / perPixel).toInt()
        val step = max(2, reach / 14)
        val spots = mutableListOf<Pair<Double, DoubleArray>>()
        for (dx in -reach..reach step step) for (dy in -reach..reach step step) {
            val moved = DoubleArray(8) { if (it % 2 == 0) dx.toDouble() else dy.toDouble() }
            // A small preference for staying put breaks ties between look-alike positions.
            spots.add(score(build(moved) ?: continue, tight * 1.7f) - 0.03 * (dx * dx + dy * dy) * perPixel / 30 to moved)
        }
        val starts = mutableListOf<DoubleArray>()
        for ((_, moved) in spots.sortedByDescending { it.first }) {
            if (starts.none { abs(it[0] - moved[0]) < 3 * step && abs(it[1] - moved[1]) < 3 * step }) starts.add(moved)
            if (starts.size == STARTS) break
        }

        // Adjust the corners from each spot, and keep whichever accounts for most of the highlight.
        var chosen = rough
        var chosenFit = -1.0
        for (start in starts) {
            var shift = start
            for (width in listOf(tight * 1.6f, tight, tight * 0.7f)) {
                var best = score(build(shift) ?: break, width)
                for (size in listOf(16.0, 8.0, 4.0, 2.0, 1.0)) {
                    var improved = true
                    var rounds = 0
                    while (improved && rounds++ < 6) {
                        improved = false
                        // Move one corner, or a whole side, one way or the other.
                        for (group in GROUPS) for (axis in 0..1) for (sign in listOf(-1, 1)) {
                            val moved = shift.copyOf()
                            for (c in group) moved[2 * c + axis] = (moved[2 * c + axis] + sign * size).coerceIn(-limit, limit)
                            val s = score(build(moved) ?: continue, width)
                            if (s > best + 0.5) { best = s; shift = moved; improved = true }
                        }
                    }
                }
            }
            val candidate = build(shift) ?: continue
            val fit = explained(graph, mask, candidate, Matcher.match(graph, mask, candidate))
            if (fit > chosenFit) { chosenFit = fit; chosen = candidate }
        }
        return chosen
    }

    /** Share of the highlighted pixels that lie along one of the [picked] streets, 0..1. */
    fun explained(graph: RoadGraph, mask: Mask, ref: Georeference, picked: Set<Int>): Double {
        val drawn = BooleanArray(mask.width * mask.height)
        for (id in picked) {
            val s = graph.segments[id]
            val n = max(2, ceil(s.length / 2).toInt())
            for (i in 0..n) {
                val p = ref.toPixel(Geo.pointAt(s.points, s.length * i / n))
                if (p.x >= 0 && p.y >= 0 && p.x < mask.width && p.y < mask.height) {
                    drawn[p.y.toInt() * mask.width + p.x.toInt()] = true
                }
            }
        }
        val distance = DistanceMap(mask.width, mask.height) { x, y -> drawn[y * mask.width + x] }
        var on = 0; var near = 0
        for (y in 0 until mask.height step 2) for (x in 0 until mask.width step 2) if (mask[x, y]) {
            on++
            val p = Pixel(x.toDouble(), y.toDouble())
            if (distance[p] <= 14 / ref.metresPerPixel(p)) near++
        }
        return if (on == 0) 0.0 else near.toDouble() / on
    }

    private const val STARTS = 6

    private val GROUPS = listOf(
        listOf(0, 1, 2, 3), listOf(0), listOf(1), listOf(2), listOf(3),
        listOf(0, 3), listOf(1, 2), listOf(0, 1), listOf(2, 3),
    )
}
