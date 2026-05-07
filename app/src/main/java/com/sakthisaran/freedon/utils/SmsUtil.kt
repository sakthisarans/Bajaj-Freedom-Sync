package com.sakthisaran.freedon.utils

import android.content.Context
import android.telephony.SmsManager
import android.util.Log
import android.widget.Toast

object SmsUtil {
    fun sendSMS(context: Context, number: String, message: String) {
        try {
            Log.e("SmsUtil", "Sending SMS to $number")
            val smsManager = context.getSystemService(SmsManager::class.java)
            val msg = if (message.isNotEmpty()) message else "I will call you later."
            smsManager.sendTextMessage(number, null, msg, null, null)
            Toast.makeText(context.applicationContext, "Message Sent", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Log.e("SmsUtil", "Error sending SMS", e)
        }
    }
}
