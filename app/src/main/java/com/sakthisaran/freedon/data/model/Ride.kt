package com.sakthisaran.freedon.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "rides")
data class Ride(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTime: Long,
    val endTime: Long = 0,
    val distance: Double = 0.0, // In Kilometers
    val topSpeed: Double = 0.0, // In km/h
    val startLocation: String = "",
    val endLocation: String = ""
)
