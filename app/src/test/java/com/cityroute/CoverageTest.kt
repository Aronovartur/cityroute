package com.cityroute

import com.cityroute.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CoverageTest {
    private fun at(east: Int, north: Int = 0) =
        LatLon(43.0 + north / 111320.0, -79.0 + east / (111320.0 * Geo.scale(43.0)))

    private fun street(oneway: Boolean = false) =
        RoadGraph(listOf(Segment(0, 1, 2, listOf(at(0), at(200)), "Elm", oneway)))

    private fun Coverage.drive(from: Int, to: Int) {
        val step = if (to > from) 10 else -10
        var x = from
        while (x != to + step) {
            update(at(x), if (to > from) 90.0 else 270.0)
            x += step
        }
    }

    @Test fun twoWayStreetNeedsTwoPasses() {
        val c = Coverage(street())
        val passes = mapOf(0 to 2)
        c.drive(0, 200)
        assertEquals(0.5, c.progress(passes), 0.02)
        assertTrue(c.lines(passes, done = true).isEmpty())
        assertEquals(1, c.lines(passes, done = false).size)
        c.drive(200, 0)
        assertEquals(1.0, c.progress(passes), 0.001)
        assertEquals(1, c.lines(passes, done = true).size)
        assertTrue(c.lines(passes, done = false).isEmpty())
    }

    @Test fun oneWayStreetIsDoneAfterOnePass() {
        val g = street(oneway = true)
        val c = Coverage(g)
        c.drive(0, 200)
        assertTrue(c.finished(0, g.segments[0].defaultPasses))
    }

    @Test fun sittingStillOrJitterIsNotASecondPass() {
        val c = Coverage(street())
        c.drive(0, 100)
        repeat(20) { c.update(at(100), 90.0); c.update(at(100), null) }
        assertFalse(c.finished(0, 2))
        assertTrue(c.lines(mapOf(0 to 2), done = true).isEmpty())
    }

    @Test fun progressSurvivesSaving() {
        val g = street()
        val c = Coverage(g)
        c.drive(0, 200)
        val copy = Coverage(g).also { it.load(JSONObject(c.toJson().toString())) }
        assertEquals(c.progress(mapOf(0 to 2)), copy.progress(mapOf(0 to 2)), 0.0001)
        assertEquals(c.driven, copy.driven, 0.01)
    }

    @Test fun efficiencyDropsWithExtraDriving() {
        assertEquals(100, Coverage.efficiency(1000.0, 1.0, 950.0))
        assertEquals(50, Coverage.efficiency(1000.0, 1.0, 2000.0))
        assertEquals(40, Coverage.efficiency(1000.0, 0.5, 1250.0))
        assertNull(Coverage.efficiency(1000.0, 0.0, 10.0))
    }

    @Test fun trailMarksOnlyGroundPassedTwice() {
        val trail = Trail()
        (0..30).forEach { trail.add(at(it * 10)) }
        assertTrue(trail.repeated().isEmpty())
        (29 downTo 15).forEach { trail.add(at(it * 10)) }
        val again = trail.repeated().flatten()
        assertTrue(Geo.length(again) in 60.0..160.0)
    }
}
