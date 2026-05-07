package com.sakthisaran.freedon.utils

import com.sakthisaran.freedon.ble.GlobalVar
import com.sakthisaran.freedon.enums.Alert
import com.sakthisaran.freedon.enums.CallState
import com.sakthisaran.freedon.enums.music.PlayStatus
import com.sakthisaran.freedon.utils.Util
import java.nio.charset.StandardCharsets

object CallFrame {
    private var heartbeat: Int = 0

    fun phoneStatusNew(): ByteArray {
        heartbeat++
        // Reduced to 26 bytes to match bike's characteristic limit
        val bArr = ByteArray(26)
        bArr[0] = getStatusByteZero().toByte()
        bArr[1] = getStatusByteOne().toByte()
        bArr[2] = GlobalVar.signalStrength.toByte()
        bArr[3] = (if (GlobalVar.callState == CallState.ACTIVE_CALL) 1 else 0).toByte()
        bArr[4] = (if (GlobalVar.callState == CallState.ACTIVE_CALL) 0 else 1).toByte()
        
        // Byte 10-24: Caller Name (limited to 14 chars to fit in 26 bytes)
        if (GlobalVar.callState == CallState.ACTIVE_CALL || GlobalVar.callState == CallState.INCOMING_CALL) {
            val callerNameClean = GlobalVar.callerName.replace(Regex("[\\p{So}\\p{Cn}\\-+^]"), "")
            val bytes = callerNameClean.toByteArray(StandardCharsets.UTF_8)
            val len = Math.min(bytes.size, 14)
            bArr[10] = len.toByte()
            System.arraycopy(bytes, 0, bArr, 11, len)
        } else {
            GlobalVar.callProgressCount = 0
        }
        
        // Heartbeat at the end of the 26-byte frame
        bArr[25] = heartbeat.toByte()
        return bArr
    }

    fun musicInfoFrame(
        title: String?,
        album: String?,
        artist: String?,
        position: Int,
        duration: Int,
        playStatus: PlayStatus
    ): ByteArray {
        val bArr = ByteArray(105)
        bArr[0] = 1
        
        title?.let {
            val bytes = it.toByteArray(StandardCharsets.UTF_8)
            val len = Math.min(bytes.size, 32)
            bArr[1] = len.toByte()
            System.arraycopy(bytes, 0, bArr, 2, len)
        }
        
        album?.let {
            val bytes = it.toByteArray(StandardCharsets.UTF_8)
            val len = Math.min(bytes.size, 32)
            bArr[34] = len.toByte()
            System.arraycopy(bytes, 0, bArr, 35, len)
        }
        
        artist?.let {
            val bytes = it.toByteArray(StandardCharsets.UTF_8)
            val len = Math.min(bytes.size, 32)
            bArr[67] = len.toByte()
            System.arraycopy(bytes, 0, bArr, 68, len)
        }
        
        val posBytes = Util.toBytes(position.toShort())
        bArr[100] = posBytes[0]
        bArr[101] = posBytes[1]
        
        val durBytes = Util.toBytes(duration.toShort())
        bArr[102] = durBytes[0]
        bArr[103] = durBytes[1]
        
        bArr[104] = playStatus.value.toByte()
        return bArr
    }

    fun tbtInfo(
        i: Int,
        i2: Int,
        i3: Int,
        i4: Int,
        s: Short,
        b: Byte,
        b2: Byte,
        s2: Short,
        i5: Int,
        i6: Int,
        str: String
    ): ByteArray {
        val bArr = ByteArray(49)
        bArr[0] = (i or (i4 shl 4) or (i3 shl 7)).toByte()
        bArr[1] = i2.toByte()
        
        val distBytes = Util.toBytes(s)
        bArr[2] = distBytes[0]
        bArr[3] = distBytes[1]
        
        bArr[4] = b
        bArr[5] = ((i6 shl 4) or b2.toInt()).toByte()
        
        val totalDistBytes = Util.shortToBytes(s2)
        bArr[6] = totalDistBytes[0]
        bArr[7] = totalDistBytes[1]
        
        bArr[8] = (i5 or (GlobalVar.gpsStatus.value shl 2)).toByte()
        bArr[9] = GlobalVar.takeMeHomeAck.toByte()
        
        var bytes = str.toByteArray(StandardCharsets.US_ASCII)
        if (str.length > 32) {
            bytes = (str.substring(0, 29) + "..").toByteArray(StandardCharsets.US_ASCII)
        }
        val len = Math.min(bytes.size, 31)
        bArr[10] = len.toByte()
        System.arraycopy(bytes, 0, bArr, 11, len)
        
        return bArr
    }

    private fun getStatusByteZero(): Int {
        val headset = if (GlobalVar.isHeadsetConnected) 1 else 0
        // Removed 0xC0 mask to match bike's raw volume reporting
        return (headset shl 4) or (GlobalVar.currentVolume and 0x0F)
    }

    private fun getStatusByteOne(): Int {
        return GlobalVar.callState.value or (GlobalVar.batteryPercentage shl 3)
    }

    fun missedCallFrame(name: String, number: String, timestamp: Long): ByteArray {
        val bArr = ByteArray(74)
        bArr[0] = 1
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        val numBytes = number.toByteArray(StandardCharsets.UTF_8)
        
        val nameLen = Math.min(nameBytes.size, 32)
        bArr[1] = nameLen.toByte()
        System.arraycopy(nameBytes, 0, bArr, 2, nameLen)
        
        val numLen = Math.min(numBytes.size, 18)
        bArr[34] = numLen.toByte()
        System.arraycopy(numBytes, 0, bArr, 35, numLen)
        
        return bArr
    }

    fun alertsFrame(alert: Alert, name: String, timestamp: Long): ByteArray {
        val bArr = ByteArray(40)
        bArr[0] = alert.value.toByte()
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        val len = Math.min(nameBytes.size, 32)
        bArr[1] = len.toByte()
        System.arraycopy(nameBytes, 0, bArr, 2, len)
        return bArr
    }
}
