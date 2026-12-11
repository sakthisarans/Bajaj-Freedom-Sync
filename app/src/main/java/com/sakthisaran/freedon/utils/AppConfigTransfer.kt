package com.sakthisaran.freedon.utils

import android.content.Context
import android.net.Uri
import org.json.JSONException
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

object AppConfigTransfer {
    private const val FORMAT = "bajaj-freedom-sync-config"
    private const val VERSION = 2
    private const val MAX_IMPORT_BYTES = 256 * 1024
    private const val MAX_CONTACTS = 500

    fun export(context: Context, destination: Uri) {
        val settings = AppSettings.values(context)
        val serviceReminder = ServiceReminderStore.load(context)
        val messageContacts = JSONArray()
        MessageAlertFilter.configuredContacts(context).forEach { contact ->
            val numbers = JSONArray()
            contact.numbers.forEach { numbers.put(it) }
            messageContacts.put(
                JSONObject()
                    .put("name", contact.name)
                    .put("numbers", numbers)
            )
        }
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put(
                "settings",
                JSONObject()
                    .put("rideTrackingEnabled", settings.rideTrackingEnabled)
                    .put("batteryGuardEnabled", settings.batteryGuardEnabled)
                    .put("autoDndEnabled", settings.autoDndEnabled)
            )
            .put(
                "serviceReminder",
                serviceReminder?.let {
                    JSONObject()
                        .put("lastServiceDateMillis", it.lastServiceDateMillis)
                        .put("lastServiceOdo", it.lastServiceOdo)
                        .put("currentOdo", it.currentOdo)
                        .put("serviceInterval", it.serviceInterval)
                } ?: JSONObject.NULL
            )
            .put("messageContacts", messageContacts)

        val output = context.contentResolver.openOutputStream(destination)
            ?: throw IOException("Could not open the selected export location.")
        output.bufferedWriter(Charsets.UTF_8).use { it.write(root.toString(2)) }
    }

    @Throws(IOException::class, JSONException::class, IllegalArgumentException::class)
    fun import(context: Context, source: Uri) {
        val input = context.contentResolver.openInputStream(source)
            ?: throw IOException("Could not open the selected configuration file.")
        val jsonText = input.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            var totalBytes = 0
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                totalBytes += count
                if (totalBytes > MAX_IMPORT_BYTES) {
                    throw IOException("Configuration file is too large.")
                }
                output.write(buffer, 0, count)
            }
            output.toString(Charsets.UTF_8.name())
        }

        val root = JSONObject(jsonText)
        require(root.getString("format") == FORMAT) { "This file is not a Freedom Sync configuration." }
        val version = root.getInt("version")
        require(version in 1..VERSION) { "This configuration version is not supported." }

        val settingsJson = root.getJSONObject("settings")
        val settings = AppSettings.Values(
            rideTrackingEnabled = settingsJson.getBoolean("rideTrackingEnabled"),
            batteryGuardEnabled = settingsJson.getBoolean("batteryGuardEnabled"),
            autoDndEnabled = settingsJson.getBoolean("autoDndEnabled")
        )
        val serviceReminder = parseServiceReminder(root.opt("serviceReminder"))
        val contacts = if (version == 1) {
            parseVersionOneContact(root.getJSONObject("messageAlert"))
        } else {
            parseMessageContacts(root.getJSONArray("messageContacts"))
        }

        AppSettings.apply(context, settings)
        if (serviceReminder == null) {
            ServiceReminderStore.clear(context)
        } else {
            ServiceReminderStore.save(context, serviceReminder)
        }
        MessageAlertFilter.setConfiguredContacts(context, contacts)
    }

    private fun parseVersionOneContact(messageAlert: JSONObject): List<MessageAlertFilter.Contact> {
        val number = messageAlert.getString("contactNumber")
        if (number.isBlank()) return emptyList()
        require(number.count(Char::isDigit) >= 3) { "The configured message contact number is invalid." }
        return listOf(MessageAlertFilter.Contact(messageAlert.getString("contactName"), listOf(number)))
    }

    private fun parseMessageContacts(array: JSONArray): List<MessageAlertFilter.Contact> {
        require(array.length() <= MAX_CONTACTS) { "Too many configured contacts." }
        return (0 until array.length()).map { index ->
            val contact = array.getJSONObject(index)
            val numbersJson = contact.getJSONArray("numbers")
            require(numbersJson.length() > 0) { "A selected contact has no phone numbers." }
            val numbers = (0 until numbersJson.length()).map(numbersJson::getString)
            require(numbers.all { it.count(Char::isDigit) >= 3 }) {
                "A configured contact phone number is invalid."
            }
            MessageAlertFilter.Contact(contact.getString("name"), numbers)
        }
    }

    private fun parseServiceReminder(value: Any?): ServiceReminderStore.Values? {
        if (value == null || value == JSONObject.NULL) return null
        require(value is JSONObject) { "Service reminder data is invalid." }

        val date = value.getLong("lastServiceDateMillis")
        val lastOdo = value.getString("lastServiceOdo")
        val currentOdo = value.getString("currentOdo")
        val interval = value.getString("serviceInterval")
        val lastOdoValue = lastOdo.toDoubleOrNull()
        val currentOdoValue = currentOdo.toDoubleOrNull()
        val intervalValue = interval.toDoubleOrNull()
        require(date > 0L && date <= System.currentTimeMillis()) { "Service date is invalid." }
        require(lastOdoValue != null && lastOdoValue.isFinite() && lastOdoValue >= 0.0) {
            "Last service odometer value is invalid."
        }
        require(currentOdoValue != null && currentOdoValue.isFinite() && currentOdoValue >= lastOdoValue) {
            "Current odometer value is invalid."
        }
        require(intervalValue != null && intervalValue.isFinite() && intervalValue > 0.0) {
            "Service interval is invalid."
        }
        return ServiceReminderStore.Values(date, lastOdo, currentOdo, interval)
    }
}
