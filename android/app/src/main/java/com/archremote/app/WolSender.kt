package com.archremote.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Wake-on-LAN sender (inspired by co.uk.mrwebb.wakeonlan).
 * Sends a 102-byte Magic Packet (built in RustCore) via UDP broadcast and/or router host.
 */
object WolSender {
    suspend fun wake(
        rustCore: RustCore,
        macAddress: String,
        host: String = "255.255.255.255",
        port: Int = 9,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val packetBytes = rustCore.buildWolPacket(macAddress)
                ?: error("Неверный MAC-адрес. Формат: AA:BB:CC:DD:EE:FF")

            val targets = linkedSetOf<InetAddress>()
            val trimmedHost = host.trim()
            if (trimmedHost.isNotEmpty()) {
                targets.add(InetAddress.getByName(trimmedHost))
            } else {
                targets.add(InetAddress.getByName("255.255.255.255"))
            }

            // When using LAN broadcast, also send to each active IPv4 subnet broadcast address
            if (trimmedHost.isEmpty() || trimmedHost == "255.255.255.255") {
                runCatching {
                    val ifaces = NetworkInterface.getNetworkInterfaces()
                    while (ifaces.hasMoreElements()) {
                        val ni = ifaces.nextElement()
                        if (!ni.isUp || ni.isLoopback) continue
                        for (addr in ni.interfaceAddresses) {
                            addr.broadcast?.let { targets.add(it) }
                        }
                    }
                }
            }

            val safePort = port.coerceIn(1, 65535)
            DatagramSocket().use { socket ->
                socket.broadcast = true
                // Send 3 bursts for Wi-Fi reliability
                repeat(3) { attempt ->
                    for (addr in targets) {
                        val dp = DatagramPacket(packetBytes, packetBytes.size, addr, safePort)
                        socket.send(dp)
                    }
                    if (attempt < 2) delay(90)
                }
            }
            "Magic Packet отправлен на $macAddress (${trimmedHost.ifEmpty { "LAN broadcast" }}:$safePort)"
        }
    }
}
