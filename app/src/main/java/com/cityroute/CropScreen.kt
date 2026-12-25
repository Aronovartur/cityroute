package com.cityroute

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.cityroute.core.CropBox

/** Cut off the legend and margins, whose colors would otherwise be taken for streets. */
@Composable
fun CropScreen() {
    val picture = AppModel.original ?: return

    // Where the picture sits inside a view of the given size.
    fun frame(width: Float, height: Float): Pair<Offset, Size> {
        val scale = minOf(width / picture.width, height / picture.height)
        val size = Size(picture.width * scale, picture.height * scale)
        return Offset((width - size.width) / 2, (height - size.height) / 2) to size
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Drag the corners around the map only. Leave the legend and title outside.",
            Modifier.padding(12.dp),
        )
        Canvas(
            // The margin keeps corner drags clear of the phone's edge swipe.
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp, vertical = 8.dp)
                .pointerInput(picture) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val (origin, size) = frame(this.size.width.toFloat(), this.size.height.toFloat())
                        val at = down.position - origin
                        val reach = 40.dp.toPx()
                        val grip = AppModel.crop.grip(
                            at.x / size.width, at.y / size.height, reach / size.width, reach / size.height,
                        ) ?: return@awaitEachGesture
                        drag(down.id) { change ->
                            val moved = change.positionChange()
                            AppModel.crop = AppModel.crop.drag(grip, moved.x / size.width, moved.y / size.height)
                            change.consume()
                        }
                    }
                },
        ) {
            val (origin, size) = frame(this.size.width, this.size.height)
            drawImage(
                picture.asImageBitmap(),
                dstOffset = IntOffset(origin.x.toInt(), origin.y.toInt()),
                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            )
            val box = AppModel.crop
            val topLeft = origin + Offset(box.left * size.width, box.top * size.height)
            val bottomRight = origin + Offset(box.right * size.width, box.bottom * size.height)
            val shade = Color.Black.copy(alpha = 0.55f)
            val end = origin + Offset(size.width, size.height)
            drawRect(shade, origin, Size(size.width, topLeft.y - origin.y))
            drawRect(shade, Offset(origin.x, bottomRight.y), Size(size.width, end.y - bottomRight.y))
            drawRect(shade, Offset(origin.x, topLeft.y), Size(topLeft.x - origin.x, bottomRight.y - topLeft.y))
            drawRect(shade, Offset(bottomRight.x, topLeft.y), Size(end.x - bottomRight.x, bottomRight.y - topLeft.y))
            drawRect(
                Color.White, topLeft, Size(bottomRight.x - topLeft.x, bottomRight.y - topLeft.y),
                style = Stroke(2.dp.toPx()),
            )
            for (x in listOf(topLeft.x, bottomRight.x)) for (y in listOf(topLeft.y, bottomRight.y)) {
                drawCircle(Color.White, 14.dp.toPx(), Offset(x, y))
                drawCircle(Color(0xFF1565C0), 10.dp.toPx(), Offset(x, y))
            }
        }
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ AppModel.crop = CropBox() }) { Text("Reset") }
            Button({ AppModel.applyCrop() }, Modifier.weight(1f)) { Text("Next: pick highlight color") }
        }
    }
}
