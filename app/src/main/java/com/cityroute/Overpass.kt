package com.cityroute

import com.cityroute.core.Intersection
import com.cityroute.core.LatLon
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Downloads the streets of a rectangle from OpenStreetMap. */
object Overpass {
    private val servers = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
    )

    fun download(southWest: LatLon, northEast: LatLon): String {
        val types = "motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|road|" +
            "motorway_link|trunk_link|primary_link|secondary_link|tertiary_link"
        val query = "[out:json][timeout:60];way[\"highway\"~\"^($types)$\"][\"area\"!=\"yes\"]" +
            "(${southWest.lat},${southWest.lon},${northEast.lat},${northEast.lon});out geom;"
        return ask(query)
    }

    /** Corners where the two named streets meet, nearest to [near] first. */
    fun corners(names: Pair<String, String>, near: LatLon): List<LatLon> {
        val found = JSONObject(ask(Intersection.query(names, near))).getJSONArray("elements")
        val points = (0 until found.length()).map { found.getJSONObject(it) }
            .map { LatLon(it.getDouble("lat"), it.getDouble("lon")) }
        return Intersection.distinct(points, near)
    }

    private fun ask(query: String): String {
        var failure: Exception? = null
        for (server in servers) {
            try {
                val c = URL(server).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 70000
                c.doOutput = true
                c.setRequestProperty("User-Agent", "CityRoute-Android/1.0")
                c.outputStream.use { it.write(("data=" + URLEncoder.encode(query, "UTF-8")).toByteArray()) }
                if (c.responseCode != 200) error("Street server replied ${c.responseCode}")
                val reply = c.inputStream.bufferedReader().use { it.readText() }
                // Overloaded servers can answer 200 with an error page or a partial result.
                if (!reply.trimStart().startsWith("{") || "runtime error" in reply) error("bad reply")
                return reply
            } catch (e: Exception) {
                failure = e
            }
        }
        throw IllegalStateException(
            "The street data servers are not answering. Try again in a few minutes. (${failure?.message})",
        )
    }
}
