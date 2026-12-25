package com.cityroute.core

/** Finding a corner from two typed street names. */
object Intersection {
    private val separator = Regex("\\s*(?:&|/|@|\\+|,|\\band\\b|\\bat\\b)\\s*", RegexOption.IGNORE_CASE)
    private val kinds = setOf(
        "st", "street", "ave", "av", "avenue", "rd", "road", "blvd", "boulevard", "dr", "drive", "cres", "crescent",
        "ct", "court", "pl", "place", "ln", "lane", "way", "terr", "terrace", "pkwy", "parkway", "hwy", "highway",
    )

    /** "Main St and First" gives the two names; null if the text is not two streets. */
    fun parse(text: String): Pair<String, String>? {
        val names = text.split(separator).map { clean(it) }.filter { it.isNotEmpty() }
        return if (names.size == 2) names[0] to names[1] else null
    }

    /** Drops punctuation and a trailing "Ave", "Road" and so on, which are spelled many ways. */
    private fun clean(name: String): String {
        val words = name.replace(Regex("[^\\p{L}\\p{N}' -]"), " ").trim().split(Regex("\\s+"))
        return (if (words.size > 1 && words.last().lowercase() in kinds) words.dropLast(1) else words).joinToString(" ")
    }

    /** A pattern for the street server; "St Clair" also finds "St. Clair Avenue West". */
    private fun pattern(name: String) =
        "(^| )" + name.split(" ").joinToString(" ") { if (it.equals("st", true)) "$it[.]?" else it } + "($| )"

    /** Asks for the points shared by a way of each name within [km] of [near]. */
    fun query(names: Pair<String, String>, near: LatLon, km: Double = 6.0): String {
        // A rectangle is far quicker for the server than a circle.
        val dLat = km / 111.32
        val dLon = dLat / Geo.scale(near.lat)
        val box = "${near.lat - dLat},${near.lon - dLon},${near.lat + dLat},${near.lon + dLon}"
        fun ways(name: String) = "way[\"highway\"][\"name\"~\"${pattern(name)}\",i]"
        return "[out:json][timeout:30][bbox:$box];${ways(names.first)}->.a;${ways(names.second)}->.b;node(w.a)(w.b);out;"
    }

    /** Nearest first, with the several nodes of one wide junction counted once. */
    fun distinct(points: List<LatLon>, near: LatLon): List<LatLon> {
        val kept = mutableListOf<LatLon>()
        for (p in points.sortedBy { Geo.distance(it, near) }) if (kept.none { Geo.distance(it, p) < 80 }) kept.add(p)
        return kept
    }
}
