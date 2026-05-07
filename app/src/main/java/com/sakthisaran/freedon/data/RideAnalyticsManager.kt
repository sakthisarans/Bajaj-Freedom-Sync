package com.sakthisaran.freedon.data

import android.content.Context
import android.location.Location
import com.google.android.gms.location.*
import com.sakthisaran.freedon.data.model.Ride
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import timber.log.Timber

class RideAnalyticsManager private constructor(private val context: Context) {

    private var currentRideId: Long = -1
    private var lastLocation: Location? = null
    private var totalDistance: Double = 0.0 // in meters
    private var maxSpeed: Double = 0.0 // in m/s
    private var startTime: Long = 0

    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)
    private val scope = CoroutineScope(Dispatchers.IO)
    private val db = AppDatabase.getDatabase(context)

    companion object {
        @Volatile
        private var instance: RideAnalyticsManager? = null

        fun getInstance(context: Context): RideAnalyticsManager {
            return instance ?: synchronized(this) {
                instance ?: RideAnalyticsManager(context).also { instance = it }
            }
        }
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { location ->
                updateStats(location)
            }
        }
    }

    fun startRide() {
        if (currentRideId != -1L) return
        
        startTime = System.currentTimeMillis()
        totalDistance = 0.0
        maxSpeed = 0.0
        lastLocation = null
        
        scope.launch {
            currentRideId = db.rideDao().insertRide(Ride(startTime = startTime))
            Timber.d("Started new ride with ID: $currentRideId")
        }
        
        startLocationUpdates()
    }

    fun stopRide() {
        if (currentRideId == -1L) return
        
        stopLocationUpdates()
        
        scope.launch {
            db.rideDao().getRideById(currentRideId)?.let { ride ->
                val updatedRide = ride.copy(
                    endTime = System.currentTimeMillis(),
                    distance = totalDistance / 1000.0, // convert to km
                    topSpeed = maxSpeed * 3.6 // convert to km/h
                )
                db.rideDao().updateRide(updatedRide)
                Timber.d("Stopped ride $currentRideId. Final distance: ${updatedRide.distance} km")
            }
            currentRideId = -1
        }
    }

    private fun startLocationUpdates() {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000)
            .setMinUpdateIntervalMillis(2000)
            .build()
            
        try {
            if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Timber.e("Missing location permission for ride tracking")
                return
            }
            fusedLocationClient.requestLocationUpdates(request, locationCallback, null)
        } catch (e: SecurityException) {
            Timber.e(e, "SecurityException during ride tracking location updates")
        }
    }

    private fun stopLocationUpdates() {
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    private fun updateStats(location: Location) {
        // Update max speed
        val speed = if (location.hasSpeed()) location.speed else 0.0f
        if (speed > maxSpeed) {
            maxSpeed = speed.toDouble()
        }
        
        // Update distance
        lastLocation?.let { last ->
            val distance = last.distanceTo(location)
            if (distance > 1.0) { // filter noise
                totalDistance += distance
            }
        }
        lastLocation = location
    }
}
