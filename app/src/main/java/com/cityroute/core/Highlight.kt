package com.cityroute.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Which pixels of the picture are the highlight colour. */
class Mask(val width: Int, val height: Int, private val on: BooleanArray) {
    operator fun get(x: Int, y: Int) = x in 0 until width && y in 0 until height && on[y * width + x]

    fun near(p: Pixel, radius: Int): Boolean {
        val cx = p.x.toInt(); val cy = p.y.toInt()
        for (dy in -radius..radius) for (dx in -radius..radius)
            if (dx * dx + dy * dy <= radius * radius && get(cx + dx, cy + dy)) return true
        return false
    }

    companion object {
        /** [tolerance] 0..1; [argb] is row-major pixels. */
        fun of(argb: IntArray, width: Int, height: Int, color: Int, tolerance: Float): Mask {
            val target = hsv(color)
            val on = BooleanArray(argb.size)
            val vivid = target[1] > 0.25f
            for (i in argb.indices) {
                val c = argb[i]
                on[i] = if (vivid) {
                    val h = hsv(c)
                    val dh = abs(h[0] - target[0]).let { min(it, 360 - it) }
                    dh <= 8 + 30 * tolerance && abs(h[1] - target[1]) <= 0.2f + 0.5f * tolerance &&
                        abs(h[2] - target[2]) <= 0.2f + 0.4f * tolerance
                } else {
                    // Grey or black highlights have no useful hue.
                    val limit = 20 + 80 * tolerance
                    abs((c shr 16 and 255) - (color shr 16 and 255)) <= limit &&
                        abs((c shr 8 and 255) - (color shr 8 and 255)) <= limit &&
                        abs((c and 255) - (color and 255)) <= limit
                }
            }
            return Mask(width, height, on)
        }

        private fun hsv(c: Int): FloatArray {
            val r = (c shr 16 and 255) / 255f
            val g = (c shr 8 and 255) / 255f
            val b = (c and 255) / 255f
            val hi = max(r, max(g, b))
            val d = hi - min(r, min(g, b))
            var h = when {
                d == 0f -> 0f
                hi == r -> 60 * ((g - b) / d)
                hi == g -> 60 * ((b - r) / d + 2)
                else -> 60 * ((r - g) / d + 4)
            }
            if (h < 0) h += 360
            return floatArrayOf(h, if (hi == 0f) 0f else d / hi, hi)
        }
    }
}

object Matcher {
    private const val END_MARGIN = 14.0
    private const val SHORT = 30.0
    private const val GAP = 70.0

    /** Streets that lie under the highlight for most of their length. */
    fun match(graph: RoadGraph, mask: Mask, ref: Georeference, slackMetres: Double = 9.0): Set<Int> =
        tidy(graph, under(graph, mask, ref, slackMetres))

    /**
     * Short blocks touch cross streets so much that the picture says little about them. Keep one only
     * where its street carries on at both ends, and fill such a gap when it was missed.
     */
    private fun tidy(graph: RoadGraph, found: Set<Int>): Set<Int> {
        val at = HashMap<Long, MutableList<Segment>>()
        for (s in graph.segments) {
            at.getOrPut(s.a) { mutableListOf() }.add(s)
            at.getOrPut(s.b) { mutableListOf() }.add(s)
        }
        fun carriesOn(s: Segment, node: Long) =
            s.name.isNotEmpty() && at.getValue(node).any { it.id != s.id && it.id in found && it.name == s.name }
        return graph.segments.filter { s ->
            val between = carriesOn(s, s.a) && carriesOn(s, s.b)
            when {
                s.length < SHORT -> between
                s.id in found -> true
                else -> s.length < GAP && !s.minor && between
            }
        }.map { it.id }.toSet()
    }

    private fun under(graph: RoadGraph, mask: Mask, ref: Georeference, slackMetres: Double): Set<Int> =
        graph.segments.filter { s ->
            val samples = max(4, ceil(s.length / 6).toInt())
            // Skip the ends, where a highlighted cross street bleeds into this one.
            val margin = minOf(END_MARGIN, s.length * 0.3)
            var hits = 0
            for (i in 0 until samples) {
                val p = ref.toPixel(Geo.pointAt(s.points, margin + (s.length - 2 * margin) * (i + 0.5) / samples))
                if (p.x < 0 || p.y < 0 || p.x >= mask.width || p.y >= mask.height) continue
                val radius = ceil(slackMetres / ref.metresPerPixel(p)).toInt().coerceIn(2, 40)
                if (mask.near(p, radius)) hits++
            }
            // Alleys and driveways hug real streets, so they need clearer evidence.
            if (s.minor) s.length >= 40 && hits >= samples * 0.9 else hits >= samples * 0.7
        }.map { it.id }.toSet()
}
