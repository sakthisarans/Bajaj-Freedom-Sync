package com.sakthisaran.freedon.interfaces

interface BleConnectionCallback {
    fun onScanning(isScanning: Boolean)
    fun onStateChange(isConnected: Boolean)
    fun onDeviceFound(device: android.bluetooth.BluetoothDevice, name: String?)
}
