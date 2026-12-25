package com.cityroute.core

import org.json.JSONArray

/** The line left behind the truck. Pauses and GPS gaps start a new piece instead of drawing across. */
class Trail {
    private val pieces = mutableListOf<MutableList<LatLon>>()
    private var open = false
    /** Where the truck has been, bucketed so earlier visits are quick to find. */
    private val visited = HashMap<Long, MutableList<Pair<LatLon, Double>>>()
    private val repeats = mutableListOf<MutableList<LatLon>>()
    private var repeating = false
    private var travelled = 0.0

    fun add(place: LatLon) {
        val last = pieces.lastOrNull()?.lastOrNull()
        val moved = if (last == null) 0.0 else Geo.distance(last, place)
        if (!open || last == null || moved > GAP) {
            pieces.add(mutableListOf(place))
            open = true
            repeating = false
            visit(place)
        } else if (moved > STEP) {
            pieces.last().add(place)
            // Fill between fixes so a fast truck leaves no holes to miss.
            val parts = (moved / STEP).toInt()
            var from: LatLon = last
            for (i in 1..parts) {
                val t = i.toDouble() / parts
                val next = LatLon(last.lat + (place.lat - last.lat) * t, last.lon + (place.lon - last.lon) * t)
                travelled += moved / parts
                if (visit(next)) {
                    if (!repeating) repeats.add(mutableListOf(from))
                    repeats.last().add(next)
                    repeating = true
                } else repeating = false
                from = next
            }
        }
    }

    /** Records [p] and reports whether the truck was here well before. */
    private fun visit(p: LatLon): Boolean {
        val x = Math.floor(p.lon * 111320 * Geo.scale(p.lat) / CELL).toLong()
        val y = Math.floor(p.lat * 111320 / CELL).toLong()
        var seen = false
        for (dx in -1L..1L) for (dy in -1L..1L) {
            if (visited[(x + dx) * 10_000_000 + (y + dy)].orEmpty()
                    .any { travelled - it.second > APART && Geo.distance(it.first, p) <= NEAR }) seen = true
        }
        visited.getOrPut(x * 10_000_000 + y) { mutableListOf() }.add(p to travelled)
        return seen
    }

    /** Stretches that have been passed at least twice. */
    fun repeated(): List<List<LatLon>> = repeats.map { it.toList() }

    /** Call when tracking stops. */
    fun cut() {
        open = false
        // A later visit after a pause counts however short the drive in between.
        travelled += APART + 1
    }

    fun clear() {
        pieces.clear()
        visited.clear()
        repeats.clear()
        open = false
    }

    fun lines(): List<List<LatLon>> = pieces.map { it.toList() }

    fun toJson() = JSONArray().also { all ->
        for (piece in pieces) all.put(JSONArray().also { a -> piece.forEach { a.put(it.lat); a.put(it.lon) } })
    }

    fun load(saved: JSONArray?) {
        clear()
        if (saved == null || saved.length() == 0) return
        // The first version saved one flat list.
        val all = if (saved.opt(0) is JSONArray) (0 until saved.length()).map { saved.getJSONArray(it) } else listOf(saved)
        for (a in all) {
            open = false
            for (i in 0 until a.length() step 2) add(LatLon(a.getDouble(i), a.getDouble(i + 1)))
            cut()
        }
    }

    private companion object {
        const val STEP = 5.0
        const val GAP = 150.0
        const val CELL = 20.0
        const val NEAR = 12.0
        const val APART = 60.0
    }
}
