package com.cityroute

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.cityroute.core.LatLon
import com.cityroute.core.VehicleType

/** Keeps GPS running while the screen is off or another app is open. */
class TrackingService : Service() {
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!AppModel.tracking || location.hasAccuracy() && location.accuracy > 30) return
            // Sidewalk tractors work slowly.
            val slowest = if (AppModel.vehicle == VehicleType.TRACTOR) 0.7f else 1f
            val moving = location.hasBearing() && location.hasSpeed() && location.speed > slowest
            AppModel.onLocation(
                LatLon(location.latitude, location.longitude),
                if (moving) location.bearing.toDouble() else null,
            )
        }

        override fun onProviderDisabled(provider: String) {
            AppModel.message = "Location is turned off on this phone."
        }

        override fun onProviderEnabled(provider: String) {}
    }
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission", "WakelockTimeout")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("tracking", "Route tracking", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, "tracking")
            .setContentTitle("CityRoute is tracking your route")
            .setSmallIcon(R.drawable.ic_app)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(1, notification)
        }
        if (wakeLock == null) {
            val locations = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cityroute:tracking").also { it.acquire() }
        }
        AppModel.tracking = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(listener)
        wakeLock?.release()
        wakeLock = null
        AppModel.onTrackingStopped()
    }
}
