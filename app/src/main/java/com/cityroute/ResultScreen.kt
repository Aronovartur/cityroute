package com.cityroute

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun km(metres: Double) = "%.1f km".format(metres / 1000)

/** The map with a title, the numbers and the map credit around it. */
private fun poster(map: Bitmap, title: String, lines: List<String>): Bitmap {
    val width = map.width
    val unit = width / 30f
    val header = (unit * (2.6f + lines.size * 1.5f)).toInt()
    val footer = (unit * 2).toInt()
    val result = Bitmap.createBitmap(width, header + map.height + footer, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    canvas.drawColor(Color.WHITE)
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    text.textSize = unit * 1.5f
    text.isFakeBoldText = true
    canvas.drawText(title, unit, unit * 1.9f, text)
    text.textSize = unit
    text.isFakeBoldText = false
    lines.forEachIndexed { i, line -> canvas.drawText(line, unit, unit * (3.6f + i * 1.5f), text) }
    canvas.drawBitmap(map, 0f, header.toFloat(), null)
    text.textSize = unit * 0.8f
    canvas.drawText(
        "Orange: not passed.  Green: once.  Purple: done.   (c) OpenStreetMap contributors, OpenFreeMap",
        unit, header + map.height + unit * 1.3f, text,
    )
    return result
}

private fun write(context: Context, uri: Uri, picture: Bitmap) {
    context.contentResolver.openOutputStream(uri)!!.use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

@Composable
fun ResultScreen() {
    val context = LocalContext.current
    val graph = AppModel.graph
    val counted = AppModel.coverage
    val result = AppModel.result
    if (graph == null || counted == null || result == null) {
        LaunchedEffect(Unit) { AppModel.screen = Screen.HOME }
        return
    }
    val passes = AppModel.passes.toMap()
    val snapshotter = remember { Snapshotter() }
    val layers = remember(counted, result) { coverageLayers(graph, passes, counted) }
    val camera = remember(graph) {
        Camera("result", fit = passes.keys.flatMap { graph.segments[it].points })
    }
    val date = remember(result) { SimpleDateFormat("MMM d yyyy, h:mm a", Locale.US).format(Date()) }
    val score = result.score?.let { "Efficiency score: $it / 100" } ?: "Efficiency score: not enough driving to score"
    val details = listOfNotNull(
        score,
        AppModel.vehicle.label + if (AppModel.vehicle.allowance > 1) ", with some repeat driving allowed" else "",
        percentText(result.progress),
        "Driven ${km(result.drivenMetres)}  •  planned for the whole beat ${km(result.plannedMetres)}",
        date,
    )

    fun picture(use: (Bitmap) -> Unit) {
        snapshotter.take?.invoke { map -> use(poster(map, AppModel.beatName, details)) }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) picture { image ->
            runCatching { write(context, uri, image) }
                .onSuccess { AppModel.message = "Picture saved." }
                .onFailure { AppModel.message = "Could not save the picture." }
        }
    }

    fun share() = picture { image ->
        runCatching {
            val file = File(context.cacheDir, "export/cityroute.png").apply { parentFile?.mkdirs() }
            file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri("", uri)
            context.startActivity(Intent.createChooser(send, "Share the completed map"))
        }.onFailure { AppModel.message = "Could not share the picture." }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp)) {
            Text(AppModel.beatName, style = MaterialTheme.typography.titleLarge)
            Text(score, style = MaterialTheme.typography.headlineSmall)
            details.drop(1).forEach { Text(it) }
        }
        Tip("result", "100 means you drove no more than planned for the streets you completed. Save picture keeps a copy of this map.")
        MapPane(Modifier.weight(1f).fillMaxWidth(), layers, emptyList(), camera, snapshotter = snapshotter)
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val ready = snapshotter.take != null
            Button({ saver.launch("CityRoute-${System.currentTimeMillis()}.png") }, enabled = ready) {
                Text("Save picture")
            }
            OutlinedButton({ share() }, enabled = ready) { Text("Share") }
            TextButton({ AppModel.screen = AppModel.resultFrom }) { Text("Back") }
        }
    }
}
