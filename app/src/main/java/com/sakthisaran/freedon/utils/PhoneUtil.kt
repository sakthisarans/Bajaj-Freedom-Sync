package com.sakthisaran.freedon.utils

import android.content.Context
import android.os.BatteryManager

object PhoneUtil {
    fun getBatteryStatus(context: Context): Int {
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }
}
