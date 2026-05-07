package com.sakthisaran.freedon.navigation

import com.sakthisaran.freedon.enums.PrimaryTurns
import timber.log.Timber

object GoogleNavigationHelper {

    fun parseManeuver(instruction: String): PrimaryTurns {
        val lower = instruction.lowercase()
        return when {
            lower.contains("destination") || lower.contains("reached") -> PrimaryTurns.DESTINATION_REACHED
            lower.contains("slight left") -> PrimaryTurns.TURN_SLIGHT_LEFT
            lower.contains("slight right") -> PrimaryTurns.TURN_SLIGHT_RIGHT
            lower.contains("sharp left") -> PrimaryTurns.TURN_SHARP_LEFT
            lower.contains("sharp right") -> PrimaryTurns.TURN_SHARP_RIGHT
            lower.contains("left") -> PrimaryTurns.TURN_LEFT
            lower.contains("right") -> PrimaryTurns.TURN_RIGHT
            lower.contains("u-turn") || lower.contains("u turn") -> {
                if (lower.contains("right")) PrimaryTurns.U_TURN_RIGHT else PrimaryTurns.U_TURN_LEFT
            }
            lower.contains("keep left") -> PrimaryTurns.KEEP_LEFT
            lower.contains("keep right") -> PrimaryTurns.KEEP_RIGHT
            lower.contains("fork left") -> PrimaryTurns.FORK_LEFT
            lower.contains("fork right") -> PrimaryTurns.FORK_RIGHT
            lower.contains("roundabout") -> PrimaryTurns.ROUNDABOUT_LEFT
            lower.contains("straight") || lower.contains("continue") -> PrimaryTurns.STRAIGHT
            lower.contains("ramp") -> PrimaryTurns.RAMP_LEFT
            lower.contains("merge") -> PrimaryTurns.MERGE
            else -> PrimaryTurns.STRAIGHT
        }
    }

    fun parseDistance(distanceStr: String): Int {
        // Example: "500 m" or "1.2 km"
        return try {
            val parts = distanceStr.split(" ")
            val value = parts[0].replace(",", "").toDouble()
            val unit = parts.getOrNull(1)?.lowercase() ?: "m"
            
            if (unit.contains("km")) {
                (value * 1000).toInt()
            } else {
                value.toInt()
            }
        } catch (e: Exception) {
            0
        }
    }
}
