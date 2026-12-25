package com.cityroute.core

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** How often each stretch of street has been driven, in either direction. Works with or without a route. */
class Coverage(private val graph: RoadGraph) {
    private class Cells(size: Int) {
        /** Passes per cell: one array for each direction. */
        val count = Array(2) { IntArray(size) }
        /** Odometer reading when each cell was last touched, so sitting on it is not another pass. */
        val touched = Array(2) { DoubleArray(size) { -1e9 } }
        fun total(i: Int) = count[0][i] + count[1][i]
    }

    private val cells = LinkedHashMap<Int, Cells>()

    /** Metres driven while tracking, including streets outside the beat. */
    var driven = 0.0
        private set
    var firstFix: LatLon? = null
        private set

    private var lastPlace: LatLon? = null
    private var lastSegment: Segment? = null
    private var lastForward = true
    private var lastAlong = 0.0

    private fun cells(s: Segment) = cells.getOrPut(s.id) { Cells(ceil(s.length / CELL).toInt().coerceAtLeast(1)) }

    /** Forgets the last position, so a pause is not counted as driving. */
    fun cut() {
        lastPlace = null
        lastSegment = null
    }

    /** [heading] is null when the truck is not moving, which counts nothing. */
    fun update(place: LatLon, heading: Double?) {
        if (heading == null) return
        if (firstFix == null) firstFix = place
        lastPlace?.let { val d = Geo.distance(it, place); if (d < 500) driven += d }
        lastPlace = place

        val previous = lastSegment
        var best: Segment? = null
        var bestSnap: Snap? = null
        var bestScore = Double.MAX_VALUE
        var bestForward = true
        for (s in graph.segments) {
            val first = s.points.first()
            // Cheap rejection of streets nowhere near.
            if (abs(first.lat - place.lat) * 111320 > s.length + REACH) continue
            val snap = Tracker.snap(s.points, place)
            if (snap.distance > REACH) continue
            val off = abs(Geo.turn(heading, snap.bearing))
            if (off > 60 && off < 120) continue
            val connected = previous != null && (s.a == previous.a || s.a == previous.b || s.b == previous.a || s.b == previous.b)
            val score = snap.distance - if (s.id == previous?.id) 6 else if (connected) 2 else 0
            if (score < bestScore) {
                best = s; bestSnap = snap; bestScore = score; bestForward = off <= 60
            }
        }
        val segment = best ?: run { lastSegment = null; return }
        val along = bestSnap!!.along
        val length = segment.length

        var from = along - 4
        var to = along + 4
        val advance = if (bestForward) along - lastAlong else lastAlong - along
        if (previous?.id == segment.id && lastForward == bestForward && advance in 0.0..MAX_GAP) {
            from = minOf(from, lastAlong); to = maxOf(to, lastAlong)
        } else if (previous != null && previous.id != segment.id) {
            // Turned a corner between fixes: finish the block just left.
            val left = if (lastForward) previous.length - lastAlong else lastAlong
            if (left <= 45) {
                if (lastForward) mark(previous, 0, lastAlong, previous.length) else mark(previous, 1, 0.0, lastAlong)
            }
        }
        // GPS rarely lands exactly on the ends of a block.
        if (bestForward) {
            if (along < REACH) from = 0.0
            if (length - along < REACH / 2) to = length
        } else {
            if (length - along < REACH) to = length
            if (along < REACH / 2) from = 0.0
        }
        mark(segment, if (bestForward) 0 else 1, from, to)
        lastSegment = segment
        lastForward = bestForward
        lastAlong = along
    }

    private fun mark(s: Segment, direction: Int, from: Double, to: Double) {
        val c = cells(s)
        val count = c.count[direction]
        val size = s.length / count.size
        for (i in count.indices) {
            val mid = (i + 0.5) * size
            if (mid < from - 1 || mid > to + 1) continue
            if (driven - c.touched[direction][i] > NEW_PASS) count[i]++
            c.touched[direction][i] = driven
        }
    }

    /** A block counts as finished once nearly all of it has had the required passes. */
    fun finished(segment: Int, required: Int): Boolean {
        val c = cells[segment] ?: return false
        val size = c.count[0].size
        return (0 until size).count { c.total(it) >= required } >= size * 0.85
    }

    /** Share of the required driving that is done, 0..1. [passes] is how many each block needs. */
    fun progress(passes: Map<Int, Int>): Double {
        var need = 0.0
        var done = 0.0
        for ((id, required) in passes) {
            if (required <= 0) continue
            val s = graph.segments[id]
            need += s.length * required
            val c = cells[id] ?: continue
            done += s.length * required * if (finished(id, required)) 1.0 else
                c.count[0].indices.sumOf { minOf(c.total(it), required) }.toDouble() / (required * c.count[0].size)
        }
        return if (need == 0.0) 0.0 else done / need
    }

    /** Stretches of beat streets with all their passes ([done]), or driven but still needing more. */
    fun lines(passes: Map<Int, Int>, done: Boolean): List<List<LatLon>> = passes.flatMap { (id, required) ->
        val c = cells[id]
        if (required <= 0 || c == null) return@flatMap emptyList()
        val s = graph.segments[id]
        if (finished(id, required)) return@flatMap if (done) listOf(s.points) else emptyList()
        val size = c.count[0].size
        val step = s.length / size
        val lines = mutableListOf<List<LatLon>>()
        var start = -1
        for (i in 0..size) {
            val wanted = i < size && c.total(i).let { if (done) it >= required else it in 1 until required }
            if (wanted) { if (start < 0) start = i }
            else if (start >= 0) {
                lines.add(Tracker.slice(s.points, start * step, i * step))
                start = -1
            }
        }
        lines
    }

    fun toJson() = JSONObject().also { o ->
        o.put("driven", driven)
        firstFix?.let { o.put("first", JSONArray().put(it.lat).put(it.lon)) }
        o.put("streets", JSONObject().also { all ->
            for ((id, c) in cells) all.put(
                id.toString(),
                JSONArray(c.count.map { d -> d.joinToString("") { it.coerceAtMost(9).toString() } }),
            )
        })
    }

    fun load(saved: JSONObject) {
        cells.clear()
        cut()
        driven = saved.optDouble("driven", 0.0)
        firstFix = saved.optJSONArray("first")?.let { LatLon(it.getDouble(0), it.getDouble(1)) }
        val streets = saved.optJSONObject("streets") ?: return
        for (key in streets.keys()) {
            val s = graph.segments.getOrNull(key.toInt()) ?: continue
            val c = cells(s)
            for (d in 0..1) {
                val text = streets.getJSONArray(key).getString(d)
                if (text.length != c.count[d].size) continue
                text.forEachIndexed { i, ch ->
                    c.count[d][i] = ch.digitToInt()
                    if (ch != '0') c.touched[d][i] = driven
                }
            }
        }
    }

    companion object {
        private const val CELL = 8.0
        private const val REACH = 18.0
        private const val MAX_GAP = 90.0
        private const val NEW_PASS = 80.0

        /**
         * 100 means the job was done in the planned distance; extra driving lowers it.
         * Null when too little has been driven to judge.
         */
        fun efficiency(plannedMetres: Double, progress: Double, drivenMetres: Double, allowance: Double = 1.0): Int? =
            if (drivenMetres < 50 || plannedMetres <= 0) null
            else (100 * plannedMetres * allowance * progress / drivenMetres).roundToInt().coerceIn(0, 100)
    }
}
