package com.sakthisaran.freedon.ble

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.app.NotificationCompat
import com.sakthisaran.freedon.BuildConfig
import com.sakthisaran.freedon.R
import com.sakthisaran.freedon.enums.*
import com.sakthisaran.freedon.enums.music.PlayStatus
import android.graphics.Bitmap
import com.sakthisaran.freedon.interfaces.ContactCallback
import com.sakthisaran.freedon.interfaces.MusicCallback
import com.sakthisaran.freedon.interfaces.NavigationCallback
import com.sakthisaran.freedon.models.AlertModel
import com.sakthisaran.freedon.models.MissedCallModel
import com.sakthisaran.freedon.receivers.IPhoneState
import com.sakthisaran.freedon.utils.CallFrame
import com.sakthisaran.freedon.utils.ContactsUtil
import com.sakthisaran.freedon.utils.Util
import timber.log.Timber
import java.util.*
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class BleService : Service(), IPhoneState, NavigationCallback, MusicCallback {

    companion object {
        const val ACTION_START_BLE = "com.sakthisaran.freedon.ble.ACTION_BLE_START"
        const val ACTION_CONNECT = "com.sakthisaran.freedon.ble.ACTION_BLE_CONNECT"
        const val ACTION_DISCONNECT = "com.sakthisaran.freedon.ble.ACTION_BLE_DISCONNECT"
        const val ACTION_START_FOREGROUND = "com.sakthisaran.freedon.ble.ACTION_BLE_START_FOREGROUND"
        const val CHANNEL_ID = "FreedomBleServiceChannel"
        const val NOTIFICATION_ID = 8909

        enum class OpType { READ, WRITE }
        data class BleOp(val type: OpType, val characteristic: BluetoothGattCharacteristic, val data: ByteArray? = null)
        
        private var mBluetoothGatt: BluetoothGatt? = null
        private var mContext: Context? = null
        private val gattOpQueue: Queue<BleOp> = LinkedList()
        private var isGattBusy = false
        private val mainHandler = Handler(Looper.getMainLooper())
        private var lastOpTime = 0L

        fun prepareCharAndWrite(characteristic: BluetoothGattCharacteristic, data: ByteArray) {
            if (!GlobalVar.isBlueToothConnected || !GlobalVar.isMTUIncreased) return
            
            // Use DEFAULT write type for all to ensure we get onCharacteristicWrite callbacks
            // and keep our serialized queue moving.
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            
            writeCharacteristic(characteristic, data)
        }

        fun writeCharacteristic(characteristic: BluetoothGattCharacteristic, data: ByteArray? = null) {
            val payload = data ?: characteristic.value ?: byteArrayOf()
            mBluetoothGatt?.let { gatt ->
                synchronized(gattOpQueue) {
                    gattOpQueue.add(BleOp(OpType.WRITE, characteristic, payload))
                    Timber.d("[QUEUE] Enqueued WRITE [${characteristic.uuid}] | size=${gattOpQueue.size} busy=$isGattBusy")
                }
                processNextOp(gatt)
            }
        }

        fun readCharacteristic(characteristic: BluetoothGattCharacteristic) {
            mBluetoothGatt?.let { gatt ->
                synchronized(gattOpQueue) {
                    gattOpQueue.add(BleOp(OpType.READ, characteristic))
                    Timber.d("[QUEUE] Enqueued READ [${characteristic.uuid}] | size=${gattOpQueue.size} busy=$isGattBusy")
                }
                processNextOp(gatt)
            }
        }

        fun sendStatusUpdate() {
            if (GlobalVar.isBlueToothConnected && GlobalVar.GENERAL_CHAR != null && GlobalVar.isMTUIncreased) {
                // Purge any existing pending status updates to avoid "jitter"
                synchronized(gattOpQueue) {
                    val iterator = gattOpQueue.iterator()
                    while (iterator.hasNext()) {
                        val op = iterator.next()
                        if (op.type == OpType.WRITE && op.characteristic.uuid == GlobalVar.GENERAL_CHAR?.uuid) {
                            iterator.remove()
                        }
                    }
                }
                
                val statusFrame = CallFrame.phoneStatusNew()
                Timber.d("[STATUS] Update: (Vol=${GlobalVar.currentVolume}, Call=${GlobalVar.callState})")
                prepareCharAndWrite(GlobalVar.GENERAL_CHAR!!, statusFrame)
            }
        }

        private fun processNextOp(gatt: BluetoothGatt) {
            mainHandler.post {
                synchronized(gattOpQueue) {
                    if (isGattBusy || gattOpQueue.isEmpty()) return@post
                    
                    // Safety: Ensure at least 80ms between GATT calls for fragile bike hardware
                    val now = System.currentTimeMillis()
                    val delay = 80 - (now - lastOpTime)
                    if (delay > 0) {
                        mainHandler.postDelayed({ processNextOp(gatt) }, delay)
                        return@post
                    }
                    
                    val next = gattOpQueue.peek() ?: return@post
                    isGattBusy = true
                    lastOpTime = now
                    
                    if (next.type == OpType.WRITE) {
                        performWrite(gatt, next)
                    } else {
                        performRead(gatt, next)
                    }
                }
            }
        }

        @Suppress("DEPRECATION")
        private fun performWrite(gatt: BluetoothGatt, op: BleOp) {
            val characteristic = op.characteristic
            val data = op.data ?: byteArrayOf()
            val writeType = characteristic.writeType

            try {
                if (BuildConfig.DEBUG) {
                    Timber.d("[BTCMD] BLE_OUTBOUND: [${characteristic.uuid}] -> ${Util.bytesToHex(data)} (Type=$writeType)")
                }

                val success = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeCharacteristic(characteristic, data, writeType) == BluetoothStatusCodes.SUCCESS
                } else {
                    characteristic.value = data
                    characteristic.writeType = writeType
                    gatt.writeCharacteristic(characteristic)
                }

                if (!success) {
                    Timber.e("[QUEUE] writeCharacteristic call FAILED immediately for [${characteristic.uuid}]")
                    synchronized(gattOpQueue) {
                        if (gattOpQueue.isNotEmpty()) gattOpQueue.poll()
                        isGattBusy = false
                    }
                    processNextOp(gatt)
                }
            } catch (e: Exception) {
                Timber.e(e, "Error writing characteristic")
                isGattBusy = false
            }
        }

        @Suppress("DEPRECATION")
        private fun performRead(gatt: BluetoothGatt, op: BleOp) {
            val characteristic = op.characteristic
            try {
                val success = gatt.readCharacteristic(characteristic)
                if (!success) {
                    Timber.e("[QUEUE] readCharacteristic call FAILED immediately for [${characteristic.uuid}]")
                    synchronized(gattOpQueue) {
                        if (gattOpQueue.isNotEmpty()) gattOpQueue.poll()
                        isGattBusy = false
                    }
                    processNextOp(gatt)
                }
            } catch (e: Exception) {
                Timber.e(e, "Error reading characteristic")
                isGattBusy = false
            }
        }
    }

    private var mBluetoothManager: BluetoothManager? = null
    private var mBluetoothAdapter: BluetoothAdapter? = null
    private var bluetoothLeScanner: BluetoothLeScanner? = null
    private var bluetoothDevice: BluetoothDevice? = null
    private var mHandler: Handler = Handler(Looper.getMainLooper())
    
    private var shouldConnect = true
    private var isSecondCall = false
    private var resetQueueTimer = 2
    private var readFlag = false
    private var readScheduler: ScheduledExecutorService? = null
    
    private var writeCounter: Long = 1
    private var writeCounterCheck: Long = 1
    private var millisec: Long = 1

    private val mGattCallback = object : BluetoothGattCallback() {
        @android.annotation.SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                Timber.d("Connected to GATT server.")
                
                gatt.discoverServices()
                
                // Original app waits 1200ms before starting heartbeat
                mHandler.postDelayed({
                    GlobalVar.isBlueToothConnected = true
                    BleFeatures.connectionCallback?.onStateChange(true)
                    startControlsTimer()
                }, 1200)

            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                Timber.d("Disconnected from GATT server.")
                GlobalVar.isBlueToothConnected = false
                GlobalVar.isMTUIncreased = false
                BleFeatures.connectionCallback?.onStateChange(false)
                BleFeatures.resetSavedValues()
                
                // CRITICAL: Clear unified queue on disconnect
                synchronized(gattOpQueue) {
                    gattOpQueue.clear()
                    isGattBusy = false
                }
                
                if (shouldConnect && GlobalVar.bleDeviceAddress.isNotEmpty()) {
                    startAutoConnect(GlobalVar.bleDeviceAddress)
                }
            }
        }

        @android.annotation.SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                mapGattServices(gatt.services)
                gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                gatt.requestMtu(256)
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                Timber.d("MTU changed to $mtu")
                GlobalVar.isMTUIncreased = true
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            writeCounter++
            Timber.d("[QUEUE] onCharacteristicWrite FIRED for [${characteristic.uuid}] status=$status size=${gattOpQueue.size}")
            synchronized(gattOpQueue) {
                if (gattOpQueue.isNotEmpty()) {
                    gattOpQueue.poll()
                }
                isGattBusy = false
            }
            processNextOp(gatt)
        }

        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            onCharacteristicRead(gatt, characteristic, characteristic.value ?: byteArrayOf(), status)
        }

        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (BuildConfig.DEBUG) {
                Timber.d("[BTCMD] BLE_INBOUND: [${characteristic.uuid}] <- ${Util.bytesToHex(value)}")
            }
            synchronized(gattOpQueue) {
                if (gattOpQueue.isNotEmpty()) {
                    gattOpQueue.poll()
                }
                isGattBusy = false
            }
            
            if (status == BluetoothGatt.GATT_SUCCESS) {
                if (characteristic.uuid.toString() == GlobalVar.CONTROL) {
                    readFlag = true
                    resetQueueTimer = 2
                    BleFeatures.controls?.processData(value)
                }
            }
            
            val gattInstance = mBluetoothGatt
            if (gattInstance != null) {
                processNextOp(gattInstance)
            }
        }
    }

    private val mLeScanCallback = object : ScanCallback() {
        @androidx.annotation.RequiresPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            
            // Report to UI for the scan list (even if name is null)
            val name = device.name ?: result.scanRecord?.deviceName
            Timber.d("Scan: Found device ${device.address} with name: $name")
            BleFeatures.connectionCallback?.onDeviceFound(device, name)
            
            val deviceName = device.name ?: return
            
            if (GlobalVar.bleDeviceName.isNotEmpty() && deviceName == GlobalVar.bleDeviceName) {
                Timber.d("Found target device: $deviceName")
                scanLeDevice(false)
                if (!GlobalVar.isBlueToothConnected) {
                    bluetoothDevice = device
                    if (device.bondState == BluetoothDevice.BOND_BONDED) {
                        connect(device.address)
                    } else {
                        registerReceiver(mPairReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
                        device.createBond()
                    }
                }
            }
        }
    }

    private val mPairReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (BluetoothDevice.ACTION_BOND_STATE_CHANGED == intent.getAction()) {
                val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                val prevState = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
                if (state == BluetoothDevice.BOND_BONDED && prevState == BluetoothDevice.BOND_BONDING) {
                    Timber.d("Device bonded")
                    bluetoothDevice?.let { this@BleService.connect(it.address) }
                    try { this@BleService.unregisterReceiver(this) } catch (e: Exception) {}
                }
            }
        }
    }

    override fun onCreate() {
        Timber.d("BleService onCreate")
        super.onCreate()
        Companion.mContext = this
        BleFeatures.listenMusic(this, this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.action?.let { action ->
            when (action) {
                ACTION_START_BLE -> {
                    shouldConnect = true
                    initialize()
                }
                ACTION_CONNECT -> {
                    shouldConnect = true
                    scanLeDevice(true)
                }
                ACTION_DISCONNECT -> {
                    shouldConnect = false
                    disconnect()
                }
                ACTION_START_FOREGROUND -> {
                    startForegroundService()
                }
                BleFeatures.STOP_SERVICE -> {
                    shouldConnect = false
                    disconnect()
                    stopSelf()
                }
                else -> {}
            }
        }
        return START_STICKY
    }

    private fun startForegroundService() {
        createNotificationChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Freedom Ride Connect")
            .setContentText("Connected to your vehicle")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        
        startForeground(NOTIFICATION_ID, notification)
        
        BleFeatures.iphoneState = this
        BleFeatures.navigationCallback = this
        BleFeatures.listenPhone(this, true)
        BleFeatures.listenMusic(this, this)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_ID,
                "Freedom BLE Service Channel",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    fun initialize(): Boolean {
        mBluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        mBluetoothAdapter = mBluetoothManager?.adapter
        if (mBluetoothAdapter == null) return false
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Timber.e("Missing BLUETOOTH_SCAN permission")
                return false
            }
        }
        
        scanLeDevice(true)
        return true
    }

    fun scanLeDevice(enable: Boolean) {
        val scanner = mBluetoothAdapter?.bluetoothLeScanner ?: return
        bluetoothLeScanner = scanner
        if (enable) {
            mHandler.postDelayed({
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        scanner.stopScan(mLeScanCallback)
                    }
                } else {
                    scanner.stopScan(mLeScanCallback)
                }
                BleFeatures.connectionCallback?.onScanning(false)
                if (!GlobalVar.isBlueToothConnected && GlobalVar.bleDeviceAddress.isNotEmpty()) {
                    startAutoConnect(GlobalVar.bleDeviceAddress)
                }
            }, 10000)
            BleFeatures.connectionCallback?.onScanning(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    scanner.startScan(null, ScanSettings.Builder().build(), mLeScanCallback)
                }
            } else {
                scanner.startScan(null, ScanSettings.Builder().build(), mLeScanCallback)
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    scanner.stopScan(mLeScanCallback)
                }
            } else {
                scanner.stopScan(mLeScanCallback)
            }
            BleFeatures.connectionCallback?.onScanning(false)
        }
    }

    fun connect(address: String): Boolean {
        val adapter = mBluetoothAdapter ?: return false
        val device = adapter.getRemoteDevice(address) ?: return false
        
        @android.annotation.SuppressLint("MissingPermission")
        if (address == GlobalVar.bleDeviceAddress && mBluetoothGatt != null) {
            return mBluetoothGatt?.connect() ?: false
        }
        
        mBluetoothGatt = device.connectGatt(this, false, mGattCallback)
        GlobalVar.bleDeviceAddress = address
        return true
    }

    fun startAutoConnect(address: String): Boolean {
        val adapter = mBluetoothAdapter ?: return false
        val device = adapter.getRemoteDevice(address) ?: return false
        
        @android.annotation.SuppressLint("MissingPermission")
        if (address == GlobalVar.bleDeviceAddress && mBluetoothGatt != null) {
            mBluetoothGatt?.disconnect()
            try { Thread.sleep(1000) } catch (e: Exception) {}
        }
        
        mBluetoothGatt = device.connectGatt(this, true, mGattCallback)
        GlobalVar.bleDeviceAddress = address
        return true
    }

    fun disconnect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                mBluetoothGatt?.disconnect()
            }
        } else {
            mBluetoothGatt?.disconnect()
        }
        mBluetoothGatt?.close()
        mBluetoothGatt = null
        GlobalVar.isBlueToothConnected = false
    }

    private fun startControlsTimer() {
        readScheduler?.shutdownNow()
        readScheduler = Executors.newSingleThreadScheduledExecutor()
        readScheduler?.scheduleAtFixedRate({
            if (GlobalVar.isBlueToothConnected && GlobalVar.CONTROL_CHAR != null && GlobalVar.isMTUIncreased) {
                readFlag = false
                readCharacteristic(GlobalVar.CONTROL_CHAR!!)

                // Regular periodic status update
                sendStatusUpdate()

                // Watchdog for GATT queue
                if (System.currentTimeMillis() - millisec >= 3000) {
                    millisec = System.currentTimeMillis()
                    if (writeCounter == writeCounterCheck && gattOpQueue.isNotEmpty()) {
                        val head = gattOpQueue.peek()
                        Timber.w("GATT queue stalled! Dropping head [${head?.characteristic?.uuid}] size=${gattOpQueue.size}")
                        mBluetoothGatt?.let { gatt -> 
                            synchronized(gattOpQueue) {
                                if (gattOpQueue.isNotEmpty()) gattOpQueue.poll()
                                isGattBusy = false
                            }
                            processNextOp(gatt) 
                        }
                    }
                    writeCounterCheck = writeCounter
                }
            }
        }, 0, 1500, TimeUnit.MILLISECONDS)
    }

    // Unused legacy methods - redirected to unified queue
    fun readCharacteristicLegacy(characteristic: BluetoothGattCharacteristic) {
        readCharacteristic(characteristic)
    }

    private fun mapGattServices(services: List<BluetoothGattService>) {
        Timber.d("Mapping GATT Services...")
        for (service in services) {
            Timber.d("Service: ${service.uuid}")
            for (char in service.characteristics) {
                Timber.d("  Characteristic: ${char.uuid}")
                when (char.uuid.toString()) {
                    GlobalVar.GENERAL -> { GlobalVar.GENERAL_CHAR = char; Timber.d("    -> Matched GENERAL") }
                    GlobalVar.MISSED_CALL -> { GlobalVar.MISSED_CALL_CHAR = char; Timber.d("    -> Matched MISSED_CALL") }
                    GlobalVar.TBT_INFO -> { GlobalVar.TBT_INFO_CHAR = char; Timber.d("    -> Matched TBT_INFO") }
                    GlobalVar.MEDIA_INFO -> { GlobalVar.MEDIA_INFO_CHAR = char; Timber.d("    -> Matched MEDIA_INFO") }
                    GlobalVar.ALERTS_INFO -> { GlobalVar.ALERTS_INFO_CHAR = char; Timber.d("    -> Matched ALERTS_INFO") }
                    GlobalVar.CONTROL -> { GlobalVar.CONTROL_CHAR = char; Timber.d("    -> Matched CONTROL") }
                }
            }
        }
    }

    // IPhoneState implementations
    override fun onSignalStrengthChange(level: Int) {}
    override fun onBatteryPercentageChange(pct: Int) {}
    override fun onHeadsetConnected() {}
    override fun onHeadsetDisconnected() {}
    override fun onBluetoothDisconnected() { disconnect() }
    
    override fun onSmsReceived(context: Context, number: String) {
        if (GlobalVar.isBlueToothConnected) {
            GlobalVar.smsCount++
            ContactsUtil.getContactName(this, number, object : ContactCallback {
                override fun result(name: String) {
                    val finalName = if (name.isBlank()) number else name
                    val frame = CallFrame.alertsFrame(Alert.SMS, finalName, System.currentTimeMillis())
                    GlobalVar.ALERTS_INFO_CHAR?.let { prepareCharAndWrite(it, frame) }
                }
            })
        }
    }

    override fun onNotificationRecieved(context: Context, name: String) {
        if (GlobalVar.isBlueToothConnected) {
            GlobalVar.smsCount++
            val frame = CallFrame.alertsFrame(Alert.WAPP, name, System.currentTimeMillis())
            GlobalVar.ALERTS_INFO_CHAR?.let { prepareCharAndWrite(it, frame) }
        }
    }

    override fun onIncoming(context: Context, number: String, date: Date) {
        GlobalVar.callState = CallState.INCOMING_CALL
        GlobalVar.callerNumber = number
        ContactsUtil.getContactName(context, number, object : ContactCallback {
            override fun result(name: String) {
                GlobalVar.callerName = if (name.isBlank()) number else name
            }
        })
    }

    override fun onIncomingCallStarted(context: Context, number: String, date: Date) {
        GlobalVar.callState = CallState.ACTIVE_CALL
    }

    override fun onOutgoingCallStarted(context: Context, number: String, date: Date) {
        GlobalVar.callState = CallState.OUTGOING_CALL
        ContactsUtil.getContactName(context, number, object : ContactCallback {
            override fun result(name: String) {
                GlobalVar.callerName = if (name.isBlank()) number else name
            }
        })
    }

    override fun onIncomingCallEnded(context: Context, number: String, start: Date, end: Date) {
        GlobalVar.callState = CallState.NO_CALL
    }

    override fun onOutgoingCallEnded(context: Context, number: String, start: Date, end: Date) {
        GlobalVar.callState = CallState.NO_CALL
    }

    override fun onMissedCall(context: Context, number: String, date: Date) {
        if (GlobalVar.isBlueToothConnected) {
            GlobalVar.missedCallCount++
            ContactsUtil.getContactName(context, number, object : ContactCallback {
                override fun result(name: String) {
                    val finalName = if (name.isBlank()) number else name
                    val frame = CallFrame.missedCallFrame(finalName, number, System.currentTimeMillis())
                    GlobalVar.MISSED_CALL_CHAR?.let { prepareCharAndWrite(it, frame) }
                }
            })
        }
    }

    // NavigationCallback implementations
    override fun onNavigationStart() {
        GlobalVar.gpsStatus = GpsStatus.ACTIVE
        val frame = CallFrame.tbtInfo(1, 0, 0, 0, 0, 0, 0, 20, DistanceUnits.KM.value, 0, "")
        GlobalVar.TBT_INFO_CHAR?.let { prepareCharAndWrite(it, frame) }
    }

    override fun onNavigationStop() {
        GlobalVar.gpsStatus = GpsStatus.NOT_ACTIVE
        val frame = CallFrame.tbtInfo(0, 0, 0, 0, 0, 0, 0, 20, DistanceUnits.KM.value, 0, "")
        GlobalVar.TBT_INFO_CHAR?.let { prepareCharAndWrite(it, frame) }
    }

    override fun onDestinationReached() {
        val frame = CallFrame.tbtInfo(1, PrimaryTurns.DESTINATION_REACHED.value, 0, 0, 0, 0, 0, 0, DistanceUnits.KM.value, 0, "")
        GlobalVar.TBT_INFO_CHAR?.let { prepareCharAndWrite(it, frame) }
    }

    override fun onNavigationProgress(maneuver: Int, distanceToTurn: Int, distanceLeft: Double, etaSeconds: Int, instruction: String) {
        // This will be used by our Google Maps parser
        val distShort = distanceToTurn.coerceAtMost(65535).toShort()
        val totalDistShort = (distanceLeft * 10).toInt().coerceAtMost(65535).toShort()
        val frame = CallFrame.tbtInfo(1, maneuver, 0, 0, distShort, 0, 0, totalDistShort, DistanceUnits.KM.value, 0, instruction)
        GlobalVar.TBT_INFO_CHAR?.let { prepareCharAndWrite(it, frame) }
    }

    override fun onGpsStateChange(isActive: Boolean) {
        GlobalVar.gpsStatus = if (isActive) GpsStatus.ACTIVE else GpsStatus.SEARCHING
    }

    // Debounce helpers for music writes
    private var lastProgressWriteMs = 0L
    private val musicMetaDebounceHandler = Handler(Looper.getMainLooper())
    private val musicMetaDebounceRunnable = Runnable { sendMusicInfoNow() }

    private fun sendMusicInfoNow() {
        if (!GlobalVar.isBlueToothConnected || GlobalVar.MEDIA_INFO_CHAR == null) return
        val totalDuration = if (GlobalVar.currentMusicTotalDuration == 0) GlobalVar.inbuiltMusicTotalDuration else GlobalVar.currentMusicTotalDuration
        val frame = CallFrame.musicInfoFrame(
            GlobalVar.songName, GlobalVar.songAlbum, GlobalVar.songArtist,
            GlobalVar.currentMusicDuration, totalDuration, GlobalVar.playStatus
        )
        prepareCharAndWrite(GlobalVar.MEDIA_INFO_CHAR!!, frame)
    }

    private fun scheduleMusicInfoWrite(immediate: Boolean = false) {
        musicMetaDebounceHandler.removeCallbacks(musicMetaDebounceRunnable)
        musicMetaDebounceHandler.postDelayed(musicMetaDebounceRunnable, if (immediate) 0L else 300L)
    }

    // MusicCallback implementations
    override fun onActiveSessionFound(context: Context) {}

    override fun onCurrentPositionChange(i: Int, position: Long) {
        GlobalVar.currentMusicDuration = if (position < 1000) 0 else (position / 1000).toInt()
        val totalDuration = if (GlobalVar.currentMusicTotalDuration == 0) GlobalVar.inbuiltMusicTotalDuration else GlobalVar.currentMusicTotalDuration
        Timber.d("Music Progress: ${GlobalVar.currentMusicDuration}/$totalDuration")
        // Throttle progress writes to once per 5s — avoid flooding queue every 1s tick
        val now = System.currentTimeMillis()
        if (now - lastProgressWriteMs >= 5000) {
            lastProgressWriteMs = now
            scheduleMusicInfoWrite(immediate = true)
        }
    }

    override fun onCurrentSessionDestroyed() {
        GlobalVar.songName = ""
        GlobalVar.playStatus = PlayStatus.NONE
        if (GlobalVar.isBlueToothConnected && GlobalVar.MEDIA_INFO_CHAR != null) {
            val frame = CallFrame.musicInfoFrame("", "", "", 0, 0, PlayStatus.NONE)
            prepareCharAndWrite(GlobalVar.MEDIA_INFO_CHAR!!, frame)
        }
    }

    override fun onMetadataChange(title: String, i: Int, artist: String, album: String, duration: Long, bitmap: Bitmap?) {
        Timber.d("Music Metadata: $title by $artist")
        GlobalVar.currentMusicTotalDuration = (duration / 1000).toInt()
        GlobalVar.songName = title
        GlobalVar.songAlbum = album
        GlobalVar.songArtist = artist
        GlobalVar.currentMusicDuration = 0
        // Debounce: rapid callbacks on song change collapse into one write after 300ms
        scheduleMusicInfoWrite()
    }

    override fun onPlaybackStateChange(playStatus: PlayStatus) {
        Timber.d("Music State: $playStatus")
        if (GlobalVar.playStatus != playStatus) {
            GlobalVar.playStatus = playStatus
            // Debounce alongside any pending metadata write
            scheduleMusicInfoWrite()
        }
    }

    override fun onSessionReady(packageName: String) {
        Timber.d("Music session ready: $packageName")
        BleFeatures.mMediaSessionListener?.mController?.let { controller ->
            val metadata = controller.metadata
            val title = metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: ""
            val artist = metadata?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: ""
            val album = metadata?.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM) ?: ""
            val duration = metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            
            onMetadataChange(title, 0, artist, album, duration, null)
        }
    }

    override fun onDestroy() {
        disconnect()
        readScheduler?.shutdownNow()
        super.onDestroy()
    }
}
