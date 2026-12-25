package com.cityroute

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.cityroute.core.Pixel

/** The beat picture with pinch zoom; taps are reported in picture pixels. */
@Composable
fun PictureView(
    picture: Bitmap,
    modifier: Modifier,
    overlay: Bitmap? = null,
    markers: List<Pair<Pixel, Color>> = emptyList(),
    onTap: (Pixel) -> Unit,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val tap by rememberUpdatedState(onTap)

    fun scale() = zoom * minOf(size.width.toFloat() / picture.width, size.height.toFloat() / picture.height)
    fun origin() = Offset(
        (size.width - picture.width * scale()) / 2,
        (size.height - picture.height * scale()) / 2,
    ) + pan

    Canvas(
        modifier.clipToBounds().onSizeChanged { size = it }
            .pointerInput(picture) {
                detectTapGestures { at ->
                    val p = (at - origin()) / scale()
                    if (p.x >= 0 && p.y >= 0 && p.x < picture.width && p.y < picture.height) {
                        tap(Pixel(p.x.toDouble(), p.y.toDouble()))
                    }
                }
            }
            .pointerInput(picture) {
                detectTransformGestures { centroid, drag, pinch, _ ->
                    val next = (zoom * pinch).coerceIn(1f, 12f)
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    // Keep the point under the fingers still while zooming.
                    pan = (pan + middle - centroid) * (next / zoom) + centroid - middle + drag
                    zoom = next
                }
            },
    ) {
        withTransform({
            translate(origin().x, origin().y)
            scale(scale(), scale(), Offset.Zero)
        }) {
            drawImage(picture.asImageBitmap(), alpha = if (overlay == null) 1f else 0.35f)
            overlay?.let { drawImage(it.asImageBitmap()) }
        }
        for ((pixel, color) in markers) {
            val at = origin() + Offset(pixel.x.toFloat(), pixel.y.toFloat()) * scale()
            drawCircle(Color.White, 11.dp.toPx(), at)
            drawCircle(color, 8.dp.toPx(), at)
        }
    }
}
