package com.cityroute.core

import kotlin.math.*

data class LatLon(val lat: Double, val lon: Double)

/** Web Mercator metres; [scale] converts them to ground metres at a latitude. */
data class Point(val x: Double, val y: Double)

object Geo {
    private const val R = 6378137.0

    fun project(p: LatLon) = Point(
        R * Math.toRadians(p.lon),
        R * ln(tan(Math.PI / 4 + Math.toRadians(p.lat) / 2)),
    )

    fun unproject(p: Point) = LatLon(
        Math.toDegrees(2 * atan(exp(p.y / R)) - Math.PI / 2),
        Math.toDegrees(p.x / R),
    )

    fun scale(lat: Double) = cos(Math.toRadians(lat))

    fun distance(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon) * cos(Math.toRadians((a.lat + b.lat) / 2))
        return R * sqrt(dLat * dLat + dLon * dLon)
    }

    /** Compass bearing in degrees, 0 = north, clockwise. */
    fun bearing(a: LatLon, b: LatLon): Double {
        val dy = b.lat - a.lat
        val dx = (b.lon - a.lon) * cos(Math.toRadians(a.lat))
        return (Math.toDegrees(atan2(dx, dy)) + 360) % 360
    }

    /** Signed turn from heading [from] to [to] in (-180, 180]; positive is right. */
    fun turn(from: Double, to: Double): Double {
        var d = (to - from) % 360
        if (d > 180) d -= 360
        if (d <= -180) d += 360
        return d
    }

    fun length(line: List<LatLon>) = line.zipWithNext { a, b -> distance(a, b) }.sum()

    /** Point [along] metres down the polyline. */
    fun pointAt(line: List<LatLon>, along: Double): LatLon {
        var left = along
        for (i in 0 until line.size - 1) {
            val d = distance(line[i], line[i + 1])
            if (left <= d && d > 0) {
                val t = (left / d).coerceAtLeast(0.0)
                return LatLon(
                    line[i].lat + (line[i + 1].lat - line[i].lat) * t,
                    line[i].lon + (line[i + 1].lon - line[i].lon) * t,
                )
            }
            left -= d
        }
        return line.last()
    }
}
