package com.cityroute

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cityroute.core.*

private const val GREY = "#8A8A8A"
private const val ORANGE = "#EF6C00"
private const val RED = "#C62828"
private const val BLUE = "#1565C0"
private const val GREEN = "#2E7D32"
const val DONE_PURPLE = "#8E24AA"
private const val TEAL = "#00838F"

/** Beat streets coloured by how many times they have been passed. */
fun coverageLayers(graph: RoadGraph, passes: Map<Int, Int>, counted: Coverage): List<Lines> = listOf(
    Lines("beat", ORANGE, 5f, passes.keys.map { graph.segments[it].points }),
    Lines("once", GREEN, 7f, counted.lines(passes, done = false)),
    Lines("done", DONE_PURPLE, 8f, counted.lines(passes, done = true)),
)

fun percentText(progress: Double) = (progress * 100).toInt().let { "$it% done  •  ${100 - it}% left" }

/** Offers the results once every street has had its passes. */
@Composable
private fun CompletionPrompt(progress: Double) {
    val context = LocalContext.current
    if (progress < 0.999 || AppModel.completionSeen) return
    AlertDialog(
        onDismissRequest = { AppModel.completionSeen = true },
        title = { Text("Beat complete") },
        text = { Text("Every street has had its passes.") },
        confirmButton = { TextButton({ stopTracking(context); AppModel.finish() }) { Text("See results") } },
        dismissButton = { TextButton({ AppModel.completionSeen = true }) { Text("Keep driving") } },
    )
}

private fun selectionLayers(graph: RoadGraph, passes: Map<Int, Int>): List<Lines> {
    fun of(id: String, color: String, width: Float, test: (Int) -> Boolean) =
        Lines(id, color, width, graph.segments.filter { test(passes[it.id] ?: 0) }.map { it.points })
    return listOf(
        of("off", GREY, 2f) { it == 0 },
        of("one", TEAL, 6f) { it == 1 },
        of("two", ORANGE, 6f) { it == 2 },
        of("many", RED, 7f) { it > 2 },
    )
}

fun beatPoints(graph: RoadGraph, passes: Map<Int, Int>): List<LatLon> =
    graph.segments.filter { (passes[it.id] ?: 0) > 0 }.ifEmpty { graph.segments }.flatMap { it.points }

private fun km(metres: Double) = "%.1f km".format(metres / 1000)

@Composable
fun ReviewScreen() {
    val graph = AppModel.graph ?: return
    val passes = AppModel.passes
    var picked by remember { mutableStateOf<Segment?>(null) }
    var wholeStreet by remember { mutableStateOf(false) }
    val camera = remember(graph) { Camera(graph, fit = beatPoints(graph, passes)) }
    val snapshot = passes.toMap()
    val layers = remember(graph, snapshot) { selectionLayers(graph, snapshot) } +
        Lines("picked", BLUE, 9f, listOfNotNull(picked?.points))

    var renaming by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 12.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(AppModel.beatName, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton({ renaming = true }) { Text("Rename") }
        }
        val sidewalks = AppModel.vehicle == VehicleType.TRACTOR
        Text(
            if (sidewalks) "Sidewalks: orange = both sides, teal = one side, gray = not yours. Tap to change."
            else "Roads: orange = 2 passes (one each way), teal = 1, gray = not yours. Tap to change.",
            Modifier.padding(12.dp),
        )
        if (picked == null) Tip("review", "Check the edges of your beat. Tap a street to add it, remove it or change its passes.")
        MapPane(Modifier.weight(1f).fillMaxWidth(), layers, emptyList(), camera) {
            picked = graph.nearestSegment(it, 30.0)
        }
        picked?.let { segment ->
            Column(Modifier.padding(horizontal = 12.dp)) {
                Text(
                    segment.name.ifEmpty { "Unnamed road" } + if (segment.oneway) " (one-way)" else "",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (segment.name.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(wholeStreet, { wholeStreet = it })
                    Text("Change every block of this street")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val choices = if (AppModel.vehicle == VehicleType.TRACTOR) {
                        listOf("Not mine" to 0, "One side" to 1, "Both sides" to 2)
                    } else listOf("Not mine" to 0, "1 pass" to 1, "2" to 2, "4" to 4)
                    for ((label, n) in choices) {
                        val apply = {
                            val targets = if (wholeStreet && segment.name.isNotEmpty()) {
                                graph.segments.filter { it.name == segment.name }
                            } else listOf(segment)
                            // Changing a whole street only removes or re-counts blocks already in the beat,
                            // unless the tapped block itself is being added.
                            val adding = (passes[segment.id] ?: 0) == 0
                            for (t in targets) {
                                if (n == 0) passes.remove(t.id)
                                else if (adding || t.id in passes) passes[t.id] = n
                            }
                            AppModel.stopRoute()
                            AppModel.save()
                            picked = null
                        }
                        if ((passes[segment.id] ?: 0) == n) Button(apply) { Text(label) }
                        else OutlinedButton(apply) { Text(label) }
                    }
                }
            }
        }
        Button(
            { AppModel.screen = Screen.START },
            Modifier.fillMaxWidth().padding(12.dp),
            enabled = passes.isNotEmpty(),
        ) { Text("Next: choose start (${passes.size} blocks)") }
    }
    val id = AppModel.beatId
    if (renaming && id != null) NameDialog(AppModel.beatName, { renaming = false }) { AppModel.rename(id, it) }
}

