package com.archremote.app

import kotlin.math.min
import kotlin.math.sqrt

/**
 * Native Rust bridge (`libarchremote_core.so`) for touchpad physics, protocol encoding,
 * stream telemetry, and Wake-on-LAN Magic Packet construction.
 */
class RustCore(initialSensitivity: Float = 1.5f) {
    private var nativePtr: Long = 0L
    private var remX = 0f
    private var remY = 0f
    private var sensitivity = initialSensitivity
    private val frameWindow = ArrayDeque<Pair<Long, Int>>()

    init {
        if (nativeLoaded) {
            nativePtr = nativeCreate(initialSensitivity)
        }
    }

    fun setSensitivity(value: Float) {
        sensitivity = value.coerceIn(0.3f, 4.0f)
        if (nativePtr != 0L) nativeSetSensitivity(nativePtr, sensitivity)
    }

    fun processTouchDelta(dx: Float, dy: Float): String {
        if (nativePtr != 0L) {
            return nativeProcessTouchDelta(nativePtr, dx, dy)
        }
        val speed = sqrt(dx * dx + dy * dy)
        val accel = 1f + min(speed / 28f, 1.6f)
        val sx = dx * sensitivity * accel + remX
        val sy = dy * sensitivity * accel + remY
        val ix = sx.toInt()
        val iy = sy.toInt()
        remX = sx - ix
        remY = sy - iy
        return if (ix == 0 && iy == 0) "" else """{"type":"move","dx":$ix,"dy":$iy}"""
    }

    fun encodeMouse(button: String, action: String = "click"): String =
        if (nativeLoaded) nativeEncodeMouse(button, action)
        else """{"type":"mouse","button":"$button","action":"$action"}"""

    fun encodeScroll(dy: Int, dx: Int = 0): String =
        if (nativeLoaded) nativeEncodeScroll(dy, dx)
        else """{"type":"scroll","dy":$dy,"dx":$dx}"""

    fun encodeKey(key: String, modifiers: Set<String>): String =
        if (nativeLoaded) nativeEncodeKey(key, modifiers.joinToString(","))
        else {
            val modsJson = modifiers.joinToString(",") { "\"$it\"" }
            """{"type":"key","key":"$key","modifiers":[$modsJson]}"""
        }

    fun encodeKeyAction(key: String, action: String): String =
        if (nativeLoaded) nativeEncodeKeyAction(key, action)
        else """{"type":"key_action","key":"$key","action":"$action"}"""

    fun encodeText(text: String): String =
        if (nativeLoaded) nativeEncodeText(text)
        else {
            val esc = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
            """{"type":"text","text":"$esc"}"""
        }

    fun recordFrame(timestampMs: Long, byteLen: Int): String {
        if (nativePtr != 0L) {
            return nativeRecordFrame(nativePtr, timestampMs, byteLen)
        }
        frameWindow.addLast(timestampMs to byteLen)
        val cutoff = timestampMs - 1000L
        while (frameWindow.isNotEmpty() && frameWindow.first().first < cutoff) {
            frameWindow.removeFirst()
        }
        val fps = frameWindow.size
        val kbps = frameWindow.sumOf { it.second } / 1024
        return "$fps FPS • $kbps KB/s"
    }

    fun buildWolPacket(mac: String): ByteArray? {
        if (nativeLoaded) {
            val pkt = nativeBuildWolPacket(mac)
            if (pkt.size == 102) return pkt
            return null
        }
        val clean = mac.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        if (clean.length != 12) return null
        val macBytes = ByteArray(6) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val packet = ByteArray(102)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (i in 0 until 16) macBytes.copyInto(packet, 6 + i * 6)
        return packet
    }

    fun close() {
        if (nativePtr != 0L) {
            nativeDestroy(nativePtr)
            nativePtr = 0L
        }
    }

    private external fun nativeCreate(sensitivity: Float): Long
    private external fun nativeDestroy(ptr: Long)
    private external fun nativeSetSensitivity(ptr: Long, sensitivity: Float)
    private external fun nativeProcessTouchDelta(ptr: Long, dx: Float, dy: Float): String
    private external fun nativeEncodeMouse(button: String, action: String): String
    private external fun nativeEncodeScroll(dy: Int, dx: Int): String
    private external fun nativeEncodeKey(key: String, modsCsv: String): String
    private external fun nativeEncodeKeyAction(key: String, action: String): String
    private external fun nativeEncodeText(text: String): String
    private external fun nativeRecordFrame(ptr: Long, timestampMs: Long, byteLen: Int): String
    private external fun nativeBuildWolPacket(mac: String): ByteArray

    companion object {
        val nativeLoaded: Boolean = try {
            System.loadLibrary("archremote_core")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }
}
