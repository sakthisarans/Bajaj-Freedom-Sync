package com.sakthisaran.freedon.data

import androidx.room.*
import com.sakthisaran.freedon.data.model.Ride

@Dao
interface RideDao {
    @Query("SELECT * FROM rides ORDER BY startTime DESC")
    suspend fun getAllRides(): List<Ride>

    @Insert
    suspend fun insertRide(ride: Ride): Long

    @Update
    suspend fun updateRide(ride: Ride)

    @Query("SELECT * FROM rides WHERE id = :id")
    suspend fun getRideById(id: Long): Ride?

    @Query("SELECT * FROM rides ORDER BY startTime DESC LIMIT 1")
    suspend fun getLatestRide(): Ride?

    @Query("SELECT SUM(distance) FROM rides")
    suspend fun getTotalDistance(): Double?

    @Delete
    suspend fun deleteRide(ride: Ride)
}