@Composable
fun StartScreen() {
    val graph = AppModel.graph ?: return
    val start = AppModel.startNode
    val snapshot = AppModel.passes.toMap()
    val camera = remember(graph) { Camera(graph, fit = beatPoints(graph, snapshot)) }
    val layers = remember(graph, snapshot) { selectionLayers(graph, snapshot) }
    Column(Modifier.fillMaxSize()) {
        Text("Tap the intersection where your beat starts.", Modifier.padding(12.dp))
        MapPane(
            Modifier.weight(1f).fillMaxWidth(), layers,
            listOf(Dots("start", BLUE, 10f, listOfNotNull(start?.let { graph.nodes[it] }))), camera,
        ) { AppModel.startNode = graph.nearestNode(it) }
        start?.let {
            Text(
                "Start: " + graph.streetNames(it).joinToString(" & ").ifEmpty { "unnamed corner" },
                Modifier.padding(horizontal = 12.dp),
            )
        }
        Button(
            { AppModel.makeRoute() },
            Modifier.fillMaxWidth().padding(12.dp),
            enabled = start != null,
        ) { Text("Plan route") }
    }
}

@Composable
fun DriveScreen() {
    val graph = AppModel.graph ?: return
    val route = AppModel.route
    val tracker = AppModel.tracker
    if (route == null || tracker == null) {
        LaunchedEffect(Unit) { AppModel.screen = Screen.START }
        return
    }
    val context = LocalContext.current
    var follow by remember { mutableStateOf(false) }
    var confirmRestart by remember { mutableStateOf(false) }
    val revision = AppModel.revision
    val current = remember(revision, tracker) { tracker.current }
    val position = AppModel.position

    val startTracking = trackingStarter { follow = true }

    val counted = AppModel.coverage ?: return
    val passes = AppModel.passes.toMap()
    val progress = remember(revision, counted, passes) { counted.progress(passes) }
    val colored = remember(revision, counted, passes) { coverageLayers(graph, passes, counted) }
    val ahead = remember(current, route) {
        route.steps.drop(current).take(3).map { it.arc.points }
    }
    val layers = listOf(
        Lines("streets", GREY, 1.5f, remember(graph) { graph.segments.map { it.points } }),
        Lines("unreachable", RED, 6f, remember(route) { route.unreachable.map { it.points } }),
        Lines("trail", "#212121", 2f, remember(revision) { AppModel.trail.lines() }),
    ) + colored + Lines("ahead", BLUE, 4f, ahead, arrows = true)
    val dots = listOf(
        Dots("corner", "#FFFFFF", 5f, listOfNotNull(route.steps.getOrNull(current)?.arc?.points?.last())),
    )
    val camera = if (follow && position != null) {
        Camera(revision to position, position, 16.5, AppModel.heading, keepZoomAbove = 14.0)
    } else {
        remember(route, follow) { Camera(route to "overview", fit = route.steps.flatMap { it.arc.points }) }
    }

    Column(Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                val next = Guidance.next(route, current, position)
                Text(
                    next?.let { "In ${Guidance.distance(it.metres)}: ${it.text}" } ?: "Nothing to plow.",
                    style = MaterialTheme.typography.headlineSmall,
                )
                val through = route.steps.getOrNull(current)?.plow == false
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(percentText(progress), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton({ stopTracking(context); AppModel.finish() }) { Text("Finish") }
                }
                Text(
                    "${AppModel.vehicle.label}: route ${km(route.totalMetres)}, ${km(route.extraMetres)} repeat" +
                        if (through) "  •  drive-through now" else "",
                )
            }
        }
        Tip("drive", "Press Start driving before you move. Green needs another pass, purple is done. Do not touch the screen while moving.")
        MapPane(Modifier.weight(1f).fillMaxWidth(), layers, dots, camera, vehicle())
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({
                if (AppModel.tracking) stopTracking(context) else startTracking()
            }, Modifier.weight(1f)) { Text(if (AppModel.tracking) "Pause" else "Start driving") }
            OutlinedButton({ follow = !follow }) { Text(if (follow) "Overview" else "Follow") }
            OutlinedButton({ confirmRestart = true }) { Text("Reset") }
        }
    }
    CompletionPrompt(progress)
    if (confirmRestart) AlertDialog(
        onDismissRequest = { confirmRestart = false },
        text = { Text("Clear the progress on this beat and start over?") },
        confirmButton = { TextButton({ AppModel.restartProgress(); confirmRestart = false }) { Text("Start over") } },
        dismissButton = { TextButton({ confirmRestart = false }) { Text("Cancel") } },
    )
}

