package com.argos.netlite.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

object WakeOnLanEngine {

    suspend fun sendMagicPacket(mac: String, customBroadcast: String? = null): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = SubnetAndMacUtils.buildWakeOnLanPacket(mac)
                val normalizedMac = SubnetAndMacUtils.analyzeMac(mac).normalizedMac
                val targets = linkedSetOf("255.255.255.255")
                if (!customBroadcast.isNullOrBlank()) {
                    targets.add(customBroadcast.trim())
                }

                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    for (addrStr in targets) {
                        val addr = InetAddress.getByName(addrStr)
                        for (port in listOf(9, 7)) {
                            val packet = DatagramPacket(payload, payload.size, addr, port)
                            socket.send(packet)
                        }
                    }
                }
                "Magic Packet (102 bytes) enviado para $normalizedMac via ${targets.joinToString(", ")}."
            }
        }
}
