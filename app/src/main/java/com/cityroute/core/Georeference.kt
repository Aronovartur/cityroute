package com.cityroute.core

import kotlin.math.abs
import kotlin.math.sqrt

data class Pixel(val x: Double, val y: Double)

/** A picture point and the same place on the map. */
data class Anchor(val pixel: Pixel, val place: LatLon)

/** 3x3 transform between picture pixels and the map. */
class Georeference private constructor(private val m: DoubleArray, private val origin: Point) {
    private val inverse = invert(m)

    fun toPlace(p: Pixel): LatLon {
        val (x, y) = apply(m, p.x, p.y)
        return Geo.unproject(Point(x + origin.x, y + origin.y))
    }

    fun toPixel(l: LatLon): Pixel {
        val w = Geo.project(l)
        val (x, y) = apply(inverse, w.x - origin.x, w.y - origin.y)
        return Pixel(x, y)
    }

    /** Ground metres covered by one pixel near [p]. */
    fun metresPerPixel(p: Pixel): Double {
        val a = toPlace(p)
        return (Geo.distance(a, toPlace(Pixel(p.x + 10, p.y))) +
            Geo.distance(a, toPlace(Pixel(p.x, p.y + 10)))) / 20
    }

    /** RMS mismatch of the anchors in metres. */
    fun error(anchors: List<Anchor>) =
        sqrt(anchors.sumOf { Geo.distance(toPlace(it.pixel), it.place).let { d -> d * d } } / anchors.size)

    companion object {
        /** 2-3 anchors: move, rotate and scale. 4 or more: also corrects camera tilt. */
        fun fit(anchors: List<Anchor>, tilt: Boolean = anchors.size >= 4): Georeference? {
            if (anchors.size < 2) return null
            val origin = Geo.project(anchors[0].place)
            val world = anchors.map { val w = Geo.project(it.place); Point(w.x - origin.x, w.y - origin.y) }
            val pixels = anchors.map { it.pixel }
            val m = (if (tilt) homography(pixels, world) else similarity(pixels, world)) ?: return null
            if (abs(det(m)) < 1e-12) return null
            return Georeference(m, origin)
        }

        private fun similarity(p: List<Pixel>, w: List<Point>): DoubleArray? {
            val mx = p.sumOf { it.x } / p.size
            val my = p.sumOf { -it.y } / p.size
            val wx = w.sumOf { it.x } / w.size
            val wy = w.sumOf { it.y } / w.size
            var re = 0.0; var im = 0.0; var norm = 0.0
            for (i in p.indices) {
                val x = p[i].x - mx; val y = -p[i].y - my
                val u = w[i].x - wx; val v = w[i].y - wy
                re += x * u + y * v
                im += x * v - y * u
                norm += x * x + y * y
            }
            if (norm < 100) return null
            val a = re / norm; val b = im / norm
            return doubleArrayOf(a, b, wx - a * mx + b * my, b, -a, wy - b * mx - a * my, 0.0, 0.0, 1.0)
        }

        private fun homography(p: List<Pixel>, w: List<Point>): DoubleArray? {
            // Scale both sides to about 1 so the normal equations stay well conditioned.
            val ps = p.maxOf { maxOf(abs(it.x), abs(it.y)) }.coerceAtLeast(1.0)
            val ws = w.maxOf { maxOf(abs(it.x), abs(it.y)) }.coerceAtLeast(1.0)
            val ata = Array(8) { DoubleArray(9) }
            for (i in p.indices) {
                val x = p[i].x / ps; val y = p[i].y / ps
                val u = w[i].x / ws; val v = w[i].y / ws
                for ((row, value) in listOf(
                    doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y) to u,
                    doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y) to v,
                )) for (r in 0 until 8) {
                    for (c in 0 until 8) ata[r][c] += row[r] * row[c]
                    ata[r][8] += row[r] * value
                }
            }
            val h = solve(ata) ?: return null
            return doubleArrayOf(
                h[0] * ws / ps, h[1] * ws / ps, h[2] * ws,
                h[3] * ws / ps, h[4] * ws / ps, h[5] * ws,
                h[6] / ps, h[7] / ps, 1.0,
            )
        }

        private fun solve(a: Array<DoubleArray>): DoubleArray? {
            val n = a.size
            for (c in 0 until n) {
                val pivot = (c until n).maxByOrNull { abs(a[it][c]) }!!
                if (abs(a[pivot][c]) < 1e-10) return null
                a[c] = a[pivot].also { a[pivot] = a[c] }
                for (r in 0 until n) if (r != c) {
                    val f = a[r][c] / a[c][c]
                    for (k in c..n) a[r][k] -= f * a[c][k]
                }
            }
            return DoubleArray(n) { a[it][n] / a[it][it] }
        }

        private fun apply(m: DoubleArray, x: Double, y: Double): Pair<Double, Double> {
            val w = m[6] * x + m[7] * y + m[8]
            return (m[0] * x + m[1] * y + m[2]) / w to (m[3] * x + m[4] * y + m[5]) / w
        }

        private fun det(m: DoubleArray) = m[0] * (m[4] * m[8] - m[5] * m[7]) -
            m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])

        private fun invert(m: DoubleArray): DoubleArray {
            val d = det(m)
            return doubleArrayOf(
                (m[4] * m[8] - m[5] * m[7]) / d, (m[2] * m[7] - m[1] * m[8]) / d, (m[1] * m[5] - m[2] * m[4]) / d,
                (m[5] * m[6] - m[3] * m[8]) / d, (m[0] * m[8] - m[2] * m[6]) / d, (m[2] * m[3] - m[0] * m[5]) / d,
                (m[3] * m[7] - m[4] * m[6]) / d, (m[1] * m[6] - m[0] * m[7]) / d, (m[0] * m[4] - m[1] * m[3]) / d,
            )
        }
    }
}
