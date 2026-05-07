package com.sakthisaran.freedon.receivers

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sakthisaran.freedon.ble.BleFeatures
import com.sakthisaran.freedon.ble.GlobalVar
import timber.log.Timber

class BleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Timber.d("BleReceiver action: $action")
        
        when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                val hasConnectPermission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
                } else true

                if (hasConnectPermission && device?.name == GlobalVar.bleDeviceName) {
                    GlobalVar.isBlueToothConnected = true
                    BleFeatures.connectionCallback?.onStateChange(true)
                    
                    // Start features
                    BleFeatures.setDnd(true)
                    if (GlobalVar.isRideTrackingEnabled) {
                        com.sakthisaran.freedon.data.RideAnalyticsManager.getInstance(context).startRide()
                    }
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                val hasConnectPermission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
                } else true

                if (hasConnectPermission && device?.name == GlobalVar.bleDeviceName) {
                    GlobalVar.isBlueToothConnected = false
                    BleFeatures.iphoneState?.onBluetoothDisconnected()
                    BleFeatures.connectionCallback?.onStateChange(false)
                    
                    // Stop features
                    BleFeatures.setDnd(false)
                    com.sakthisaran.freedon.data.RideAnalyticsManager.getInstance(context).stopRide()
                }
            }
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothHeadset.EXTRA_STATE, BluetoothHeadset.STATE_DISCONNECTED)
                if (state == BluetoothHeadset.STATE_CONNECTED) {
                    GlobalVar.isHeadsetConnected = true
                    BleFeatures.iphoneState?.onHeadsetConnected()
                } else if (state == BluetoothHeadset.STATE_DISCONNECTED) {
                    GlobalVar.isHeadsetConnected = false
                    BleFeatures.iphoneState?.onHeadsetDisconnected()
                }
            }
            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_OFF) {
                    GlobalVar.isBlueToothConnected = false
                    BleFeatures.iphoneState?.onBluetoothDisconnected()
                }
            }
        }
    }
}
