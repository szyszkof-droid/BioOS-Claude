package com.bioos.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.GpsSnapshot
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

class GpsTrackerManager(
    private val context: Context,
    private val bus: BioEventBus
) {
    private val fusedClient = LocationServices.getFusedLocationProviderClient(context)
    private var tracking = false

    private var lastValidLoc: android.location.Location? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            if (loc.hasAccuracy() && loc.accuracy > 35f) return
            val prev = lastValidLoc
            if (prev != null) {
                val dist = prev.distanceTo(loc)
                val minMove = if (loc.hasAccuracy()) maxOf(2.5f, loc.accuracy * 0.3f) else 2.5f
                if (dist < minMove) return
            }
            lastValidLoc = loc
            bus.updateGps(
                GpsSnapshot(
                    active = true,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    speedMps = loc.speed,
                    accuracyMeters = loc.accuracy,
                    timestampMs = System.currentTimeMillis(),
                    statusNote = "GPS aktywny (±${loc.accuracy.toInt()} m)"
                )
            )
        }
    }

    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun startTracking() {
        if (tracking) return
        if (!hasLocationPermission()) {
            bus.updateGps(GpsSnapshot(active = false, statusNote = "Brak uprawnień lokalizacji"))
            return
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3000L)
            .setMinUpdateIntervalMillis(1500L)
            .setMinUpdateDistanceMeters(3f)
            .build()

        runCatching {
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            tracking = true
            bus.updateGps(GpsSnapshot(active = true, statusNote = "Szukanie sygnału GPS..."))
        }.onFailure {
            bus.updateGps(GpsSnapshot(active = false, statusNote = "Błąd GPS: ${it.message}"))
        }
    }

    fun stopTracking() {
        if (!tracking) return
        fusedClient.removeLocationUpdates(locationCallback)
        tracking = false
        bus.updateGps(GpsSnapshot(active = false, statusNote = "GPS zatrzymany"))
    }
}