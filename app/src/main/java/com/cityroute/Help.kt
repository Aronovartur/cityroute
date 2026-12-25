package com.cityroute

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Remembers which notes have been read. */
object Notes {
    private fun store(context: Context) = context.getSharedPreferences("notes", Context.MODE_PRIVATE)
    fun seen(context: Context, key: String) = store(context).getBoolean(key, false)
    fun dismiss(context: Context, key: String) = store(context).edit().putBoolean(key, true).apply()

    /** Brings every tip back; the guide itself does not open by itself again. */
    fun reset(context: Context) {
        store(context).edit().clear().putBoolean(GUIDE, true).apply()
    }

    const val GUIDE = "guide"
}

/** A short note that stays until "Got it" is pressed. */
@Composable
fun Tip(key: String, text: String) {
    val context = LocalContext.current
    var shown by remember(key) { mutableStateOf(!Notes.seen(context, key)) }
    if (!shown) return
    Card(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Column(Modifier.padding(start = 12.dp, top = 10.dp, end = 4.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            TextButton({
                Notes.dismiss(context, key)
                shown = false
            }) { Text("Got it") }
        }
    }
}

private val GUIDE_SECTIONS = listOf(
    "Before you start" to
        "Take a clear photo or screenshot of your beat map, with your streets highlighted in a color " +
        "the other streets do not use. Setting up a beat needs internet. Set everything up while parked.",
    "1. Choose your vehicle" to
        "Tractor plans sidewalks: two passes per street, and one-way signs are ignored. " +
        "Car plans roads and obeys one-way streets. Each keeps its own streets and progress.",
    "2. Make a beat" to
        "Press New beat from a picture. Drag the corners around the map, leaving the legend out. " +
        "Tap a highlighted street so the app learns the color; purple shows what it found.",
    "3. Line up the picture" to
        "Pinch to zoom, tap an intersection on your picture, then tap the same place on the map or type " +
        "its two street names and press Use it. Do at least 2, far apart; 4 near the corners is better.",
    "4. Check the streets" to
        "Orange is two passes, teal one, gray not yours. Tap any street to fix it. " +
        "Look along the edges of the beat for extra or missing blocks.",
    "5. Drive" to
        "Tap where you start, press Plan route, then Start driving and allow precise location. " +
        "Tracking carries on with the screen off. Follow turns the map with you; Overview shows the whole beat.",
    "Colors while driving" to
        "Orange: not passed. Green: passed once, needs another. Purple: done.",
    "Free drive" to
        "Draws a line behind you with no route. From a beat's More menu it also colors that beat's streets.",
    "Finish" to
        "Press Finish for your results. The score compares the distance planned for what you completed " +
        "with the distance you drove. You can save or share a picture of the map.",
    "Stay safe" to
        "Do not use the screen while moving. The route does not know turn bans, height or weight limits " +
        "or road closures. Signs and your supervisor's instructions come first.",
    "If something goes wrong" to
        "Streets will not download: the free map server is busy, so wait a few minutes. " +
        "Streets missing or extra: add matching points farther apart. " +
        "Tracking stops in the background: set CityRoute's battery use to Unrestricted in phone settings.",
)

@Composable
fun HelpScreen() {
    val context = LocalContext.current
    fun close() {
        Notes.dismiss(context, Notes.GUIDE)
        AppModel.screen = Screen.HOME
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("How to use CityRoute", style = MaterialTheme.typography.headlineMedium)
            for ((title, body) in GUIDE_SECTIONS) {
                Text(title, Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
                Text(body)
            }
            TextButton({
                Notes.reset(context)
                close()
            }, Modifier.padding(top = 8.dp)) { Text("Show the tips again") }
        }
        Button({ close() }, Modifier.fillMaxWidth().padding(12.dp)) { Text("Got it") }
    }
}
