package com.cityroute

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

fun stopTracking(context: Context) {
    AppModel.tracking = false
    context.stopService(Intent(context, TrackingService::class.java))
}

/** Returns a function that asks for location permission if needed, then starts GPS. */
@Composable
fun trackingStarter(onStarted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            context.startForegroundService(Intent(context, TrackingService::class.java))
            onStarted()
        } else AppModel.message = "Precise location permission is needed to track your driving."
    }
    return {
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissions.launch(wanted.toTypedArray())
    }
}
