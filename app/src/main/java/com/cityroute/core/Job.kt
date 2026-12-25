package com.cityroute.core

import org.json.JSONObject

/**
 * What is saved for a beat. Each vehicle keeps its own street list and progress on the same streets.
 */
class Job(val json: JSONObject = JSONObject()) {
    private fun key(v: VehicleType) = if (v == VehicleType.CAR) "passes" else "sidewalks"

    /** Passes per block for [v]; a list not edited yet is taken from the other vehicle's streets. */
    fun passes(v: VehicleType, graph: RoadGraph): Map<Int, Int> {
        json.optJSONObject(key(v))?.let { saved ->
            return saved.keys().asSequence().associate { it.toInt() to saved.getInt(it) }
        }
        val other = VehicleType.entries.firstNotNullOfOrNull { json.optJSONObject(key(it)) } ?: return emptyMap()
        return other.keys().asSequence().associate { it.toInt() to graph.segments[it.toInt()].defaultPasses }
    }

    fun setPasses(v: VehicleType, passes: Map<Int, Int>) {
        json.put(key(v), JSONObject().also { o -> passes.forEach { (s, n) -> o.put(s.toString(), n) } })
    }

    /** Route, progress and line for [v]. */
    fun shift(v: VehicleType): JSONObject {
        json.optJSONObject("shifts")?.optJSONObject(v.name)?.let { return it }
        // Saves from before there were vehicles were made with road rules.
        val old = JSONObject()
        if (v == VehicleType.CAR && !json.has("shifts")) {
            for (name in listOf("covered", "coverage", "trail", "progress")) json.opt(name)?.let { old.put(name, it) }
        }
        return old
    }

    fun setShift(v: VehicleType, shift: JSONObject) {
        val all = json.optJSONObject("shifts") ?: JSONObject().also { all ->
            // Keep progress from before there were vehicles with the car.
            if (v != VehicleType.CAR) all.put(VehicleType.CAR.name, shift(VehicleType.CAR))
            json.put("shifts", all)
        }
        all.put(v.name, shift)
        for (name in listOf("covered", "coverage", "trail", "progress")) json.remove(name)
    }
}
