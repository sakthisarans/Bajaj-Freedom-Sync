package com.sakthisaran.freedon.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.os.BatteryManager
import com.sakthisaran.freedon.data.RideAnalyticsManager
import com.sakthisaran.freedon.enums.Alert
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import com.sakthisaran.freedon.ble.BleService
import com.sakthisaran.freedon.enums.CallState
import com.sakthisaran.freedon.enums.music.PlayStatus
import com.sakthisaran.freedon.interfaces.BleConnectionCallback
import com.sakthisaran.freedon.interfaces.MusicCallback
import com.sakthisaran.freedon.interfaces.NavigationCallback
import com.sakthisaran.freedon.music.MediaSessionListener
import com.sakthisaran.freedon.receivers.BleReceiver
import com.sakthisaran.freedon.receivers.IPhoneState
import com.sakthisaran.freedon.receivers.PhoneCallReceiver
import com.sakthisaran.freedon.receivers.SmsReceiver
import com.sakthisaran.freedon.utils.CallFrame
import com.sakthisaran.freedon.utils.AppSettings
import com.sakthisaran.freedon.utils.PhoneUtil
import androidx.core.content.ContextCompat
import timber.log.Timber
import java.util.Timer
import java.util.TimerTask

object BleFeatures {
    const val STOP_SERVICE = "com.sakthisaran.freedon.ACTION_FOREGROUND_STOP"
    
    var iphoneState: IPhoneState? = null
    var navigationCallback: NavigationCallback? = null
    var connectionCallback: BleConnectionCallback? = null
    
    lateinit var context: Context
    var controls: Controls? = null
    var mBluetoothAdapter: BluetoothAdapter? = null
    var mMediaSessionListener: MediaSessionListener? = null
    
    private var bleReceiver: BleReceiver? = null
    private var callStateListener: PhoneCallReceiver? = null
    private var smsReceiver: SmsReceiver? = null
    private var volumeListener: ContentObserver? = null
    
    private var telephonyManager: TelephonyManager? = null
    private var mPhoneStateListener: Any? = null // TelephonyCallback or PhoneStateListener
    
    private var batteryTimer: Timer? = null
    private var lastBatteryUpdate: Long = 0

    fun init(ctx: Context) {
        this.context = ctx.applicationContext
        val hasBluetoothPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (!hasBluetoothPermissions) {
            Timber.w("Bluetooth permissions are not granted; BLE service was not started")
            return
        }

        AppSettings.load(context)

        if (controls == null) {
            controls = Controls(context)
        }
        if (mBluetoothAdapter == null) {
            val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            mBluetoothAdapter = bluetoothManager.adapter
        }
        
        val intent = Intent(context, BleService::class.java).apply {
            action = BleService.ACTION_START_BLE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(context, intent)
        } else {
            context.startService(intent)
        }
        
        registerReceivers(context)
        startBatteryTimer(context)
        registerCallReceivers(context)
        registerVolumeListener(context)
    }

    fun stop(ctx: Context) {
        val intent = Intent(ctx, BleService::class.java).apply {
            action = STOP_SERVICE
        }
        ctx.startService(intent)
    }

    private fun startBatteryTimer(ctx: Context) {
        batteryTimer?.cancel()
        batteryTimer = Timer()
        batteryTimer?.schedule(object : TimerTask() {
            override fun run() {
                val now = System.currentTimeMillis()
                if (now - lastBatteryUpdate >= 5000) {
                    lastBatteryUpdate = now
                    val batteryLevel = getBatteryLevel(PhoneUtil.getBatteryStatus(ctx))
                    GlobalVar.batteryPercentage = batteryLevel
                    
                    // Battery Guard Alert
                    if (GlobalVar.isBatteryGuardEnabled && batteryLevel <= GlobalVar.batteryAlertThreshold) {
                        if (GlobalVar.isBlueToothConnected && GlobalVar.ALERTS_INFO_CHAR != null) {
                            val alertFrame = CallFrame.alertsFrame(
                                Alert.PHONE_BATTERY_LOW,
                                "Phone Battery $batteryLevel%",
                                System.currentTimeMillis()
                            )
                            BleService.prepareCharAndWrite(GlobalVar.ALERTS_INFO_CHAR!!, alertFrame)
                        }
                    }
                }
                
                // Heartbeat/Status updates moved to BleService.kt timer
                
                if (mBluetoothAdapter?.isEnabled == false && GlobalVar.isBlueToothConnected) {
                    GlobalVar.isBlueToothConnected = false
                    connectionCallback?.onStateChange(false)
                    iphoneState?.onBluetoothDisconnected()
                }
            }
        }, 0, 1000)
    }

    private fun getBatteryLevel(pct: Int): Int {
        return when {
            pct < 20 -> 0
            pct < 40 -> 1
            pct < 60 -> 2
            pct < 80 -> 3
            else -> 4
        }
    }

    fun registerReceivers(ctx: Context) {
        if (bleReceiver == null) {
            bleReceiver = BleReceiver()
            val filter = IntentFilter().apply {
                addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED")
                addAction("android.bluetooth.device.action.ACL_CONNECTED")
                addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
                addAction("android.bluetooth.adapter.action.STATE_CHANGED")
            }
            ctx.registerReceiver(bleReceiver, filter)
        }
    }

