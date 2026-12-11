package com.sakthisaran.freedon.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import com.sakthisaran.freedon.ble.BleFeatures
import timber.log.Timber
import java.util.Date

class PhoneCallReceiver : BroadcastReceiver() {
    companion object {
        private var lastState = TelephonyManager.CALL_STATE_IDLE
        private var callStartTime: Date? = null
        private var isIncoming = false
        private var savedNumber: String? = null
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "android.intent.action.NEW_OUTGOING_CALL") {
            savedNumber = intent.getStringExtra("android.intent.extra.PHONE_NUMBER")
            return
        }

        val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        val incomingNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty().trim()
        val number = incomingNumber.ifBlank { savedNumber.orEmpty() }
        
        val state = when (stateStr) {
            TelephonyManager.EXTRA_STATE_IDLE -> TelephonyManager.CALL_STATE_IDLE
            TelephonyManager.EXTRA_STATE_OFFHOOK -> TelephonyManager.CALL_STATE_OFFHOOK
            TelephonyManager.EXTRA_STATE_RINGING -> TelephonyManager.CALL_STATE_RINGING
            else -> TelephonyManager.CALL_STATE_IDLE
        }

        val repeatedState = lastState == state
        val numberChanged = number.isNotBlank() && number != savedNumber
        if (state == TelephonyManager.CALL_STATE_RINGING ||
            (state == TelephonyManager.CALL_STATE_OFFHOOK && lastState == TelephonyManager.CALL_STATE_RINGING)
        ) {
            if (number.isNotBlank()) savedNumber = number
            if (numberChanged && (repeatedState || lastState == TelephonyManager.CALL_STATE_RINGING)) {
                BleFeatures.iphoneState?.onIncoming(context, number, callStartTime ?: Date())
            }
        }
        if (repeatedState) return

        onCallStateChanged(context, state, number)
    }

    private fun onCallStateChanged(context: Context, state: Int, number: String) {
        if (lastState == state) return

        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                isIncoming = true
                callStartTime = Date()
                savedNumber = number
                BleFeatures.iphoneState?.onIncoming(context, number, callStartTime!!)
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (lastState != TelephonyManager.CALL_STATE_RINGING) {
                    isIncoming = false
                    callStartTime = Date()
                    BleFeatures.iphoneState?.onOutgoingCallStarted(context, savedNumber ?: "", callStartTime!!)
                } else {
                    isIncoming = true
                    callStartTime = Date()
                    BleFeatures.iphoneState?.onIncomingCallStarted(context, savedNumber ?: "", callStartTime!!)
                }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                if (lastState == TelephonyManager.CALL_STATE_RINGING) {
                    BleFeatures.iphoneState?.onMissedCall(context, savedNumber ?: "", callStartTime ?: Date())
                } else if (isIncoming) {
                    BleFeatures.iphoneState?.onIncomingCallEnded(context, savedNumber ?: "", callStartTime ?: Date(), Date())
                } else {
                    BleFeatures.iphoneState?.onOutgoingCallEnded(context, savedNumber ?: "", callStartTime ?: Date(), Date())
                }
                isIncoming = false
                savedNumber = null
                callStartTime = null
            }
        }
        lastState = state
    }
}
