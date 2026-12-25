package com.cityroute.core

/** What is being driven, which decides the rules for covering a beat. */
enum class VehicleType(
    val label: String,
    /** Extra driving, as a factor on the plan, that does not lower the efficiency score. */
    val allowance: Double,
    /** Plan to avoid turning around, for vehicles that do it badly. */
    val avoidsTurnArounds: Boolean,
) {
    /** Sidewalks: a pass for each side, and traffic direction does not apply. */
    TRACTOR("Tractor (sidewalks)", 1.0, false),
    /** Roads: one-way streets are obeyed and need one pass. */
    CAR("Car (roads)", 1.25, true);

    fun graph(roads: RoadGraph) =
        if (this == TRACTOR) RoadGraph(roads.segments.map { it.copy(oneway = false) }) else roads
}
