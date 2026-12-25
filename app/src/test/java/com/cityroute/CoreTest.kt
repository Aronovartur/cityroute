package com.cityroute

import com.cityroute.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class CoreTest {
    private val base = LatLon(43.0, -79.0)
    private fun at(x: Int, y: Int) = LatLon(base.lat + y * 0.001, base.lon + x * 0.0014)
    private fun node(x: Int, y: Int) = (y * 100 + x).toLong()

    private fun grid(n: Int, oneway: (Int) -> Boolean = { false }): RoadGraph {
        val segments = mutableListOf<Segment>()
        fun add(x1: Int, y1: Int, x2: Int, y2: Int) = segments.add(
            Segment(segments.size, node(x1, y1), node(x2, y2), listOf(at(x1, y1), at(x2, y2)), "s", oneway(segments.size)),
        )
        for (y in 0 until n) for (x in 0 until n) {
            if (x + 1 < n) add(x, y, x + 1, y)
            if (y + 1 < n) add(x, y, x, y + 1)
        }
        return RoadGraph(segments)
    }

    private fun check(route: Route, passes: Map<Int, Int>, start: Long) {
        assertEquals(start, route.steps.first().arc.from)
        assertEquals(start, route.steps.last().arc.to)
        route.steps.zipWithNext { a, b -> assertEquals(a.arc.to, b.arc.from) }
        for (s in route.steps) if (s.arc.segment.oneway) assertTrue(s.arc.forward)
        val plowed = route.steps.filter { it.plow }.groupingBy { it.arc.segment.id }.eachCount()
        for ((id, n) in passes) if (route.unreachable.none { it.id == id }) assertEquals(n, plowed[id] ?: 0)
    }

    @Test fun bothDirectionsNeedsNoExtraDriving() {
        val g = grid(5)
        val passes = g.segments.associate { it.id to 2 }
        val route = Router.solve(g, passes, node(2, 2))
        check(route, passes, node(2, 2))
        assertEquals(0.0, route.extraMetres, 0.001)
        for (i in 0 until route.steps.size) if (route.steps[i].arc.forward)
            assertTrue(route.steps.any { it.arc.segment == route.steps[i].arc.segment && !it.arc.forward })
    }

    @Test fun singlePassOnSquareBlockPlan() {
        val g = grid(3)
        val passes = g.segments.associate { it.id to 1 }
        val route = Router.solve(g, passes, node(0, 0))
        check(route, passes, node(0, 0))
        // Four odd corners: at best two extra blocks of the twelve, at worst a few more.
        assertTrue(route.extraMetres <= 500)
    }

    @Test fun splitBeatIsJoinedAndStartOutsideBeatWorks() {
        val g = grid(5)
        val passes = mapOf(0 to 2, g.segments.last().id to 2)
        val route = Router.solve(g, passes, node(4, 0))
        check(route, passes, node(4, 0))
    }

    @Test fun randomOneWaysAndPasses() {
        repeat(300) { seed ->
            val r = Random(seed)
            val g = grid(5) { r.nextInt(5) == 0 }
            val passes = g.segments.filter { r.nextBoolean() }.associate { it.id to r.nextInt(1, 4) }
            val start = node(r.nextInt(5), r.nextInt(5))
            val route = Router.solve(g, passes, start)
            if (route.steps.isNotEmpty()) try {
                check(route, passes, start)
            } catch (e: AssertionError) {
                throw AssertionError("seed $seed start $start: " + route.steps.joinToString { "${it.arc.from}>${it.arc.to}" }, e)
            }
        }
    }

    @Test fun overpassWaysSplitAtIntersections() {
        fun way(ids: String, coords: List<Pair<Double, Double>>, tags: String) =
            """{"type":"way","nodes":[$ids],"tags":{$tags},"geometry":[${coords.joinToString { """{"lat":${it.first},"lon":${it.second}}""" }}]}"""
        val json = """{"elements":[${way("1,2,3", listOf(0.0 to 0.0, 0.0 to 0.001, 0.0 to 0.002), "\"highway\":\"residential\",\"name\":\"Elm\"")},
            ${way("2,4", listOf(0.0 to 0.001, 0.001 to 0.001), "\"highway\":\"residential\",\"oneway\":\"-1\"")}]}"""
        val g = RoadGraph.fromOverpass(json)
        assertEquals(3, g.segments.size)
        assertEquals(4L, g.segments[2].a)
        assertTrue(g.segments[2].oneway)
    }

    @Test fun alignmentRoundTrips() {
        val pixels = listOf(Pixel(100.0, 100.0), Pixel(900.0, 120.0), Pixel(880.0, 700.0), Pixel(90.0, 690.0))
        fun place(p: Pixel) = LatLon(43.0 - p.y * 1e-5, -79.0 + p.x * 1e-5 / Geo.scale(43.0))
        for (n in listOf(2, 3, 4)) {
            val ref = Georeference.fit(pixels.take(n).map { Anchor(it, place(it)) })!!
            val probe = Pixel(500.0, 400.0)
            assertTrue("anchors=$n", Geo.distance(place(probe), ref.toPlace(probe)) < 1.5)
            assertEquals(probe.x, ref.toPixel(ref.toPlace(probe)).x, 0.01)
            assertEquals(probe.y, ref.toPixel(ref.toPlace(probe)).y, 0.01)
        }
        assertNull(Georeference.fit(List(2) { Anchor(pixels[0], base) }))
    }

    @Test fun highlightedStreetsAreSelected() {
        val g = grid(3)
        val w = 400; val h = 400
        fun pixel(l: LatLon) = Pixel(50 + (l.lon - base.lon) / 0.0014 * 150, 350 - (l.lat - base.lat) / 0.001 * 150)
        val ref = Georeference.fit(listOf(at(0, 0), at(2, 0), at(0, 2)).map { Anchor(pixel(it), it) })!!
        val image = IntArray(w * h) { -1 }
        // Paint the bottom row of streets magenta.
        for (y in 345..355) for (x in 45..355) image[y * w + x] = 0xFFE020C0.toInt()
        val mask = Mask.of(image, w, h, 0xFFE020C0.toInt(), 0.3f)
        val found = Matcher.match(g, mask, ref)
        val expected = g.segments.filter { it.points.all { p -> p.lat == base.lat } }.map { it.id }.toSet()
        assertEquals(expected, found)
    }

    @Test fun drivewaysAndStubsBesideTheHighlightAreLeftOut() {
        fun m(east: Int, north: Int) = LatLon(base.lat + north / 111320.0, base.lon + east / (111320.0 * Geo.scale(base.lat)))
        fun street(id: Int, x1: Int, y1: Int, x2: Int, y2: Int, minor: Boolean = false) =
            Segment(id, id * 2L, id * 2L + 1, listOf(m(x1, y1), m(x2, y2)), "s", false, minor)
        val g = RoadGraph(
            listOf(
                street(0, 0, 0, 200, 0),
                street(1, 100, 0, 100, 18), // short stub off the highlighted street
                street(2, 50, 0, 50, 30, minor = true), // driveway
                street(3, 60, 8, 90, 8, minor = true), // short lane right beside it
            ),
        )
        fun pixel(l: LatLon) = Pixel(
            50 + (l.lon - base.lon) * 111320.0 * Geo.scale(base.lat),
            100 - (l.lat - base.lat) * 111320.0,
        )
        val ref = Georeference.fit(listOf(m(0, 0), m(200, 0), m(0, 80)).map { Anchor(pixel(it), it) })!!
        val image = IntArray(300 * 150) { -1 }
        for (y in 96..104) for (x in 50..250) image[y * 300 + x] = 0xFFE020C0.toInt()
        val found = Matcher.match(g, Mask.of(image, 300, 150, 0xFFE020C0.toInt(), 0.3f), ref, slackMetres = 3.0)
        assertEquals(setOf(0), found)
    }

    @Test fun drivingTheRouteCompletesIt() {
        val g = grid(3)
        val passes = g.segments.associate { it.id to 2 }
        val route = Router.solve(g, passes, node(0, 0))
        val tracker = Tracker(route)
        for (step in route.steps) {
            var d = 0.0
            while (d < step.arc.segment.length) {
                tracker.update(Geo.pointAt(step.arc.points, d), step.arc.startBearing)
                d += 25
            }
        }
        assertEquals(1.0, tracker.plowProgress, 0.02)
        val again = Tracker(route).also { it.restore(tracker.encode()) }
        assertEquals(tracker.plowProgress, again.plowProgress, 0.0001)
    }

    @Test fun wrongWayDoesNotCount() {
        val g = grid(2)
        val route = Router.solve(g, mapOf(0 to 1), node(0, 0))
        val tracker = Tracker(route)
        val first = route.steps.first().arc
        tracker.update(Geo.pointAt(first.points, 40.0), (first.startBearing + 180) % 360)
        tracker.update(Geo.pointAt(first.points, 40.0), null)
        assertTrue(tracker.plowProgress < 0.001 || route.steps.any { !it.arc.forward })
    }

    @Test fun replanningKeepsDrivenStreets() {
        val g = grid(3)
        val first = Tracker(Router.solve(g, g.segments.associate { it.id to 2 }, node(0, 0)))
        for (step in first.route.steps.take(4)) {
            var d = 0.0
            while (d < step.arc.segment.length) {
                first.update(Geo.pointAt(step.arc.points, d), step.arc.startBearing)
                d += 20
            }
        }
        val next = Tracker(Router.solve(g, g.segments.drop(0).associate { it.id to 2 }, node(1, 1)))
        next.carryOver(first)
        assertEquals(first.plowProgress, next.plowProgress, 0.03)
    }

    @Test fun tractorIgnoresOneWayAndNeedsBothSides() {
        val roads = grid(3) { true }
        val sidewalks = VehicleType.TRACTOR.graph(roads)
        assertTrue(sidewalks.segments.all { !it.oneway && it.defaultPasses == 2 })
        assertTrue(VehicleType.CAR.graph(roads).segments.all { it.defaultPasses == 1 })
    }

    @Test fun carRoutesTurnAroundNoMoreOften() {
        var plain = 0
        var careful = 0
        for (seed in 0 until 30) {
            val r = Random(seed)
            val g = grid(5)
            val passes = g.segments.filter { r.nextInt(3) > 0 }.associate { it.id to 2 }
            val a = Router.solve(g, passes, node(0, 0))
            val b = Router.solve(g, passes, node(0, 0), avoidTurnArounds = true)
            check(b, passes, node(0, 0))
            assertTrue(Router.turnArounds(b.steps) <= Router.turnArounds(a.steps))
            plain += Router.turnArounds(a.steps)
            careful += Router.turnArounds(b.steps)
        }
        println("TURNAROUNDS $plain -> $careful")
    }

    @Test fun eachVehicleKeepsItsOwnListAndProgress() {
        val roads = grid(2) { true }
        // A save from before vehicles existed.
        val job = Job(JSONObject("""{"passes":{"0":1},"progress":30,"coverage":{}}"""))
        assertEquals(mapOf(0 to 2), job.passes(VehicleType.TRACTOR, VehicleType.TRACTOR.graph(roads)))
        assertFalse(job.shift(VehicleType.TRACTOR).has("progress"))
        job.setShift(VehicleType.TRACTOR, JSONObject().put("progress", 70))
        assertEquals(30, job.shift(VehicleType.CAR).getInt("progress"))
        assertEquals(70, job.shift(VehicleType.TRACTOR).getInt("progress"))
        assertEquals(100, Coverage.efficiency(1000.0, 1.0, 1200.0, VehicleType.CAR.allowance))
    }

    @Test fun cropCornersStayInsideThePicture() {
        val full = CropBox()
        assertEquals(CropBox.Grip.BOTTOM_RIGHT, full.grip(0.98f, 0.97f, 0.1f, 0.1f))
        assertEquals(CropBox.Grip.INSIDE, full.grip(0.5f, 0.5f, 0.1f, 0.1f))
        val cut = full.drag(CropBox.Grip.BOTTOM_RIGHT, -0.1f, -0.25f)
        assertEquals(CropBox(0f, 0f, 0.9f, 0.75f), cut)
        assertEquals(0.75f, cut.drag(CropBox.Grip.INSIDE, 0f, 2f).run { bottom - top }, 0.001f)
        assertEquals(0.1f, cut.drag(CropBox.Grip.TOP_LEFT, 5f, 0f).run { right - left }, 0.001f)
    }

    @Test fun typedIntersectionsAreUnderstood() {
        assertEquals("Main" to "First", Intersection.parse("Main Ave and First"))
        assertEquals("St Mary" to "Second", Intersection.parse("St. Mary Ave. & Second Avenue"))
        assertEquals("Memorial Park" to "Durant", Intersection.parse("Memorial Park / Durant"))
        assertEquals("Anderson" to "Sandhurst", Intersection.parse("Anderson at Sandhurst"))
        assertNull(Intersection.parse("Old Town"))
        val near = LatLon(43.0, -79.0)
        val twice = listOf(LatLon(43.01, -79.0), LatLon(43.0001, -79.0), LatLon(43.0003, -79.0))
        assertEquals(2, Intersection.distinct(twice, near).size)
    }

    @Test fun sloppyMatchingPointsAreCorrected() {
        val g = grid(5)
        val w = 600; val h = 600
        fun pixel(l: LatLon) = Pixel(100 + (l.lon - base.lon) / 0.0014 * 100, 500 - (l.lat - base.lat) / 0.001 * 100)
        // The beat is the left three columns of streets; draw it on the picture.
        val beat = g.segments.filter { s -> s.points.all { it.lon <= at(2, 0).lon + 1e-9 } }
        val image = IntArray(w * h) { -1 }
        for (s in beat) {
            val a = pixel(s.points[0]); val b = pixel(s.points[1])
            for (y in (minOf(a.y, b.y) - 2).toInt()..(maxOf(a.y, b.y) + 2).toInt())
                for (x in (minOf(a.x, b.x) - 2).toInt()..(maxOf(a.x, b.x) + 2).toInt()) image[y * w + x] = 0xFFE020C0.toInt()
        }
        val mask = Mask.of(image, w, h, 0xFFE020C0.toInt(), 0.3f)
        // Both matching points tapped about 20 m off.
        val rough = Georeference.fit(
            listOf(Anchor(pixel(at(0, 0)).let { Pixel(it.x + 18, it.y - 6) }, at(0, 0)),
                Anchor(pixel(at(4, 4)).let { Pixel(it.x + 14, it.y + 8) }, at(4, 4))),
        )!!
        val expected = beat.map { it.id }.toSet()
        assertNotEquals(expected, Matcher.match(g, mask, rough))
        val fine = Align.refine(g, mask, rough)
        assertEquals(expected, Matcher.match(g, mask, fine))
        assertTrue(Align.explained(g, mask, fine, expected) > 0.95)
    }
}
