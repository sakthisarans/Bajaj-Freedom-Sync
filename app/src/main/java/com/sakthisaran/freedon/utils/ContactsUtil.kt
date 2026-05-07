package com.sakthisaran.freedon.utils

import android.content.Context
import android.provider.ContactsContract
import com.sakthisaran.freedon.interfaces.ContactCallback

object ContactsUtil {
    fun getContactName(context: Context, phoneNumber: String, callback: ContactCallback) {
        if (phoneNumber.isBlank()) {
            callback.result("")
            return
        }

        try {
            if (context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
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
                    callback.result(name)
                } else {
                    callback.result("")
                }
            } ?: callback.result("")
        } catch (e: Exception) {
            callback.result("")
        }
    }
}
