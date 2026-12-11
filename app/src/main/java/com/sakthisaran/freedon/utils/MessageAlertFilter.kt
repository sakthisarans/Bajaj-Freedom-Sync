package com.sakthisaran.freedon.utils

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object MessageAlertFilter {
    private const val PREFERENCES = "message_alerts"
    private const val SENDER_NUMBER = "sender_number"
    private const val SENDER_NAME = "sender_name"
    private const val SELECTED_CONTACTS = "selected_contacts"

    data class Contact(
        val name: String,
        val numbers: List<String>
    )

    fun configuredContacts(context: Context): List<Contact> {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val serialized = preferences.getString(SELECTED_CONTACTS, null)
        if (!serialized.isNullOrBlank()) {
            val array = JSONArray(serialized)
            return (0 until array.length()).map { index ->
                val contact = array.getJSONObject(index)
                val numbers = contact.getJSONArray("numbers")
                Contact(
                    name = contact.getString("name"),
                    numbers = (0 until numbers.length()).map(numbers::getString)
                )
            }
        }

        val legacyNumber = preferences.getString(SENDER_NUMBER, "").orEmpty()
        return if (legacyNumber.isBlank()) {
            emptyList()
        } else {
            listOf(Contact(preferences.getString(SENDER_NAME, "").orEmpty(), listOf(legacyNumber)))
        }
    }

    fun setConfiguredContacts(context: Context, contacts: List<Contact>) {
        val array = JSONArray()
        contacts.forEach { contact ->
            val numbers = JSONArray()
            contact.numbers.filter(String::isNotBlank).forEach(numbers::put)
            if (numbers.length() > 0) {
                array.put(JSONObject().put("name", contact.name.trim()).put("numbers", numbers))
            }
        }
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .remove(SENDER_NAME)
            .remove(SENDER_NUMBER)
            .putString(SELECTED_CONTACTS, array.toString())
            .apply()
    }

    fun clearConfiguredContact(context: Context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .remove(SENDER_NAME)
            .remove(SENDER_NUMBER)
            .remove(SELECTED_CONTACTS)
            .apply()
    }

    fun shouldAlert(context: Context, senderNumber: String, senderName: String = ""): Boolean {
        val sender = senderNumber.filter(Char::isDigit)
        val configuredContacts = configuredContacts(context)
        if (configuredContacts.isEmpty()) return true
        val numberMatches = sender.isNotEmpty() && configuredContacts
            .flatMap(Contact::numbers)
            .any { matches(it.filter(Char::isDigit), sender) }
        val normalizedName = normalizeName(senderName)
        val nameMatches = normalizedName.isNotEmpty() &&
            configuredContacts.any { normalizeName(it.name) == normalizedName }
        return numberMatches || nameMatches
    }

    private fun normalizeName(value: String): String =
        value.trim()
            .replace(Regex("""\s*\(\d+\s+(?:new\s+)?messages?\)\s*$""", RegexOption.IGNORE_CASE), "")
            .lowercase(Locale.ROOT)
            .filter(Char::isLetterOrDigit)

    private fun matches(configured: String, sender: String): Boolean {
        if (configured.isEmpty()) return false
        if (configured == sender) return true
        return configured.length >= 10 &&
            sender.length >= 10 &&
            configured.takeLast(10) == sender.takeLast(10)
    }
}
