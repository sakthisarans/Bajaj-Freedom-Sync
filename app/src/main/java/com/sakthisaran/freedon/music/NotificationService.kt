package com.sakthisaran.freedon.music

import android.app.Notification
import android.app.Person
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.sakthisaran.freedon.ble.BleFeatures
import com.sakthisaran.freedon.navigation.GoogleNavigationHelper
import timber.log.Timber

class NotificationService : NotificationListenerService() {
    private data class NavigationUpdate(
        val maneuver: Int,
        val distance: Int,
        val instruction: String
    )

    private val handler = Handler(Looper.getMainLooper())
    private var navigationUpdate: NavigationUpdate? = null
    private var navigationNotificationKey: String? = null
    private val refreshNavigation = object : Runnable {
        override fun run() {
            val update = navigationUpdate ?: return
            sendNavigationUpdate(update)
            handler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        val notification = sbn ?: return
        if (notification.packageName == WHATSAPP_PACKAGE || notification.packageName == WHATSAPP_BUSINESS_PACKAGE) {
            sendWhatsAppMessageAlert(notification)
            return
        }
        if (notification.packageName != GOOGLE_MAPS_PACKAGE) return

        val extras = notification.notification.extras
        val title = extras.getString("android.title") ?: ""
        val text = extras.getCharSequence("android.text")?.toString() ?: ""
        Timber.d("Google Maps Nav: $title | $text")

        if (isNavigationStopped(title, text)) {
            if (navigationNotificationKey == null || navigationNotificationKey == notification.key) {
                clearNavigation()
            }
            return
        }

        navigationNotificationKey = notification.key
        navigationUpdate = NavigationUpdate(
            maneuver = GoogleNavigationHelper.parseManeuver(text).value,
            distance = GoogleNavigationHelper.parseDistance(text),
            instruction = title
        )
        handler.removeCallbacks(refreshNavigation)
        navigationUpdate?.let(::sendNavigationUpdate)
        handler.postDelayed(refreshNavigation, REFRESH_INTERVAL_MS)
    }

    private fun sendWhatsAppMessageAlert(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val sender = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.asSequence()
            ?.filterIsInstance<Bundle>()
            ?.map(::messageSender)
            ?.lastOrNull { it.name.isNotBlank() || it.number.isNotBlank() }
        val textSender = senderFromNotificationText(extras)
        val senderName = sender?.name?.takeIf(::isUsableSender)
            ?: textSender?.takeIf(::isUsableSender)
            ?: title.takeIf(::isUsableSender)
            ?: sender?.number.orEmpty()
        if (senderName.isBlank()) return

        val senderNumber = sender?.number?.takeIf(String::isNotBlank)
            ?: title.takeIf(::looksLikePhoneNumber)
            ?: senderName.takeIf(::looksLikePhoneNumber)
            .orEmpty()
        BleFeatures.iphoneState?.onNotificationRecieved(this, senderName, senderNumber)
    }

    private fun messageSender(message: Bundle): MessageSender {
        val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            message.getParcelable(SENDER_PERSON_KEY, Person::class.java)
        } else {
            @Suppress("DEPRECATION")
            message.getParcelable(SENDER_PERSON_KEY) as? Person
        }
        val legacySender = message.get("sender")
        val legacyPerson = legacySender as? Person
        val legacyName = when (legacySender) {
            is CharSequence -> legacySender.toString()
            is Person -> legacySender.name?.toString().orEmpty()
            else -> ""
        }
        val number = person?.uri
            ?.takeIf { Uri.parse(it).scheme == "tel" }
            ?.let { Uri.parse(it).schemeSpecificPart }
            ?: legacyPerson?.uri
                ?.takeIf { Uri.parse(it).scheme == "tel" }
                ?.let { Uri.parse(it).schemeSpecificPart }
            ?: legacyName.takeIf(::looksLikePhoneNumber)
            .orEmpty()
        val name = person?.name?.toString()
            ?.takeIf(String::isNotBlank)
            ?: legacyName.takeIf { it.isNotBlank() && !looksLikePhoneNumber(it) }
            .orEmpty()
        return MessageSender(name, number)
    }

    private fun senderFromNotificationText(extras: Bundle): String? {
        val lines = buildList {
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.let(::add)
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.let(::add)
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it.toString()) }
        }
        return lines.asReversed().firstNotNullOfOrNull { line ->
            val separator = line.indexOf(':')
            line.takeIf { separator in 1..50 }
                ?.substring(0, separator)
                ?.trim()
                ?.takeIf(String::isNotBlank)
        }
    }

    private fun isUsableSender(value: String): Boolean =
        value.isNotBlank() &&
            !value.equals("WhatsApp", ignoreCase = true) &&
            !value.equals("WhatsApp Business", ignoreCase = true)

    private fun looksLikePhoneNumber(value: String): Boolean =
        value.matches(Regex("[+0-9() .-]+")) && value.count(Char::isDigit) >= 3

    private data class MessageSender(val name: String, val number: String)

    override fun onNotificationRemoved(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        reason: Int
    ) {
        super.onNotificationRemoved(sbn, rankingMap, reason)
        if (sbn.packageName == GOOGLE_MAPS_PACKAGE && sbn.key == navigationNotificationKey) {
            clearNavigation()
        }
    }

    override fun onDestroy() {
        clearNavigation()
        handler.removeCallbacks(refreshNavigation)
        super.onDestroy()
    }

    private fun sendNavigationUpdate(update: NavigationUpdate) {
        BleFeatures.navigationCallback?.onNavigationProgress(
            update.maneuver,
            update.distance,
            update.distance / 1000.0,
            0,
            update.instruction
        )
    }

    private fun clearNavigation() {
        if (navigationUpdate == null) return
        handler.removeCallbacks(refreshNavigation)
        navigationUpdate = null
        navigationNotificationKey = null
        BleFeatures.navigationCallback?.onNavigationStop()
        Timber.d("Google Maps navigation ended; clearing bike route display")
    }

    private fun isNavigationStopped(title: String, text: String): Boolean {
        val notificationText = "$title $text".lowercase()
        return STOP_MARKERS.any(notificationText::contains)
    }

    companion object {
        private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"
        private const val SENDER_PERSON_KEY = "sender_person"
        private const val REFRESH_INTERVAL_MS = 1000L
        private val STOP_MARKERS = listOf(
            "you have arrived",
            "you've arrived",
            "arrived at destination",
            "arrived at your destination",
            "destination reached",
            "navigation ended",
            "navigation stopped",
            "trip ended",
            "route ended"
        )
    }
}