    fun registerCallReceivers(ctx: Context) {
        if (callStateListener == null) {
            callStateListener = PhoneCallReceiver()
            val callFilter = IntentFilter().apply {
                addAction("android.intent.action.PHONE_STATE")
                addAction("android.intent.action.NEW_OUTGOING_CALL")
            }
            ctx.registerReceiver(callStateListener, callFilter)
            
            smsReceiver = SmsReceiver()
            val smsFilter = IntentFilter("android.provider.Telephony.SMS_RECEIVED")
            ctx.registerReceiver(smsReceiver, smsFilter)
        }
    }

    private fun registerVolumeListener(ctx: Context) {
        if (volumeListener == null) {
            volumeListener = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    super.onChange(selfChange)
                    // Volume logic would go here
                }
            }
            try {
                ctx.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeListener!!)
            } catch (e: Exception) {
                Timber.e(e, "Error registering volume observer")
                Handler(Looper.getMainLooper()).postDelayed({ registerVolumeListener(ctx) }, 2000)
            }
        }
    }

    fun listenPhone(ctx: Context, enable: Boolean) {
        telephonyManager = ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        if (enable) {
            if (ctx.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Timber.w("Missing READ_PHONE_STATE permission for telephony updates")
                return
            }
            if (Build.VERSION.SDK_INT >= 31) {
                val callback = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        GlobalVar.signalStrength = Math.min(signalStrength.level, 4)
                        iphoneState?.onSignalStrengthChange(GlobalVar.signalStrength)
                    }
                }
                mPhoneStateListener = callback
                telephonyManager?.registerTelephonyCallback(ctx.mainExecutor, callback)
            } else {
                val listener = object : PhoneStateListener() {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        GlobalVar.signalStrength = Math.min(signalStrength.level, 4)
                        iphoneState?.onSignalStrengthChange(GlobalVar.signalStrength)
                    }
                }
                mPhoneStateListener = listener
                telephonyManager?.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
            }
        } else {
            if (Build.VERSION.SDK_INT >= 31) {
                (mPhoneStateListener as? TelephonyCallback)?.let {
                    telephonyManager?.unregisterTelephonyCallback(it)
                }
            } else {
                (mPhoneStateListener as? PhoneStateListener)?.let {
                    telephonyManager?.listen(it, PhoneStateListener.LISTEN_NONE)
                }
            }
            mPhoneStateListener = null
        }
    }

    fun listenMusic(ctx: Context, callback: MusicCallback) {
        val enabled = MediaSessionListener.isEnabled(ctx)
        Timber.d("BleFeatures.listenMusic: enabled=$enabled")
        
        mMediaSessionListener?.onStop()
        mMediaSessionListener = MediaSessionListener(ctx.applicationContext, callback)
        
        if (enabled) {
            Handler(Looper.getMainLooper()).postDelayed({
                Timber.d("BleFeatures.listenMusic: starting listener")
                mMediaSessionListener?.onCreate()
                mMediaSessionListener?.onStart(ctx)
            }, 1500)
        } else {
            Timber.w("BleFeatures.listenMusic: Notification Access NOT enabled. Retrying in 5s...")
            Handler(Looper.getMainLooper()).postDelayed({ listenMusic(ctx, callback) }, 5000)
        }
    }

    fun resetSavedValues() {
        GlobalVar.missedCallCount = 0
        GlobalVar.smsCount = 0
        GlobalVar.playStatus = PlayStatus.NONE
        GlobalVar.callAccept = 0
        GlobalVar.callReject = 0
        GlobalVar.callRejectWithSms = 0
        GlobalVar.pagePlaylist = 0
        GlobalVar.takeMeHome = 0
        GlobalVar.resumeSong = 0
        GlobalVar.pauseSong = 0
        GlobalVar.skipToNext = 0
        GlobalVar.skipToPrev = 0
        GlobalVar.stopSong = 0
        GlobalVar.missedCallGet = 0
        GlobalVar.alertGet = 0
        GlobalVar.launchMediaPlayer = 0
        GlobalVar.volumeToSet = 0
        GlobalVar.missedCallName = ""
        GlobalVar.missedCallNumber = ""
        GlobalVar.TBT_INFO_CHAR = null
        GlobalVar.GENERAL_CHAR = null
        GlobalVar.MISSED_CALL_CHAR = null
        GlobalVar.ALERTS_INFO_CHAR = null
        GlobalVar.MEDIA_INFO_CHAR = null
        GlobalVar.CONTROL_CHAR = null
        GlobalVar.callState = CallState.NO_CALL
    }

    fun setDnd(enabled: Boolean) {
        if (!GlobalVar.isAutoDndEnabled) return
        
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (notificationManager.isNotificationPolicyAccessGranted) {
                val filter = if (enabled) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
                notificationManager.setInterruptionFilter(filter)
                Timber.d("DND state set to: $enabled")
            } else {
                Timber.w("Notification policy access NOT granted for DND")
            }
        }
    }
}
