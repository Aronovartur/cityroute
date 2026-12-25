package com.cityroute

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppModel.init(filesDir)
        // Newcomers get the guide once.
        if (savedInstanceState == null && AppModel.screen == Screen.HOME && !AppModel.tracking &&
            !Notes.seen(this, Notes.GUIDE)
        ) AppModel.screen = Screen.HELP
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    val screen = AppModel.screen
                    val driving = screen == Screen.DRIVE || screen == Screen.FREE
                    LaunchedEffect(driving) {
                        if (driving) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    BackHandler(screen != Screen.HOME) {
                        AppModel.screen = when (screen) {
                            Screen.COLOR -> if (AppModel.original != null) Screen.CROP else Screen.HOME
                            Screen.ALIGN -> Screen.COLOR
                            Screen.START -> Screen.REVIEW
                            Screen.DRIVE -> Screen.START
                            Screen.RESULT -> AppModel.resultFrom
                            else -> Screen.HOME
                        }
                    }
                    Box(Modifier.safeDrawingPadding()) {
                        when (screen) {
                            Screen.HOME -> HomeScreen()
                            Screen.CROP -> CropScreen()
                            Screen.COLOR -> ColorScreen()
                            Screen.ALIGN -> AlignScreen()
                            Screen.REVIEW -> ReviewScreen()
                            Screen.START -> StartScreen()
                            Screen.DRIVE -> DriveScreen()
                            Screen.FREE -> FreeDriveScreen()
                            Screen.RESULT -> ResultScreen()
                            Screen.HELP -> HelpScreen()
                        }
                        AppModel.busy?.let { label ->
                            AlertDialog(
                                onDismissRequest = {},
                                confirmButton = {},
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(Modifier.size(28.dp))
                                        Spacer(Modifier.width(16.dp))
                                        Text(label)
                                    }
                                },
                            )
                        }
                        AppModel.message?.let { text ->
                            AlertDialog(
                                onDismissRequest = { AppModel.message = null },
                                confirmButton = { TextButton({ AppModel.message = null }) { Text("OK") } },
                                text = { Text(text) },
                            )
                        }
                    }
                }
            }
        }
    }
}