fun vehicle() = AppModel.position?.let { Vehicle(it, AppModel.heading ?: 0.0) }

@Composable
fun FreeDriveScreen() {
    val context = LocalContext.current
    var follow by remember { mutableStateOf(true) }
    var confirmClear by remember { mutableStateOf(false) }
    val revision = AppModel.revision
    val position = AppModel.position
    val startTracking = trackingStarter { follow = true }
    // With a beat, streets change colour as they are passed; without one, only the line does.
    val graph = AppModel.graph.takeUnless { AppModel.looseDrive }
    val counted = AppModel.coverage.takeUnless { AppModel.looseDrive }
    val passes = AppModel.passes.toMap()
    val progress = remember(revision, counted, passes) { counted?.progress(passes) }
    val layers = remember(revision, counted, passes) {
        if (graph != null && counted != null) {
            listOf(Lines("trail", BLUE, 3f, AppModel.trail.lines())) + coverageLayers(graph, passes, counted)
        } else {
            listOf(
                Lines("free", BLUE, 9f, AppModel.freeTrail.lines()),
                Lines("twice", DONE_PURPLE, 10f, AppModel.freeTrail.repeated()),
            )
        }
    }
    // With no fix yet, show the whole beat or line, or else the phone's last known place.
    val camera = if (follow && position != null) {
        Camera(revision to position, position, 16.5, AppModel.heading, keepZoomAbove = 14.0)
    } else {
        remember(follow) {
            val all = if (graph != null) beatPoints(graph, passes) else AppModel.freeTrail.lines().flatten()
            Camera("overview", center = lastKnown(context), zoom = 15.0, fit = all)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text(
                    if (counted == null) "Free drive" else "${AppModel.vehicle.label}: ${AppModel.beatName}",
                    style = MaterialTheme.typography.titleLarge,
                )
                if (progress == null) Text("Blue shows where you have been, purple where you passed twice.")
                else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(percentText(progress), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton({ stopTracking(context); AppModel.finish() }) { Text("Finish") }
                    }
                    Text("Orange: not passed. Green: once. Purple: done.")
                }
            }
        }
        Tip("free", "Press Start tracking to draw a line where you drive. Pause stops it.")
        MapPane(Modifier.weight(1f).fillMaxWidth(), layers, emptyList(), camera, vehicle())
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({
                if (AppModel.tracking) stopTracking(context) else startTracking()
            }, Modifier.weight(1f)) { Text(if (AppModel.tracking) "Pause" else "Start tracking") }
            OutlinedButton({ follow = !follow }) { Text(if (follow) "Overview" else "Follow") }
            OutlinedButton({ confirmClear = true }) { Text(if (counted == null) "Clear" else "Reset") }
        }
    }
    progress?.let { CompletionPrompt(it) }
    if (confirmClear) ConfirmDialog(
        if (counted == null) "Erase the line you have driven?" else "Clear the progress on this beat and start over?",
        if (counted == null) "Erase" else "Start over",
        { confirmClear = false },
    ) {
        if (AppModel.looseDrive) AppModel.clearFreeTrail() else AppModel.restartProgress()
    }
}
