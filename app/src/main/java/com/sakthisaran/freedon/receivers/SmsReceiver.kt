package com.sakthisaran.freedon.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.sakthisaran.freedon.ble.BleFeatures
import timber.log.Timber

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            for (msg in messages) {
                val sender = msg.displayOriginatingAddress ?: ""
                Timber.d("SMS received from: $sender")
                BleFeatures.iphoneState?.onSmsReceived(context, sender)
            }
        }
    }
}
