package com.sakthisaran.freedon.ble

import android.bluetooth.BluetoothGattCharacteristic
import com.sakthisaran.freedon.enums.CallState
import com.sakthisaran.freedon.enums.GpsStatus
import com.sakthisaran.freedon.enums.music.PlayStatus

object GlobalVar {
    const val ALERTS_INFO = "0410676e-6972-6565-6e69-676e4543544f"
    var ALERTS_INFO_CHAR: BluetoothGattCharacteristic? = null
    
    const val CONTROL = "0a10676e-6972-6565-6e69-676e4543544f"
    var CONTROL_CHAR: BluetoothGattCharacteristic? = null
    
    const val GENERAL = "0210676e-6972-6565-6e69-676e4543544f"
    var GENERAL_CHAR: BluetoothGattCharacteristic? = null
    
    const val MEDIA_INFO = "0610676e-6972-6565-6e69-676e4543544f"
    var MEDIA_INFO_CHAR: BluetoothGattCharacteristic? = null
    
    const val MISSED_CALL = "0310676e-6972-6565-6e69-676e4543544f"
    var MISSED_CALL_CHAR: BluetoothGattCharacteristic? = null
    
    const val TBT_INFO = "0110676e-6972-6565-6e69-676e4543544f"
    var TBT_INFO_CHAR: BluetoothGattCharacteristic? = null

    var gpsStatus = GpsStatus.ACTIVE
    var isBlueToothConnected = false
    var isMTUIncreased = false
    
    var bleDeviceAddress = ""
    var bleDeviceName = ""
    
    var signalStrength = 0
    var smsCount = 0
    var missedCallCount = 0
    var batteryPercentage = 0
    
    var callState = CallState.NO_CALL
    var callerName = ""
    var callerNumber = ""
    
    var playStatus = PlayStatus.PAUSED
    var songName = ""
    var songAlbum = ""
    var songArtist = ""
    var currentMusicDuration = 0
    var currentMusicTotalDuration = 0
    var inbuiltMusicTotalDuration = 300 // 5 minutes default
    
    var volumeToSet = 0
    var volumeToSetAck = 0
    var volumeLevel = 0
    
    var callAccept = 0
    var callAcceptAck = 0
    var callReject = 0
    var callRejectAck = 0
    var callRejectWithSms = 0
    var callRejectWithSmsAck = 0
    var callRejectMsg = "I'm busy, will call you back later."
    
    var callProgressCount = 0
    var isHeadsetConnected = false
    var currentVolume = 0
    var takeMeHomeAck = 0
    
    var pagePlaylist = 0
    var takeMeHome = 0
    var resumeSong = 0
    var resumeSongAck = 0
    var pauseSong = 0
    var pauseSongAck = 0
    var skipToNext = 0
    var skipToNextAck = 0
    var skipToPrev = 0
    var skipToPrevAck = 0
    var stopSong = 0
    var stopSongAck = 0
    var missedCallGet = 0
    var alertGet = 0
    var launchMediaPlayer = 0
    var launchMediaPlayerAck = 0
    var missedCallName = ""
    var missedCallNumber = ""

    // Settings & New Features
    var isRideTrackingEnabled = true
    var isBatteryGuardEnabled = true
    var isAutoDndEnabled = false
    var batteryAlertThreshold = 20 // Alert at 20%
}
