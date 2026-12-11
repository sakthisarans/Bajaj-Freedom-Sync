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
import com.sakthisaran.freedon.utils.MessageAlertFilter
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
        private val CLIENT_CHARACTERISTIC_CONFIG =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        enum class OpType { READ, WRITE, DESCRIPTOR }
        data class BleOp(
            val type: OpType,
            val characteristic: BluetoothGattCharacteristic,
            val data: ByteArray? = null,
            val descriptor: BluetoothGattDescriptor? = null
        )
        
        private var mBluetoothGatt: BluetoothGatt? = null
        private var mContext: Context? = null
        private val gattOpQueue: Queue<BleOp> = LinkedList()
        private var isGattBusy = false
        private val mainHandler = Handler(Looper.getMainLooper())
        private var lastOpTime = 0L

        fun prepareCharAndWrite(characteristic: BluetoothGattCharacteristic, data: ByteArray) {
            if (!GlobalVar.isBlueToothConnected || !GlobalVar.isMTUIncreased) return

            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

            if (characteristic.uuid.toString() == GlobalVar.TBT_INFO) {
                synchronized(gattOpQueue) {
                    removeQueuedWrites(characteristic.uuid)
                }
            }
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
                    if (gattOpQueue.any {
                            it.type == OpType.READ && it.characteristic.uuid == characteristic.uuid
                        }
                    ) {
                        return
                    }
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
                    removeQueuedWrites(GlobalVar.GENERAL_CHAR!!.uuid)
                }

                val statusFrame = CallFrame.phoneStatusNew()
                Timber.d("[STATUS] Update: (Vol=${GlobalVar.currentVolume}, Call=${GlobalVar.callState})")
                prepareCharAndWrite(GlobalVar.GENERAL_CHAR!!, statusFrame)
            }
        }

        private fun removeQueuedWrites(uuid: UUID) {
            val iterator = gattOpQueue.iterator()
            var activeOperation = isGattBusy
            while (iterator.hasNext()) {
                val op = iterator.next()
                if (activeOperation) {
                    activeOperation = false
                } else if (op.type == OpType.WRITE && op.characteristic.uuid == uuid) {
                    iterator.remove()
                }
            }
        }

        private fun processNextOp(gatt: BluetoothGatt) {
            mainHandler.post {
                synchronized(gattOpQueue) {
                    if (gatt !== mBluetoothGatt || isGattBusy || gattOpQueue.isEmpty()) return@post
                    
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

                    when (next.type) {
                        OpType.WRITE -> performWrite(gatt, next)
                        OpType.READ -> performRead(gatt, next)
                        OpType.DESCRIPTOR -> performDescriptorWrite(gatt, next)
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

        @Suppress("DEPRECATION")
        private fun performDescriptorWrite(gatt: BluetoothGatt, op: BleOp) {
            val descriptor = op.descriptor
            val value = op.data ?: byteArrayOf()
            if (descriptor == null) {
                synchronized(gattOpQueue) {
                    if (gattOpQueue.peek() == op) gattOpQueue.poll()
                    isGattBusy = false
                }
                processNextOp(gatt)
                return
            }

            try {
                val success = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
                } else {
                    descriptor.value = value
                    gatt.writeDescriptor(descriptor)
                }
                if (!success) {
                    Timber.w("[BLE] Control notification descriptor write rejected")
                    synchronized(gattOpQueue) {
                        if (gattOpQueue.peek() == op) gattOpQueue.poll()
                        isGattBusy = false
                    }
                    processNextOp(gatt)
                }
            } catch (e: Exception) {
                Timber.e(e, "Error writing BLE descriptor")
                synchronized(gattOpQueue) {
                    if (gattOpQueue.peek() == op) gattOpQueue.poll()
                    isGattBusy = false
                }
                processNextOp(gatt)
            }
        }
    }

    private var mBluetoothManager: BluetoothManager? = null
    private var mBluetoothAdapter: BluetoothAdapter? = null
    private var bluetoothLeScanner: BluetoothLeScanner? = null
    private var bluetoothDevice: BluetoothDevice? = null
    private var mHandler: Handler = Handler(Looper.getMainLooper())
    
    private var shouldConnect = true
    private val reconnectBackoffMs = longArrayOf(1500, 2500, 4000, 6000, 8000)
    private var reconnectAttempt = 0
    private var pendingReconnectRunnable: Runnable? = null
    private var scanTimeoutRunnable: Runnable? = null
    private var connectionReadyRunnable: Runnable? = null
    private var isScanning = false
    private var isSecondCall = false
    private var resetQueueTimer = 2
    private var readFlag = false
    @Volatile private var controlNotificationsEnabled = false
    private var readScheduler: ScheduledExecutorService? = null
    
    private var writeCounter: Long = 1
    private var writeCounterCheck: Long = 1
    private var millisec: Long = 1

    private val mGattCallback = object : BluetoothGattCallback() {
        @android.annotation.SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== mBluetoothGatt) {
                Timber.w("Ignoring callback from stale GATT connection")
                return
            }

            Timber.i("GATT state changed: status=$status state=$newState")
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                cancelPendingReconnect()
                if (!gatt.discoverServices()) {
                    handleGattDrop(gatt, "discoverServices rejected")
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                handleGattDrop(gatt, "connection state=$newState status=$status")
            }
        }

        @android.annotation.SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== mBluetoothGatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                mapGattServices(gatt.services)
                gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                gatt.requestMtu(256)
                scheduleConnectionReady(gatt)
            } else {
                handleGattDrop(gatt, "service discovery status=$status")
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (gatt === mBluetoothGatt && status == BluetoothGatt.GATT_SUCCESS) {
                Timber.d("MTU changed to $mtu")
                GlobalVar.isMTUIncreased = true
                enableControlNotifications(gatt)
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (gatt !== mBluetoothGatt) return
            synchronized(gattOpQueue) {
                if (gattOpQueue.peek()?.descriptor == descriptor) {
                    gattOpQueue.poll()
                }
                isGattBusy = false
            }

            if (descriptor.characteristic?.uuid?.toString() == GlobalVar.CONTROL) {
                controlNotificationsEnabled = status == BluetoothGatt.GATT_SUCCESS
                if (controlNotificationsEnabled) {
                    Timber.i("Subscribed to bike CONTROL notifications")
                    GlobalVar.CONTROL_CHAR?.let(::readCharacteristic)
                } else {
                    Timber.w("CONTROL notification subscription failed; using periodic reads")
                }
            }
            processNextOp(gatt)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (gatt !== mBluetoothGatt) return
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
            if (gatt !== mBluetoothGatt) return
            onCharacteristicRead(gatt, characteristic, characteristic.value ?: byteArrayOf(), status)
        }

        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (gatt !== mBluetoothGatt) return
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
                    handleControlData(gatt, characteristic, value)
                }
            }
            
            val gattInstance = mBluetoothGatt
            if (gattInstance != null) {
                processNextOp(gattInstance)
            }
        }

        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (gatt !== mBluetoothGatt) return
            handleControlData(gatt, characteristic, characteristic.value ?: byteArrayOf())
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (gatt !== mBluetoothGatt) return
            handleControlData(gatt, characteristic, value)
        }
    }

    private fun handleControlData(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray
    ) {
        if (gatt !== mBluetoothGatt || characteristic.uuid.toString() != GlobalVar.CONTROL || value.isEmpty()) return
        readFlag = true
        resetQueueTimer = 2
        BleFeatures.controls?.processData(value)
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
                        if (!connect(device.address)) {
                            scheduleReconnect("scan connect failed")
                        }
                    } else {
                        registerReceiver(mPairReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
                        device.createBond()
                    }
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            Timber.e("BLE scan failed with error $errorCode")
            scanLeDevice(false)
            if (GlobalVar.bleDeviceAddress.isNotEmpty()) {
                scheduleReconnect("scan failed with error $errorCode")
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
        when (intent?.action) {
            ACTION_START_BLE -> {
                shouldConnect = true
                cancelPendingReconnect()
                ensureForeground()
                initialize()
            }
            ACTION_CONNECT -> {
                shouldConnect = true
                cancelPendingReconnect()
                ensureForeground()
                scanLeDevice(true)
            }
            ACTION_DISCONNECT -> {
                shouldConnect = false
                disconnect()
            }
            ACTION_START_FOREGROUND -> {
                ensureForeground()
            }
            BleFeatures.STOP_SERVICE -> {
                shouldConnect = false
                disconnect()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            null -> {
                shouldConnect = true
                ensureForeground()
                initialize()
            }
            else -> Unit
        }
        return START_STICKY
    }

    private fun ensureForeground() {
        createNotificationChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Freedom Ride Connect")
            .setContentText("Maintaining your vehicle connection")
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
                NotificationManager.IMPORTANCE_LOW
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
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != android.content.pm.PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                Timber.e("Missing Bluetooth scan/connect permission")
                return false
            }
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Timber.e("Missing location permission required for BLE scanning")
            return false
        }
        
        scanLeDevice(true)
        return true
    }

    fun scanLeDevice(enable: Boolean) {
        val scanner = mBluetoothAdapter?.bluetoothLeScanner ?: return
        bluetoothLeScanner = scanner
        if (enable) {
            cancelScanTimeout()
            stopScan(scanner)
            val timeout = Runnable {
                scanTimeoutRunnable = null
                stopScan(scanner)
                BleFeatures.connectionCallback?.onScanning(false)
                if (shouldConnect && !GlobalVar.isBlueToothConnected &&
                    mBluetoothGatt == null && GlobalVar.bleDeviceAddress.isNotEmpty()
                ) {
                    scheduleReconnect("scan timeout")
                }
            }
            scanTimeoutRunnable = timeout
            mHandler.postDelayed(timeout, 10000)
            try {
                scanner.startScan(null, ScanSettings.Builder().build(), mLeScanCallback)
                isScanning = true
                BleFeatures.connectionCallback?.onScanning(true)
            } catch (e: SecurityException) {
                Timber.e(e, "Permission denied while starting BLE scan")
                cancelScanTimeout()
                BleFeatures.connectionCallback?.onScanning(false)
            } catch (e: IllegalStateException) {
                Timber.e(e, "Unable to start BLE scan")
                cancelScanTimeout()
                BleFeatures.connectionCallback?.onScanning(false)
            }
        } else {
            cancelScanTimeout()
            stopScan(scanner)
            BleFeatures.connectionCallback?.onScanning(false)
        }
    }

    private fun stopScan(scanner: BluetoothLeScanner?) {
        if (!isScanning || scanner == null) return
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                scanner.stopScan(mLeScanCallback)
            }
        } catch (e: SecurityException) {
            Timber.w(e, "Permission denied while stopping BLE scan")
        } catch (e: IllegalStateException) {
            Timber.w(e, "BLE scan was already stopped")
        } finally {
            isScanning = false
        }
    }

    private fun cancelScanTimeout() {
        scanTimeoutRunnable?.let { mHandler.removeCallbacks(it) }
        scanTimeoutRunnable = null
    }

    private fun cancelPendingReconnect() {
        pendingReconnectRunnable?.let { mHandler.removeCallbacks(it) }
        pendingReconnectRunnable = null
    }

    private fun scheduleReconnect(reason: String) {
        if (!shouldConnect || GlobalVar.bleDeviceAddress.isBlank() || pendingReconnectRunnable != null) return

        val delay = reconnectBackoffMs[minOf(reconnectAttempt, reconnectBackoffMs.lastIndex)]
        reconnectAttempt++
        Timber.w("Scheduling BLE reconnect: reason=$reason attempt=$reconnectAttempt delay=${delay}ms")
        val reconnect = Runnable {
            pendingReconnectRunnable = null
            if (shouldConnect && !GlobalVar.isBlueToothConnected && mBluetoothGatt == null) {
                openGatt(GlobalVar.bleDeviceAddress)
            }
        }
        pendingReconnectRunnable = reconnect
        mHandler.postDelayed(reconnect, delay)
    }

    private fun openGatt(address: String): Boolean {
        val adapter = mBluetoothAdapter ?: return false
        controlNotificationsEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            Timber.e("Missing BLUETOOTH_CONNECT permission")
            return false
        }
        if (!adapter.isEnabled) {
            Timber.w("Cannot connect while Bluetooth is disabled")
            scheduleReconnect("Bluetooth disabled")
            return false
        }

        return try {
            val device = adapter.getRemoteDevice(address)
            GlobalVar.bleDeviceAddress = address
            val gatt = device.connectGatt(this, false, mGattCallback)
            if (gatt == null) {
                Timber.e("connectGatt returned null for $address")
                scheduleReconnect("connectGatt returned null")
                false
            } else {
                mBluetoothGatt = gatt
                true
            }
        } catch (e: IllegalArgumentException) {
            Timber.e(e, "Invalid BLE device address: $address")
            false
        } catch (e: SecurityException) {
            Timber.e(e, "Permission denied while connecting to $address")
            false
        }
    }

    private fun handleGattDrop(gatt: BluetoothGatt, reason: String) {
        if (gatt !== mBluetoothGatt) return
        Timber.w("BLE GATT dropped: $reason")
        connectionReadyRunnable?.let { mHandler.removeCallbacks(it) }
        connectionReadyRunnable = null
        GlobalVar.isBlueToothConnected = false
        GlobalVar.isMTUIncreased = false
        controlNotificationsEnabled = false
        BleFeatures.connectionCallback?.onStateChange(false)
        BleFeatures.resetSavedValues()
        readScheduler?.shutdownNow()
        readScheduler = null
        synchronized(gattOpQueue) {
            gattOpQueue.clear()
            isGattBusy = false
        }
        closeGatt(gatt)
        scheduleReconnect(reason)
    }

    private fun closeGatt(gatt: BluetoothGatt) {
        if (mBluetoothGatt === gatt) mBluetoothGatt = null
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                gatt.disconnect()
            }
        } catch (e: SecurityException) {
            Timber.w(e, "Permission denied while disconnecting stale GATT")
        } catch (e: IllegalStateException) {
            Timber.w(e, "Unable to disconnect stale GATT")
        }
        try {
            gatt.close()
        } catch (e: SecurityException) {
            Timber.w(e, "Permission denied while closing stale GATT")
        }
    }

    fun connect(address: String): Boolean {
        if (address.isBlank()) return false
        cancelPendingReconnect()
        reconnectAttempt = 0
        if (mBluetoothGatt != null && GlobalVar.bleDeviceAddress == address) return true
        mBluetoothGatt?.let { closeGatt(it) }
        GlobalVar.bleDeviceAddress = address
        return openGatt(address)
    }

    fun disconnect() {
        cancelPendingReconnect()
        cancelScanTimeout()
        connectionReadyRunnable?.let { mHandler.removeCallbacks(it) }
        connectionReadyRunnable = null
        stopBleScan()
        mBluetoothGatt?.let { closeGatt(it) }
        GlobalVar.isBlueToothConnected = false
        GlobalVar.isMTUIncreased = false
        controlNotificationsEnabled = false
        BleFeatures.connectionCallback?.onStateChange(false)
        BleFeatures.resetSavedValues()
        readScheduler?.shutdownNow()
        readScheduler = null
        synchronized(gattOpQueue) {
            gattOpQueue.clear()
            isGattBusy = false
        }
    }

    private fun stopBleScan() {
        cancelScanTimeout()
        stopScan(bluetoothLeScanner)
    }

    private fun scheduleConnectionReady(gatt: BluetoothGatt) {
        connectionReadyRunnable?.let { mHandler.removeCallbacks(it) }
        val ready = Runnable {
            if (gatt === mBluetoothGatt && shouldConnect) {
                reconnectAttempt = 0
                GlobalVar.isBlueToothConnected = true
                BleFeatures.connectionCallback?.onStateChange(true)
                startControlsTimer()
            }
        }
        connectionReadyRunnable = ready
        mHandler.postDelayed(ready, 1200)
    }

    private fun startControlsTimer() {
        readScheduler?.shutdownNow()
        readScheduler = Executors.newSingleThreadScheduledExecutor()
        readScheduler?.scheduleAtFixedRate({
            if (GlobalVar.isBlueToothConnected && GlobalVar.CONTROL_CHAR != null && GlobalVar.isMTUIncreased) {
                if (!controlNotificationsEnabled) {
                    readFlag = false
                    readCharacteristic(GlobalVar.CONTROL_CHAR!!)
                }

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

    private fun enableControlNotifications(gatt: BluetoothGatt) {
        val characteristic = GlobalVar.CONTROL_CHAR ?: return
        val cccdValue = when {
            characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 ->
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            characteristic.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 ->
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            else -> {
                Timber.w("CONTROL characteristic does not support notifications; using periodic reads")
                return
            }
        }
        val descriptor = characteristic.getDescriptor(CLIENT_CHARACTERISTIC_CONFIG)
        if (descriptor == null) {
            Timber.w("CONTROL CCCD is missing; using periodic reads")
            return
        }
        if (!gatt.setCharacteristicNotification(characteristic, true)) {
            Timber.w("Unable to enable local CONTROL notifications; using periodic reads")
            return
        }

        controlNotificationsEnabled = false
        synchronized(gattOpQueue) {
            if (gattOpQueue.none {
                    it.type == OpType.DESCRIPTOR && it.descriptor?.uuid == descriptor.uuid
                }
            ) {
                gattOpQueue.add(BleOp(OpType.DESCRIPTOR, characteristic, cccdValue, descriptor))
            }
        }
        processNextOp(gatt)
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
    override fun onBluetoothDisconnected() {
        val gatt = mBluetoothGatt
        if (gatt != null) {
            handleGattDrop(gatt, "Bluetooth transport disconnected")
        } else {
            GlobalVar.isBlueToothConnected = false
            GlobalVar.isMTUIncreased = false
            controlNotificationsEnabled = false
            if (shouldConnect) scheduleReconnect("Bluetooth transport disconnected")
        }
    }
    
    override fun onSmsReceived(context: Context, number: String) {
        if (!GlobalVar.isBlueToothConnected) return
        if (!MessageAlertFilter.shouldAlert(context, number)) {
            Timber.d("[BLE_NOTIFY] Ignoring SMS alert because sender is outside the configured contacts")
            return
        }

        GlobalVar.smsCount++
        sendStatusUpdate()
        ContactsUtil.getContactName(this, number, object : ContactCallback {
            override fun result(name: String) {
                val finalName = if (name.isBlank()) number else name
                sendMessageAlert(Alert.SMS, finalName)
            }
        })
    }

    override fun onNotificationRecieved(context: Context, name: String, number: String) {
        if (!GlobalVar.isBlueToothConnected) return
        if (!MessageAlertFilter.shouldAlert(context, number, name)) {
            Timber.d("[BLE_NOTIFY] Ignoring WhatsApp alert because sender is outside the configured contacts")
            return
        }

        GlobalVar.smsCount++
        sendStatusUpdate()
        sendMessageAlert(Alert.WAPP, name)
    }

    private fun sendMessageAlert(alert: Alert, name: String) {
        val characteristic = GlobalVar.ALERTS_INFO_CHAR
        if (characteristic == null) {
            Timber.w("[BLE_NOTIFY] Cannot send message alert: ALERTS characteristic is unavailable")
            return
        }
        val frame = CallFrame.alertsFrame(alert, name, System.currentTimeMillis())
        Timber.d("[BLE_NOTIFY] Queuing $alert alert frame (${frame.size} bytes)")
        prepareCharAndWrite(characteristic, frame)
    }

    override fun onIncoming(context: Context, number: String, date: Date) {
        GlobalVar.callState = CallState.INCOMING_CALL
        GlobalVar.callerNumber = number
        GlobalVar.callerName = number.ifBlank { "Incoming call" }
        sendStatusUpdate()
        ContactsUtil.getContactName(context, number, object : ContactCallback {
            override fun result(name: String) {
                if (GlobalVar.callerNumber == number &&
                    (GlobalVar.callState == CallState.INCOMING_CALL || GlobalVar.callState == CallState.ACTIVE_CALL)
                ) {
                    GlobalVar.callerName = name.ifBlank { number.ifBlank { "Incoming call" } }
                    sendStatusUpdate()
                }
            }
        })
    }

    override fun onIncomingCallStarted(context: Context, number: String, date: Date) {
        GlobalVar.callState = CallState.ACTIVE_CALL
        sendStatusUpdate()
    }

    override fun onOutgoingCallStarted(context: Context, number: String, date: Date) {
        GlobalVar.callState = CallState.OUTGOING_CALL
        GlobalVar.callerNumber = number
        GlobalVar.callerName = number.ifBlank { "Outgoing call" }
        sendStatusUpdate()
        ContactsUtil.getContactName(context, number, object : ContactCallback {
            override fun result(name: String) {
                if (GlobalVar.callerNumber == number && GlobalVar.callState == CallState.OUTGOING_CALL) {
                    GlobalVar.callerName = name.ifBlank { number.ifBlank { "Outgoing call" } }
                    sendStatusUpdate()
                }
            }
        })
    }

    override fun onIncomingCallEnded(context: Context, number: String, start: Date, end: Date) {
        clearCallState()
    }

    override fun onOutgoingCallEnded(context: Context, number: String, start: Date, end: Date) {
        clearCallState()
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
        clearCallState()
    }

    private fun clearCallState() {
        GlobalVar.callState = CallState.NO_CALL
        GlobalVar.callerName = ""
        GlobalVar.callerNumber = ""
        sendStatusUpdate()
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
        // The reference updates playback progress once per second.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastProgressWriteMs >= 1000) {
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
        shouldConnect = false
        disconnect()
        readScheduler?.shutdownNow()
        super.onDestroy()
    }
}
