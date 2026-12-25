package com.cityroute.core

import org.json.JSONObject

/** One block of street, intersection to intersection. One-way streets run a -> b. */
data class Segment(
    val id: Int,
    val a: Long,
    val b: Long,
    val points: List<LatLon>,
    val name: String,
    val oneway: Boolean,
    /** Alleys, parking aisles and private roads: avoided when only driving through. */
    val minor: Boolean = false,
) {
    val length = Geo.length(points)
    val defaultPasses get() = if (oneway) 1 else 2
}

/** A segment driven in one direction. */
data class Arc(val segment: Segment, val forward: Boolean) {
    val from get() = if (forward) segment.a else segment.b
    val to get() = if (forward) segment.b else segment.a
    val points get() = if (forward) segment.points else segment.points.asReversed()
    val startBearing get() = Geo.bearing(points[0], points[1])
    val endBearing get() = Geo.bearing(points[points.size - 2], points.last())
    val cost get() = segment.length * if (segment.minor) 3 else 1
}

class RoadGraph(val segments: List<Segment>) {
    val nodes: Map<Long, LatLon> = LinkedHashMap<Long, LatLon>().also {
        for (s in segments) {
            it[s.a] = s.points.first()
            it[s.b] = s.points.last()
        }
    }

    val out: Map<Long, List<Arc>> = LinkedHashMap<Long, MutableList<Arc>>().also {
        for (s in segments) {
            it.getOrPut(s.a) { mutableListOf() }.add(Arc(s, true))
            if (!s.oneway) it.getOrPut(s.b) { mutableListOf() }.add(Arc(s, false))
        }
    }

    fun nearestNode(p: LatLon): Long? = nodes.minByOrNull { Geo.distance(p, it.value) }?.key

    fun nearestSegment(p: LatLon, within: Double): Segment? {
        var best: Segment? = null
        var bestD = within
        for (s in segments) {
            val d = Tracker.snap(s.points, p).distance
            if (d < bestD) {
                best = s
                bestD = d
            }
        }
        return best
    }

    fun streetNames(node: Long) =
        segments.filter { it.a == node || it.b == node }.map { it.name }.filter { it.isNotEmpty() }.distinct()

    companion object {
        /** Parses an Overpass `out geom` reply, splitting ways where they meet. */
        fun fromOverpass(json: String): RoadGraph {
            val elements = JSONObject(json).getJSONArray("elements")
            val ways = (0 until elements.length()).map { elements.getJSONObject(it) }
                .filter { it.optString("type") == "way" }
            val uses = HashMap<Long, Int>()
            for (w in ways) {
                val ids = w.getJSONArray("nodes")
                for (i in 0 until ids.length()) uses.merge(ids.getLong(i), 1, Int::plus)
            }
            val segments = mutableListOf<Segment>()
            for (w in ways) {
                val tags = w.optJSONObject("tags") ?: JSONObject()
                val ids = w.getJSONArray("nodes")
                val geometry = w.getJSONArray("geometry")
                val direction = tags.optString("oneway")
                val oneway = direction in setOf("yes", "true", "1", "-1") ||
                    (direction != "no" && (tags.optString("junction") == "roundabout" ||
                        tags.optString("highway") == "motorway"))
                val minor = tags.optString("highway") == "service" ||
                    tags.optString("access") in setOf("private", "no")
                val name = tags.optString("name", tags.optString("ref"))
                var start = 0
                for (i in 1 until ids.length()) {
                    if (i < ids.length() - 1 && uses.getValue(ids.getLong(i)) < 2) continue
                    var points = (start..i).map {
                        val g = geometry.getJSONObject(it)
                        LatLon(g.getDouble("lat"), g.getDouble("lon"))
                    }
                    var a = ids.getLong(start)
                    var b = ids.getLong(i)
                    if (direction == "-1") {
                        points = points.reversed()
                        a = b.also { b = a }
                    }
                    segments.add(Segment(segments.size, a, b, points, name, oneway, minor))
                    start = i
                }
            }
            return RoadGraph(segments)
        }
    }
}
