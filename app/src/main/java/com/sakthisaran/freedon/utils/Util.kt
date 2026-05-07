package com.sakthisaran.freedon.utils

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Util {
    fun bitExtracted(i: Int, i2: Int, i3: Int): Int {
        return (i shr (i3 - 1)) and ((1 shl i2) - 1)
    }

    fun getShort(bArr: ByteArray): Short {
        val b = bArr[0]
        return ((bArr[1].toInt() and 255) or (b.toInt() shl 8)).toShort()
    }

    fun toBytes(s: Short): ByteArray {
        return byteArrayOf(
            ((65280 and s.toInt()) shr 8).toByte(),
            (s.toInt() and 255).toByte()
        )
    }

    fun shortToBytes(s: Short): ByteArray {
        return byteArrayOf(
            ((s.toInt() ushr 8) and 255).toByte(),
            (s.toInt() and 255).toByte()
        )
    }

    fun decodeHexString(str: String): ByteArray {
        if (str.length % 2 == 1) {
            throw IllegalArgumentException("Invalid hexadecimal String supplied.")
        }
        val bArr = ByteArray(str.length / 2)
        var i = 0
        while (i < str.length) {
            val i2 = i + 2
            bArr[i / 2] = hexToByte(str.substring(i, i2))
            i = i2
        }
        return bArr
    }

    fun byteToHex(b: Byte): String {
        return String.format("%02x", b)
    }

    fun hexToByte(str: String): Byte {
        return Integer.parseInt(str, 16).toByte()
    }

    fun bytesToHex(bytes: ByteArray): String {
        return bytes.joinToString(" ") { byteToHex(it) }
    }

    fun to4Bytes(j: Long): ByteArray {
        return byteArrayOf(
            (255L and j).toByte(),
            ((65280L and j) shr 8).toByte(),
            ((16711680L and j) shr 16).toByte(),
            ((j and -16777216L) shr 16).toByte() // Note: the original code had >> 16 for both index 2 and 3, which is likely a bug or specific to the protocol
        )
    }

    fun longToBytes(j: Long): ByteArray {
        val byteBufferAllocate = ByteBuffer.allocate(8)
        byteBufferAllocate.putLong(j)
        return byteBufferAllocate.array()
    }
}
