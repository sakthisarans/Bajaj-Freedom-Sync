package com.sakthisaran.freedon.utils

import android.content.Context
import com.sakthisaran.freedon.ble.GlobalVar

object AppSettings {
    private const val PREFERENCES = "app_settings"
    private const val RIDE_TRACKING = "ride_tracking"
    private const val BATTERY_GUARD = "battery_guard"
    private const val AUTO_DND = "auto_dnd"

    data class Values(
        val rideTrackingEnabled: Boolean,
        val batteryGuardEnabled: Boolean,
        val autoDndEnabled: Boolean
    )

    fun load(context: Context) {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        GlobalVar.isRideTrackingEnabled = preferences.getBoolean(RIDE_TRACKING, true)
        GlobalVar.isBatteryGuardEnabled = preferences.getBoolean(BATTERY_GUARD, true)
        GlobalVar.isAutoDndEnabled = preferences.getBoolean(AUTO_DND, false)
    }

    fun values(context: Context): Values {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        return Values(
            rideTrackingEnabled = preferences.getBoolean(RIDE_TRACKING, GlobalVar.isRideTrackingEnabled),
            batteryGuardEnabled = preferences.getBoolean(BATTERY_GUARD, GlobalVar.isBatteryGuardEnabled),
            autoDndEnabled = preferences.getBoolean(AUTO_DND, GlobalVar.isAutoDndEnabled)
        )
    }

    fun setRideTracking(context: Context, enabled: Boolean) {
        GlobalVar.isRideTrackingEnabled = enabled
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit().putBoolean(RIDE_TRACKING, enabled).apply()
    }

    fun setBatteryGuard(context: Context, enabled: Boolean) {
        GlobalVar.isBatteryGuardEnabled = enabled
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit().putBoolean(BATTERY_GUARD, enabled).apply()
    }

    fun setAutoDnd(context: Context, enabled: Boolean) {
        GlobalVar.isAutoDndEnabled = enabled
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit().putBoolean(AUTO_DND, enabled).apply()
    }

    fun apply(context: Context, values: Values) {
        GlobalVar.isRideTrackingEnabled = values.rideTrackingEnabled
        GlobalVar.isBatteryGuardEnabled = values.batteryGuardEnabled
        GlobalVar.isAutoDndEnabled = values.autoDndEnabled
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(RIDE_TRACKING, values.rideTrackingEnabled)
            .putBoolean(BATTERY_GUARD, values.batteryGuardEnabled)
            .putBoolean(AUTO_DND, values.autoDndEnabled)
            .apply()
    }
}
