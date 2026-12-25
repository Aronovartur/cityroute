package com.cityroute

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.location.Geocoder
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cityroute.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_SIDE = 1600

private fun load(context: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val side = maxOf(info.size.width, info.size.height)
        if (side > MAX_SIDE) {
            decoder.setTargetSize(info.size.width * MAX_SIDE / side, info.size.height * MAX_SIDE / side)
        }
    }

@Composable
fun ColorScreen() {
    val picture = AppModel.picture ?: return
    val mask = AppModel.mask
    val overlay = remember(mask) {
        mask?.let { m ->
            val pixels = IntArray(m.width * m.height)
            for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) pixels[y * m.width + x] = 0xFFD500F9.toInt()
            Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.ARGB_8888)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Text(
            if (mask == null) "Zoom in and tap a highlighted street."
            else "Purple shows what will count as highlighted. Adjust until it covers your beat only.",
            Modifier.padding(12.dp),
        )
        PictureView(picture, Modifier.weight(1f).fillMaxWidth(), overlay = overlay) { p ->
            // The most colourful pixel around the tap, so thin lines are easy to hit.
            var best = picture.getPixel(p.x.toInt(), p.y.toInt())
            var bestScore = -1
            for (dy in -4..4) for (dx in -4..4) {
                val c = picture.getPixel(
                    (p.x.toInt() + dx).coerceIn(0, picture.width - 1),
                    (p.y.toInt() + dy).coerceIn(0, picture.height - 1),
                )
                val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
                val score = maxOf(r, g, b) - minOf(r, g, b)
                if (score > bestScore) { best = c; bestScore = score }
            }
            AppModel.color = best
            AppModel.buildMask()
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppModel.color?.let { Box(Modifier.size(28.dp).background(Color(it))) }
            Spacer(Modifier.width(12.dp))
            Text("Match")
            Slider(
                AppModel.tolerance, { AppModel.tolerance = it },
                Modifier.weight(1f).padding(horizontal = 8.dp),
                onValueChangeFinished = { AppModel.buildMask() },
            )
        }
        Button(
            { AppModel.screen = Screen.ALIGN },
            Modifier.fillMaxWidth().padding(12.dp),
            enabled = mask != null,
        ) { Text("Next: match to map") }
    }
}

@SuppressLint("MissingPermission")
fun lastKnown(context: Context): LatLon? {
    if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        return null
    }
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    return manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }
        .maxByOrNull { it.time }?.let { LatLon(it.latitude, it.longitude) }
}

@Composable
fun AlignScreen() {
    val picture = AppModel.picture ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Pixel?>(null) }
    var search by remember { mutableStateOf("") }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val anchors = AppModel.anchors
    val focus = LocalFocusManager.current
    var center by remember { mutableStateOf<LatLon?>(null) }
    var matches by remember { mutableStateOf<List<LatLon>>(emptyList()) }
    var match by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    val found = matches.getOrNull(match)
    val colors = listOf(Color(0xFFD50000), Color(0xFF2962FF), Color(0xFF00C853), Color(0xFFFF6D00))
    val hex = listOf("#D50000", "#2962FF", "#00C853", "#FF6D00")

    fun goHome() {
        lastKnown(context)?.let { camera = Camera(System.nanoTime(), it, 14.0) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { goHome() }
    LaunchedEffect(Unit) {
        val last = anchors.lastOrNull()
        if (last != null) camera = Camera(System.nanoTime(), last.place, 14.0)
        else if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) goHome()
        else permission.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
        )
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            when {
                pending != null -> "Now tap the same spot on the map, or search for it."
                anchors.size < 2 -> "Pinch to zoom, tap an intersection, then find it on the map. At least 2, far apart."
                else -> "Pinch the picture to zoom. Add more points for accuracy (4 or more for a tilted photo)." +
                    (Georeference.fit(anchors)?.takeIf { anchors.size > 2 }
                        ?.let { " Mismatch: ${Guidance.distance(it.error(anchors))}." } ?: "")
            },
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        val marks = anchors.mapIndexed { i, a -> a.pixel to colors[i % 4] } +
            listOfNotNull(pending?.let { it to colors[anchors.size % 4] })
        // The picture gets the room while it is being tapped, then the map does.
        val share by animateFloatAsState(if (pending == null) 2.6f else 0.7f, label = "share")
        PictureView(picture, Modifier.weight(share).fillMaxWidth(), markers = marks) { pending = it }
        fun show(index: Int) {
            match = index
            camera = Camera(System.nanoTime(), matches[index], 17.0)
        }
        fun go() {
            if (search.isBlank() || searching) return
            focus.clearFocus()
            matches = emptyList()
            val names = Intersection.parse(search)
            val near = center ?: lastKnown(context)
            searching = true
            scope.launch {
                if (names != null && near != null) {
                    val corners = withContext(Dispatchers.IO) { runCatching { Overpass.corners(names, near) } }
                    corners.onFailure { AppModel.message = it.message }
                    corners.onSuccess {
                        if (it.isEmpty()) {
                            AppModel.message = "Those two streets don't meet near this map. " +
                                "Check the spelling, or move the map to the right town first."
                        } else {
                            matches = it
                            show(0)
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val hit = withContext(Dispatchers.IO) {
                        runCatching { Geocoder(context).getFromLocationName(search, 1)?.firstOrNull() }.getOrNull()
                    }
                    if (hit == null) AppModel.message = "Place not found."
                    else camera = Camera(System.nanoTime(), LatLon(hit.latitude, hit.longitude), 15.0)
                }
                searching = false
            }
        }
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                search, { search = it },
                Modifier.weight(1f),
                placeholder = { Text("e.g. Main and First") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { go() }),
            )
            TextButton({ go() }, enabled = search.isNotBlank() && !searching) {
                Text(if (searching) "…" else "Go")
            }
        }
        if (found != null) Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (pending == null) "Black dot: tap that corner on your picture." else "Black dot is your corner.",
                Modifier.weight(1f),
            )
            if (matches.size > 1) TextButton({ show((match + 1) % matches.size) }) {
                Text("Other (${match + 1}/${matches.size})")
            }
            Button({
                pending?.let { anchors.add(Anchor(it, found)) }
                pending = null
                matches = emptyList()
                search = ""
            }, enabled = pending != null) { Text("Use it") }
        }
        val dots = (0 until 4).map { c ->
            Dots("anchor$c", hex[c], 8f, anchors.filterIndexed { i, _ -> i % 4 == c }.map { it.place })
        }
        MapPane(
            Modifier.weight(3.3f - share).fillMaxWidth(), emptyList(),
            dots + Dots("found", "#000000", 9f, listOfNotNull(found)), camera,
            onMoved = { center = it },
        ) { place ->
            pending?.let {
                anchors.add(Anchor(it, place))
                pending = null
                matches = emptyList()
            }
        }
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                { if (pending != null) pending = null else anchors.removeAt(anchors.lastIndex) },
                enabled = pending != null || anchors.isNotEmpty(),
            ) { Text("Undo") }
            Button({ AppModel.findStreets() }, Modifier.weight(1f), enabled = anchors.size >= 2) { Text("Find my streets") }
        }
    }
}
