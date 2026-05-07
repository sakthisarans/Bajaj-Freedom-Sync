package com.sakthisaran.freedon.music

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.sakthisaran.freedon.navigation.GoogleNavigationHelper
import timber.log.Timber

class NotificationService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        val packageName = sbn?.packageName ?: return
        
        if (packageName == "com.google.android.apps.maps") {
            val extras = sbn.notification.extras
            val title = extras.getString("android.title") ?: "" // Usually the street or general instruction
            val text = extras.getCharSequence("android.text")?.toString() ?: "" // Usually distance + maneuver
            
            // Typical Google Maps TBT notification:
            // Title: "MG Road"
            // Text: "500 m - Turn left"
            
            Timber.d("Google Maps Nav: $title | $text")
            
            val maneuver = GoogleNavigationHelper.parseManeuver(text)
            val distance = GoogleNavigationHelper.parseDistance(text)
            
            com.sakthisaran.freedon.ble.BleFeatures.navigationCallback?.onNavigationProgress(
                maneuver.value,
                distance,
                distance.toDouble() / 1000.0,
                0,
                title
            )
        }
    }
}
