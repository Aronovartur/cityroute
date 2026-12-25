package com.cityroute

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cityroute.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.roundToInt

enum class Screen { HOME, CROP, COLOR, ALIGN, REVIEW, START, DRIVE, FREE, RESULT, HELP }

/** How a finished (or abandoned) shift on a beat went. */
data class Result(val progress: Double, val drivenMetres: Double, val plannedMetres: Double, val score: Int?)

private const val MAX_SIDE = 1600

/** App state, shared by the screens and the tracking service. All writes happen on the main thread. */
object AppModel {
    var screen by mutableStateOf(Screen.HOME)
    var busy by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)

    /** The chosen picture before cropping, and the part of it being used. */
    var original by mutableStateOf<Bitmap?>(null)
    var crop by mutableStateOf(CropBox())
    private var applied: CropBox? = null
    var picture by mutableStateOf<Bitmap?>(null)
    var color by mutableStateOf<Int?>(null)
    var tolerance by mutableStateOf(0.35f)
    var mask by mutableStateOf<Mask?>(null)
    val anchors = mutableStateListOf<Anchor>()

    var graph by mutableStateOf<RoadGraph?>(null)
    val passes = mutableStateMapOf<Int, Int>()
    var startNode by mutableStateOf<Long?>(null)
    var route by mutableStateOf<Route?>(null)
    var tracker: Tracker? = null
    /** Progress of a route that was discarded to edit streets. */
    private var previous: Tracker? = null

    var vehicle by mutableStateOf(VehicleType.TRACTOR)
        private set
    /** Streets as downloaded; [graph] is these under the chosen vehicle's rules. */
    private var roads: RoadGraph? = null
    private lateinit var vehicleFile: File
    var tracking by mutableStateOf(false)
    var position by mutableStateOf<LatLon?>(null)
    var heading by mutableStateOf<Double?>(null)
    /** Line driven on the open beat, and the line for free drive without a beat. */
    val trail = Trail()
    val freeTrail = Trail()
    /** Whether GPS fixes belong to free drive without a beat. */
    var looseDrive = false
    /** How often each street of the open beat has been passed. */
    var coverage by mutableStateOf<Coverage?>(null)
        private set
    var result by mutableStateOf<Result?>(null)
        private set
    var resultFrom = Screen.DRIVE
        private set
    /** Set once the "beat complete" prompt has been answered. */
    var completionSeen by mutableStateOf(false)

    /** The open beat; null before a new one has streets. */
    var beatId by mutableStateOf<String?>(null)
    var beatName by mutableStateOf("")
        private set
    val beats = mutableStateListOf<Beat>()
    /** Bumped whenever driven progress changes, so the map redraws. */
    var revision by mutableIntStateOf(0)

    private lateinit var store: BeatStore
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var lastSave = 0L

    fun init(dir: File) {
        if (::store.isInitialized) return
        store = BeatStore(dir)
        store.migrate()
        vehicleFile = File(dir, "vehicle.txt")
        if (vehicleFile.exists()) {
            vehicle = VehicleType.entries.firstOrNull { it.name == vehicleFile.readText() } ?: VehicleType.TRACTOR
        }
        refreshBeats()
    }

    fun refreshBeats() {
        beats.clear()
        beats.addAll(store.list(vehicle))
    }

    /** Stop tracking first: the open beat is saved and closed. */
    fun selectVehicle(chosen: VehicleType) {
        if (chosen == vehicle) return
        close()
        vehicle = chosen
        vehicleFile.writeText(chosen.name)
        refreshBeats()
    }

    private fun <T> background(label: String, work: () -> T, done: (T) -> Unit) {
        busy = label
        worker.execute {
            val result = runCatching(work)
            main.post {
                busy = null
                result.onSuccess(done).onFailure { message = it.message ?: it.toString() }
            }
        }
    }

    /** Saves and forgets the open beat. */
    private fun close() {
        save()
        looseDrive = false
        coverage = null
        result = null
        completionSeen = false
        beatId = null
        beatName = ""
        graph = null
        roads = null
        passes.clear()
        startNode = null
        route = null
        tracker = null
        previous = null
        trail.clear()
    }

    fun newPicture(bitmap: Bitmap) {
        close()
        original = bitmap
        crop = CropBox()
        applied = null
        picture = null
        screen = Screen.CROP
    }

    fun applyCrop() {
        val whole = original ?: return
        // Going back and changing nothing keeps the color and matching points.
        if (crop != applied || picture == null) {
            val x = (crop.left * whole.width).toInt()
            val y = (crop.top * whole.height).toInt()
            val width = (crop.right * whole.width).toInt() - x
            val height = (crop.bottom * whole.height).toInt() - y
            var cut = Bitmap.createBitmap(whole, x, y, width, height)
            val side = maxOf(width, height)
            if (side > MAX_SIDE) cut = Bitmap.createScaledBitmap(cut, width * MAX_SIDE / side, height * MAX_SIDE / side, true)
            picture = cut
            applied = crop
            color = null
            mask = null
            anchors.clear()
        }
        screen = Screen.COLOR
    }

    fun buildMask() {
        val bitmap = picture ?: return
        val chosen = color ?: return
        val strength = tolerance
        background("Reading highlight…", {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            Mask.of(pixels, bitmap.width, bitmap.height, chosen, strength)
        }) { mask = it }
    }

    private data class Found(val json: String, val streets: RoadGraph, val selected: Set<Int>, val explained: Double)

    /** Downloads the streets around the highlight and selects the ones under it. */
    fun findStreets() {
        val found = mask ?: return
        val chosen = anchors.toList()
        val ref = Georeference.fit(chosen)
        if (ref == null) {
            message = "Those matching points are too close together. Pick spots far apart."
            return
        }
        background("Finding your streets…", {
            var left = found.width; var right = -1; var top = found.height; var bottom = -1
            for (y in 0 until found.height step 2) for (x in 0 until found.width step 2) if (found[x, y]) {
                left = minOf(left, x); right = maxOf(right, x)
                top = minOf(top, y); bottom = maxOf(bottom, y)
            }
            require(right >= 0) { "No highlighted pixels found. Go back and pick the highlight color." }
            val corners = listOf(left to top, right to top, left to bottom, right to bottom)
                .map { ref.toPlace(Pixel(it.first.toDouble(), it.second.toDouble())) }
            val south = corners.minOf { it.lat }; val north = corners.maxOf { it.lat }
            val west = corners.minOf { it.lon }; val east = corners.maxOf { it.lon }
            require(Geo.distance(LatLon(south, west), LatLon(north, east)) < 20000) {
                "That area is over 20 km across. Check the matching points."
            }
            // Extra margin so the route can drive around the outside of the beat.
            val dLat = 0.005
            val dLon = dLat / cos(Math.toRadians(south))
            val json = Overpass.download(LatLon(south - dLat, west - dLon), LatLon(north + dLat, east + dLon))
            val streets = RoadGraph.fromOverpass(json)
            // Tapped points are never exact, so settle the picture onto the real streets.
            val settled = Align.settle(streets, found, chosen) ?: ref
            val selected = Matcher.match(streets, found, settled)
            Found(json, streets, selected, Align.explained(streets, found, settled, selected))
        }) { (json, streets, selected, explained) ->
            stopRoute()
            previous = null
            trail.clear()
            val id = beatId ?: System.currentTimeMillis().toString().also {
                beatId = it
                beatName = "Beat " + SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date())
                store.rename(it, beatName)
            }
            store.write(store.streets(id), json)
            // Block numbers change with a new download, so older progress no longer applies.
            store.job(id).delete()
            roads = streets
            val ruled = vehicle.graph(streets)
            graph = ruled
            coverage = Coverage(ruled)
            completionSeen = false
            passes.clear()
            for (id in selected) passes[id] = ruled.segments[id].defaultPasses
            startNode = null
            screen = Screen.REVIEW
            if (selected.isEmpty()) message = "No streets matched. Check the matching points, or tap streets to add them."
            else if (explained < 0.88) {
                message = "Only ${(explained * 100).toInt()}% of your highlighted lines landed on a picked street. " +
                    "Go back and add matching points far apart, or crop closer to the map."
            }
            save()
        }
    }

    fun makeRoute() {
        val streets = graph ?: return
        val start = startNode ?: return
        // Coming back from the drive screen with nothing changed keeps the route and progress.
        if (route?.steps?.firstOrNull()?.arc?.from == start) {
            screen = Screen.DRIVE
            return
        }
        stopRoute()
        val wanted = HashMap(passes)
        val careful = vehicle.avoidsTurnArounds
        background("Planning route…", { Router.solve(streets, wanted, start, careful) }) {
            route = it
            tracker = Tracker(it).also { next -> previous?.let(next::carryOver) }
            revision++
            screen = Screen.DRIVE
            if (it.unreachable.isNotEmpty()) {
                message = "${it.unreachable.size} block(s) can't be reached and returned from (shown in red), " +
                    "usually a one-way street at the edge of the map."
            }
            save()
        }
    }

    fun stopRoute() {
        previous = tracker ?: previous
        route = null
        tracker = null
    }

    fun restartProgress() {
        val streets = graph ?: return
        tracker = route?.let { Tracker(it) }
        previous = null
        coverage = Coverage(streets)
        completionSeen = false
        trail.clear()
        revision++
        save()
    }

    fun onLocation(place: LatLon, bearing: Double?) {
        position = place
        if (bearing != null) heading = bearing
        if (looseDrive) {
            freeTrail.add(place)
        } else {
            val counted = coverage ?: return
            trail.add(place)
            counted.update(place, bearing)
            tracker?.update(place, bearing)
        }
        revision++
        if (System.currentTimeMillis() - lastSave > 10000) save()
    }

    fun onTrackingStopped() {
        tracking = false
        save()
        trail.cut()
        freeTrail.cut()
        coverage?.cut()
    }

    fun save() {
        lastSave = System.currentTimeMillis()
        if (looseDrive) store.write(store.freeTrail(null), freeTrail.toJson().toString())
        val id = beatId ?: return
        if (graph == null || !store.streets(id).exists()) return
        // Start from what is on disk so the other vehicle's progress is kept.
        val job = store.job(id).let { if (it.exists()) Job(JSONObject(it.readText())) else Job() }
        job.setPasses(vehicle, passes)
        (route?.steps?.firstOrNull()?.arc?.from ?: startNode)?.let { job.json.put("start", it) }
        val shift = JSONObject()
        // "covered" also records that a route was planned, so it is planned again on opening.
        tracker?.let { shift.put("covered", it.encode()) }
        coverage?.let {
            shift.put("coverage", it.toJson())
            shift.put("progress", (it.progress(passes) * 100).toInt())
        }
        shift.put("trail", trail.toJson())
        job.setShift(vehicle, shift)
        store.write(store.job(id), job.json.toString())
    }

    /** Scores the shift so far against the shortest planned way to do the whole beat. */
    fun finish() {
        val streets = graph ?: return
        val counted = coverage ?: return
        val wanted = HashMap(passes)
        val planned = route
        val driving = vehicle
        val start = startNode ?: counted.firstFix?.let { streets.nearestNode(it) } ?: streets.nodes.keys.first()
        val progress = counted.progress(wanted)
        val driven = counted.driven
        completionSeen = true
        if (screen != Screen.RESULT) resultFrom = screen
        save()
        background("Scoring…", {
            (planned ?: Router.solve(streets, wanted, start, driving.avoidsTurnArounds)).totalMetres
        }) { ideal ->
            result = Result(progress, driven, ideal, Coverage.efficiency(ideal, progress, driven, driving.allowance))
            screen = Screen.RESULT
        }
    }

    private class Loaded(
        val roads: RoadGraph,
        val streets: RoadGraph,
        val passes: Map<Int, Int>,
        val start: Long?,
        val route: Route?,
        val shift: JSONObject,
    )

    /** Opens a saved beat where it was left, or from the beginning when [startOver]. */
    fun open(id: String, startOver: Boolean = false, freeDrive: Boolean = false) {
        save()
        val driving = vehicle
        background("Opening beat…", {
            val downloaded = RoadGraph.fromOverpass(store.streets(id).readText())
            val streets = driving.graph(downloaded)
            val job = Job(JSONObject(store.job(id).readText()))
            val wanted = job.passes(driving, streets)
            val start = if (job.json.has("start")) job.json.getLong("start") else null
            val shift = job.shift(driving)
            val planned = if (start != null && shift.has("covered")) {
                Router.solve(streets, wanted, start, driving.avoidsTurnArounds)
            } else null
            Loaded(downloaded, streets, wanted, start, planned, shift)
        }) { loaded ->
            close()
            picture = null
            original = null
            beatId = id
            beatName = store.name(id)
            roads = loaded.roads
            graph = loaded.streets
            passes.putAll(loaded.passes)
            startNode = loaded.start
            route = loaded.route
            tracker = loaded.route?.let { r ->
                Tracker(r).also { if (!startOver) it.restore(loaded.shift.optString("covered")) }
            }
            coverage = Coverage(loaded.streets).also { c ->
                if (!startOver) loaded.shift.optJSONObject("coverage")?.let(c::load)
            }
            if (!startOver) trail.load(loaded.shift.optJSONArray("trail"))
            revision++
            screen = when {
                freeDrive -> Screen.FREE
                route != null -> Screen.DRIVE
                else -> Screen.REVIEW
            }
            save()
        }
    }

    fun rename(id: String, name: String) {
        if (name.isBlank()) return
        store.rename(id, name)
        if (id == beatId) beatName = store.name(id)
        refreshBeats()
    }

    fun delete(id: String) {
        if (id == beatId) {
            beatId = null
            close()
        }
        store.delete(id)
        refreshBeats()
    }

    /** Free drive with no beat: just the line behind the truck. */
    fun openFreeDrive() {
        close()
        val file = store.freeTrail(null)
        freeTrail.load(if (file.exists()) runCatching { JSONArray(file.readText()) }.getOrNull() else null)
        looseDrive = true
        revision++
        screen = Screen.FREE
    }

    fun clearFreeTrail() {
        freeTrail.clear()
        revision++
        save()
    }
}
