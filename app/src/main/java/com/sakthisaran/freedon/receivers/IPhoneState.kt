package com.sakthisaran.freedon.receivers

import android.content.Context
import java.util.Date

interface IPhoneState {
    fun onBatteryPercentageChange(pct: Int)
    fun onBluetoothDisconnected()
    fun onHeadsetConnected()
    fun onHeadsetDisconnected()
    fun onIncoming(context: Context, number: String, date: Date)
    fun onIncomingCallEnded(context: Context, number: String, start: Date, end: Date)
    fun onIncomingCallStarted(context: Context, number: String, date: Date)
    fun onMissedCall(context: Context, number: String, date: Date)
    fun onNotificationRecieved(context: Context, name: String, number: String)
    fun onOutgoingCallEnded(context: Context, number: String, start: Date, end: Date)
    fun onOutgoingCallStarted(context: Context, number: String, date: Date)
    fun onSignalStrengthChange(level: Int)
    fun onSmsReceived(context: Context, number: String)
}
