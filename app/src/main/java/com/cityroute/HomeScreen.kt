package com.cityroute

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cityroute.core.Beat
import com.cityroute.core.VehicleType

private const val LOAD_SIDE = 3200

private fun load(context: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val side = maxOf(info.size.width, info.size.height)
        if (side > LOAD_SIDE) {
            decoder.setTargetSize(info.size.width * LOAD_SIDE / side, info.size.height * LOAD_SIDE / side)
        }
    }

@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { load(context, uri) }
                .onSuccess {
                    stopTracking(context)
                    AppModel.newPicture(it)
                }
                .onFailure { AppModel.message = "Could not open that picture." }
        }
    }
    LaunchedEffect(Unit) {
        AppModel.save()
        AppModel.refreshBeats()
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("CityRoute", Modifier.weight(1f), style = MaterialTheme.typography.displaySmall)
            TextButton({ AppModel.screen = Screen.HELP }) { Text("Help") }
        }
        Text("Vehicle", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (type in VehicleType.entries) {
                FilterChip(
                    selected = AppModel.vehicle == type,
                    onClick = {
                        if (AppModel.vehicle != type) {
                            stopTracking(context)
                            AppModel.selectVehicle(type)
                        }
                    },
                    label = { Text(type.label) },
                )
            }
        }
        Button(
            {
                if (AppModel.tracking && AppModel.looseDrive) AppModel.screen = Screen.FREE
                else {
                    stopTracking(context)
                    AppModel.openFreeDrive()
                }
            },
            Modifier.fillMaxWidth(),
        ) { Text("Free drive") }
        OutlinedButton(
            { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            Modifier.fillMaxWidth(),
        ) { Text("New beat from a picture") }
        Text("Saved beats", style = MaterialTheme.typography.titleMedium)
        if (AppModel.beats.isEmpty()) Text("No beats yet. Press New beat from a picture to make one, or Help to see how.")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(AppModel.beats, key = { it.id }) { BeatCard(it) }
        }
    }
}

@Composable
private fun BeatCard(beat: Beat) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var restarting by remember { mutableStateOf(false) }

    fun open(startOver: Boolean) {
        val running = AppModel.tracking && AppModel.beatId == beat.id
        if (running && !startOver && AppModel.route != null) {
            AppModel.screen = Screen.DRIVE
            return
        }
        stopTracking(context)
        AppModel.open(beat.id, startOver)
    }

    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(beat.name, style = MaterialTheme.typography.titleMedium)
                Text("${beat.progress}% done")
            }
            Button({ open(false) }) { Text("Open") }
            Box {
                TextButton({ menu = true }) { Text("More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Restart from the beginning") }, { menu = false; restarting = true })
                    DropdownMenuItem({ Text("Free drive on this beat") }, {
                        menu = false
                        if (AppModel.tracking && AppModel.beatId == beat.id) {
                            AppModel.screen = Screen.FREE
                        } else {
                            stopTracking(context)
                            AppModel.open(beat.id, freeDrive = true)
                        }
                    })
                    DropdownMenuItem({ Text("Rename") }, { menu = false; renaming = true })
                    DropdownMenuItem({ Text("Delete") }, { menu = false; deleting = true })
                }
            }
        }
    }
    if (restarting) ConfirmDialog("Clear progress on ${beat.name} and start over?", "Start over", { restarting = false }) {
        open(true)
    }
    if (renaming) NameDialog(beat.name, { renaming = false }) { AppModel.rename(beat.id, it) }
    if (deleting) ConfirmDialog("Delete ${beat.name}? This cannot be undone.", "Delete", { deleting = false }) {
        stopTracking(context)
        AppModel.delete(beat.id)
    }
}

@Composable
fun ConfirmDialog(question: String, yes: String, onClose: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        text = { Text(question) },
        confirmButton = { TextButton({ onClose(); onYes() }) { Text(yes) } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
fun NameDialog(current: String, onClose: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Beat name") },
        text = { OutlinedTextField(name, { name = it }, singleLine = true) },
        confirmButton = { TextButton({ onName(name); onClose() }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
