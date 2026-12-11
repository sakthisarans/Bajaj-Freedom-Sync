package com.sakthisaran.freedon.utils

import android.content.Context

object ServiceReminderStore {
    private const val PREFERENCES = "service_reminder"
    private const val LAST_SERVICE_DATE = "last_service_date"
    private const val LAST_SERVICE_ODO = "last_service_odo"
    private const val CURRENT_ODO = "current_odo"
    private const val SERVICE_INTERVAL = "service_interval"

    data class Values(
        val lastServiceDateMillis: Long,
        val lastServiceOdo: String,
        val currentOdo: String,
        val serviceInterval: String
    )

    fun load(context: Context): Values? {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        if (!preferences.contains(LAST_SERVICE_DATE)) return null
        return Values(
            lastServiceDateMillis = preferences.getLong(LAST_SERVICE_DATE, 0L),
            lastServiceOdo = preferences.getString(LAST_SERVICE_ODO, "").orEmpty(),
            currentOdo = preferences.getString(CURRENT_ODO, "").orEmpty(),
            serviceInterval = preferences.getString(SERVICE_INTERVAL, "").orEmpty()
        )
    }

    fun save(context: Context, values: Values) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putLong(LAST_SERVICE_DATE, values.lastServiceDateMillis)
            .putString(LAST_SERVICE_ODO, values.lastServiceOdo)
            .putString(CURRENT_ODO, values.currentOdo)
            .putString(SERVICE_INTERVAL, values.serviceInterval)
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
