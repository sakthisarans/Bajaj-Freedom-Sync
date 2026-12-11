package com.sakthisaran.freedon.data

import android.content.Context
import android.location.Location
import com.google.android.gms.location.*
import com.sakthisaran.freedon.data.model.Ride
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import timber.log.Timber

class RideAnalyticsManager private constructor(private val context: Context) {

    private enum class RideCommand {
        START,
        STOP
    }

    private data class RideSnapshot(
        val id: Long,
        val distanceMeters: Double,
        val maxSpeedMetersPerSecond: Double
    )

    private var currentRideId: Long = -1
    private var lastLocation: Location? = null
    private var totalDistance: Double = 0.0 // in meters
    private var maxSpeed: Double = 0.0 // in m/s
    private val stateLock = Any()

    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)
    private val scope = CoroutineScope(Dispatchers.IO)
    private val db = AppDatabase.getDatabase(context)
    private val rideCommands = Channel<RideCommand>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (command in rideCommands) {
                try {
                    when (command) {
                        RideCommand.START -> startRideInternal()
                        RideCommand.STOP -> stopRideInternal()
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Failed to process ride analytics command: $command")
                }
            }
        }
    }

    companion object {
        private const val RECONNECT_GRACE_PERIOD_MILLIS = 30 * 60 * 1000L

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
        enqueue(RideCommand.START)
    }

    fun stopRide() {
        stopLocationUpdates()
        enqueue(RideCommand.STOP)
    }

    private fun enqueue(command: RideCommand) {
        if (rideCommands.trySend(command).isFailure) {
            Timber.e("Ride analytics worker is unavailable; could not process $command")
        }
    }

    private suspend fun startRideInternal() {
        synchronized(stateLock) {
            if (currentRideId != -1L) return
        }

        val now = System.currentTimeMillis()
        val latestRide = db.rideDao().getLatestRide()
        val canResumeRide = latestRide?.let { ride ->
            val reconnectReferenceTime = if (ride.endTime > 0L) ride.endTime else ride.startTime
            now >= reconnectReferenceTime && now - reconnectReferenceTime <= RECONNECT_GRACE_PERIOD_MILLIS
        } ?: false

        val ride = if (canResumeRide) {
            val resumedRide = latestRide!!.copy(endTime = 0L)
            db.rideDao().updateRide(resumedRide)
            Timber.i("Resuming ride ${resumedRide.id} after Bluetooth reconnect")
            resumedRide
        } else {
            if (latestRide?.endTime == 0L) {
                db.rideDao().updateRide(latestRide.copy(endTime = now))
            }
            val newRide = Ride(startTime = now)
            val newRideId = db.rideDao().insertRide(newRide)
            Timber.i("Started new ride with ID: $newRideId")
            newRide.copy(id = newRideId)
        }

        synchronized(stateLock) {
            currentRideId = ride.id
            totalDistance = ride.distance * 1000.0
            maxSpeed = ride.topSpeed / 3.6
            lastLocation = null
        }
        startLocationUpdates()
    }

    private suspend fun stopRideInternal() {
        val snapshot = synchronized(stateLock) {
            if (currentRideId == -1L) return
            RideSnapshot(currentRideId, totalDistance, maxSpeed).also {
                currentRideId = -1L
                lastLocation = null
            }
        }

        stopLocationUpdates()
        val ride = db.rideDao().getRideById(snapshot.id)
        if (ride == null) {
            Timber.w("Cannot finish ride ${snapshot.id}: record no longer exists")
            return
        }

        val updatedRide = ride.copy(
            endTime = System.currentTimeMillis(),
            distance = snapshot.distanceMeters / 1000.0,
            topSpeed = snapshot.maxSpeedMetersPerSecond * 3.6
        )
        db.rideDao().updateRide(updatedRide)
        Timber.d("Stopped ride ${snapshot.id}. Final distance: ${updatedRide.distance} km")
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
        synchronized(stateLock) {
            if (currentRideId == -1L) return

            val speed = if (location.hasSpeed()) location.speed else 0.0f
            if (speed > maxSpeed) {
                maxSpeed = speed.toDouble()
            }

            lastLocation?.let { last ->
                val distance = last.distanceTo(location)
                if (distance > 1.0) {
                    totalDistance += distance
                }
            }
            lastLocation = location
        }
    }

}
