package com.cityroute

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.cityroute.core.LatLon
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

class Lines(
    val id: String,
    val color: String,
    val width: Float,
    val lines: List<List<LatLon>>,
    val arrows: Boolean = false,
)

class Dots(val id: String, val color: String, val radius: Float, val points: List<LatLon>)

/** A one-off camera move; a new [key] triggers it. */
data class Camera(
    val key: Any,
    val center: LatLon? = null,
    val zoom: Double? = null,
    val bearing: Double? = null,
    val fit: List<LatLon> = emptyList(),
    /** Zoom in to [zoom] only when the map is further out than this. */
    val keepZoomAbove: Double = Double.MAX_VALUE,
)

/** Lets a screen take a picture of its map once the map has loaded. */
class Snapshotter {
    var take by mutableStateOf<(((Bitmap) -> Unit) -> Unit)?>(null)
}

class Vehicle(val place: LatLon, val heading: Double)

private const val STYLE = "https://tiles.openfreemap.org/styles/liberty"

/** Layers are drawn in list order; keep the list of ids stable and leave unused ones empty. */
@Composable
fun MapPane(
    modifier: Modifier,
    lines: List<Lines>,
    dots: List<Dots>,
    camera: Camera?,
    vehicle: Vehicle? = null,
    snapshotter: Snapshotter? = null,
    onMoved: (LatLon) -> Unit = {},
    onTap: (LatLon) -> Unit = {},
) {
    val context = LocalContext.current
    val tap by rememberUpdatedState(onTap)
    val moved by rememberUpdatedState(onMoved)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val view = remember {
        MapLibre.getInstance(context)
        // TextureView keeps the map inside its own bounds when sharing the screen.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)).apply {
            onCreate(null)
            getMapAsync { ready ->
                ready.cameraPosition = CameraPosition.Builder().target(LatLng(42.0, -83.0)).zoom(3.0).build()
                ready.addOnCameraIdleListener {
                    ready.cameraPosition.target?.let { moved(LatLon(it.latitude, it.longitude)) }
                }
                ready.addOnMapClickListener { tap(LatLon(it.latitude, it.longitude)); true }
                ready.setStyle(STYLE) { style = it }
                map = ready
            }
        }
    }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            view.onPause()
            view.onStop()
            view.onDestroy()
        }
    }

    AndroidView(factory = { view }, modifier = modifier)

    LaunchedEffect(map, style) {
        val ready = map
        if (ready != null && style != null) snapshotter?.take = { use -> ready.snapshot { use(it) } }
    }

    // Re-uploading a long line every second is wasteful, so only changed layers are sent.
    val drawn = remember(style) { HashMap<String, Any>() }
    LaunchedEffect(style, lines, dots, vehicle) {
        val ready = style ?: return@LaunchedEffect
        for (l in lines) if (drawn.put(l.id, l.lines) !== l.lines) draw(ready, l)
        for (d in dots) draw(ready, d)
        drawVehicle(ready, vehicle)
    }

    // Fitting depends on the map's final size, so it is repeated once the style has loaded.
    val fitting = camera != null && camera.fit.size > 1
    LaunchedEffect(map, camera?.key, style.takeIf { fitting }) {
        val ready = map ?: return@LaunchedEffect
        val move = camera ?: return@LaunchedEffect
        if (move.fit.size > 1) {
            val bounds = LatLngBounds.Builder().also { b -> move.fit.forEach { b.include(LatLng(it.lat, it.lon)) } }.build()
            // Wait for Compose to give the view its size.
            while (view.width == 0 || view.height == 0) delay(50)
            delay(100)
            ready.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 60))
        } else {
            val builder = CameraPosition.Builder()
            move.center?.let { builder.target(LatLng(it.lat, it.lon)) }
            move.zoom?.takeIf { ready.cameraPosition.zoom < move.keepZoomAbove }?.let { builder.zoom(it) }
            move.bearing?.let { builder.bearing(it) }
            ready.animateCamera(CameraUpdateFactory.newCameraPosition(builder.build()), 500)
        }
    }
}

private fun draw(style: Style, l: Lines) {
    val data = FeatureCollection.fromFeatures(
        l.lines.filter { it.size > 1 }.map { line ->
            Feature.fromGeometry(LineString.fromLngLats(line.map { Point.fromLngLat(it.lon, it.lat) }))
        },
    )
    val source = style.getSourceAs<GeoJsonSource>(l.id)
    if (source != null) {
        source.setGeoJson(data)
        return
    }
    style.addSource(GeoJsonSource(l.id, data))
    style.addLayer(
        LineLayer(l.id, l.id).withProperties(
            lineColor(l.color), lineWidth(l.width), lineOpacity(0.85f),
            lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    if (l.arrows) {
        style.addImage("arrow", arrowImage())
        style.addLayer(
            SymbolLayer("${l.id}-arrows", l.id).withProperties(
                symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
                symbolSpacing(40f),
                iconImage("arrow"),
                iconAllowOverlap(true),
                iconIgnorePlacement(true),
            ),
        )
    }
}

private fun draw(style: Style, d: Dots) {
    val data = FeatureCollection.fromFeatures(d.points.map { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) })
    val source = style.getSourceAs<GeoJsonSource>(d.id)
    if (source != null) {
        source.setGeoJson(data)
        return
    }
    style.addSource(GeoJsonSource(d.id, data))
    style.addLayer(
        CircleLayer(d.id, d.id).withProperties(
            circleColor(d.color), circleRadius(d.radius), circleStrokeColor("#FFFFFF"), circleStrokeWidth(2f),
        ),
    )
}

private fun drawVehicle(style: Style, vehicle: Vehicle?) {
    val data = FeatureCollection.fromFeatures(
        listOfNotNull(vehicle).map {
            Feature.fromGeometry(Point.fromLngLat(it.place.lon, it.place.lat))
                .apply { addNumberProperty("heading", it.heading) }
        },
    )
    val source = style.getSourceAs<GeoJsonSource>("vehicle")
    if (source != null) {
        source.setGeoJson(data)
        return
    }
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    val path = Path().apply { moveTo(48f, 8f); lineTo(80f, 84f); lineTo(48f, 66f); lineTo(16f, 84f); close() }
    val canvas = Canvas(bitmap)
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(213, 0, 0) })
    canvas.drawPath(
        path,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            this.style = Paint.Style.STROKE
            strokeWidth = 6f
        },
    )
    style.addImage("truck-arrow", bitmap)
    style.addSource(GeoJsonSource("vehicle", data))
    style.addLayer(
        SymbolLayer("vehicle", "vehicle").withProperties(
            iconImage("truck-arrow"),
            iconRotate(Expression.get("heading")),
            iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ),
    )
}

/** Points right, which is "along the line" for line-placed symbols. */
private fun arrowImage(): Bitmap {
    val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
    val path = Path().apply { moveTo(8f, 6f); lineTo(26f, 16f); lineTo(8f, 26f); close() }
    Canvas(bitmap).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE })
    return bitmap
}
