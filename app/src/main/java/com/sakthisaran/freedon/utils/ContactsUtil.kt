package com.sakthisaran.freedon.utils

import android.content.Context
import android.provider.ContactsContract
import com.sakthisaran.freedon.interfaces.ContactCallback
import timber.log.Timber

object ContactsUtil {
    fun getContactName(context: Context, phoneNumber: String, callback: ContactCallback) {
        if (phoneNumber.isBlank()) {
            Timber.w("Caller number unavailable; saved contact lookup cannot run")
            callback.result("")
            return
        }

        try {
            if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Timber.w("Contact lookup skipped because Contacts permission is not granted")
                callback.result("")
                return
            }

            val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
                .appendPath(phoneNumber)
                .build()

            val projection = arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME)
            val cursor = context.contentResolver.query(uri, projection, null, null, null)

            cursor?.use {
                if (it.moveToFirst()) {
                    val name = it.getString(it.getColumnIndexOrThrow(ContactsContract.PhoneLookup.DISPLAY_NAME))
                    Timber.d("Caller contact lookup matched a saved name: ${name.isNotBlank()}")
                    callback.result(name)
                } else {
                    Timber.d("Caller contact lookup found no saved contact")
                    callback.result("")
                }
            } ?: callback.result("")
        } catch (e: Exception) {
            Timber.w(e, "Caller contact lookup failed")
            callback.result("")
        }
    }
}
