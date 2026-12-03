package com.argos.netlite.network

import com.argos.netlite.model.DeviceType
import com.argos.netlite.model.MacAnalysisResult
import com.argos.netlite.model.SubnetInfo
import kotlin.math.max
import kotlin.math.min

object SubnetAndMacUtils {

    private val IPV4_REGEX = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    fun ipToLong(ip: String): Long? {
        val match = IPV4_REGEX.matchEntire(ip.trim()) ?: return null
        var result = 0L
        for (i in 1..4) {
            val octet = match.groupValues[i].toIntOrNull() ?: return null
            if (octet !in 0..255) return null
            result = (result shl 8) or octet.toLong()
        }
        return result
    }

    fun longToIp(value: Long): String {
        val v = value and 0xFFFFFFFFL
        return "${(v ushr 24) and 0xFF}.${(v ushr 16) and 0xFF}.${(v ushr 8) and 0xFF}.${v and 0xFF}"
    }

    fun isPrivateIp(ip: String): Boolean {
        val v = ipToLong(ip) ?: return false
        val b0 = ((v ushr 24) and 0xFF).toInt()
        val b1 = ((v ushr 16) and 0xFF).toInt()
        return when {
            b0 == 10 -> true
            b0 == 172 && b1 in 16..31 -> true
            b0 == 192 && b1 == 168 -> true
            b0 == 169 && b1 == 254 -> true
            b0 == 127 -> true
            b0 == 100 && b1 in 64..127 -> true // CGNAT RFC 6598
            else -> false
        }
    }

    fun prefixToMaskString(prefixLength: Int): String {
        val p = prefixLength.coerceIn(0, 32)
        val mask = if (p == 0) 0L else (0xFFFFFFFFL shl (32 - p)) and 0xFFFFFFFFL
        return longToIp(mask)
    }

    fun calculateSubnet(cidrInput: String): SubnetInfo? {
        val trimmed = cidrInput.trim()
        if (trimmed.isEmpty()) return null

        val parts = trimmed.split("/")
        val ipStr = parts[0].trim()
        val ipLong = ipToLong(ipStr) ?: return null

        val prefix = if (parts.size == 2) {
            parts[1].trim().toIntOrNull() ?: return null
        } else {
            24
        }
        if (parts.size > 2 || prefix !in 0..32) return null

        val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val wildcard = mask xor 0xFFFFFFFFL
        val network = ipLong and mask
        val broadcast = network or wildcard
        val totalAddresses = 1L shl (32 - prefix)

        val (firstUsable, lastUsable, usableHosts) = when (prefix) {
            32 -> Triple(network, network, 1L)
            31 -> Triple(network, broadcast, 2L)
            else -> Triple(network + 1L, broadcast - 1L, max(0L, totalAddresses - 2L))
        }

        val firstOctet = ((ipLong ushr 24) and 0xFF).toInt()
        val ipClass = when {
            firstOctet < 128 -> "Classe A"
            firstOctet < 192 -> "Classe B"
            firstOctet < 224 -> "Classe C"
            firstOctet < 240 -> "Classe D (Multicast)"
            else -> "Classe E (Reservado)"
        }

        return SubnetInfo(
            cidr = "${longToIp(network)}/$prefix",
            inputIp = ipStr,
            prefixLength = prefix,
            networkAddress = longToIp(network),
            broadcastAddress = longToIp(broadcast),
            subnetMask = longToIp(mask),
            wildcardMask = longToIp(wildcard),
            firstUsableHost = longToIp(firstUsable),
            lastUsableHost = longToIp(lastUsable),
            totalAddresses = totalAddresses,
            usableHosts = usableHosts,
            ipClass = ipClass,
            isPrivate = isPrivateIp(ipStr)
        )
    }

    /**
     * Enumera os IPs de host na sub-rede local para varredura rápida.
     * Se a máscara for mais ampla que /24 (ex: /16 ou /22), limita com segurança
     * à janela /24 ao redor do IP do aparelho (254 hosts), retornando wasCapped = true.
     */
    fun enumerateLocalScanIps(localIp: String, prefixLength: Int): Pair<List<String>, Boolean> {
        val ipLong = ipToLong(localIp) ?: return Pair(emptyList(), false)
        val clampedPrefix = prefixLength.coerceIn(1, 32)
        val wasCapped = clampedPrefix < 24
        val effectivePrefix = if (wasCapped) 24 else clampedPrefix

        val info = calculateSubnet("${longToIp(ipLong)}/$effectivePrefix") ?: return Pair(emptyList(), wasCapped)
        val start = ipToLong(info.firstUsableHost) ?: return Pair(emptyList(), wasCapped)
        val end = ipToLong(info.lastUsableHost) ?: return Pair(emptyList(), wasCapped)

        val count = min(1024L, max(0L, end - start + 1L)).toInt()
        val ips = ArrayList<String>(count)
        var current = start
        while (current <= end && ips.size < 1024) {
            ips.add(longToIp(current))
            current++
        }
        return Pair(ips, wasCapped)
    }

    fun analyzeMac(rawMac: String): MacAnalysisResult {
        val hex = rawMac.trim().uppercase().replace(Regex("[^0-9A-F]"), "")
        if (hex.length != 12) {
            return MacAnalysisResult(
                rawInput = rawMac,
                isValid = false,
                error = "Informe um endereço MAC válido com 12 dígitos hexadecimais (ex: B8:27:EB:11:22:33)."
            )
        }

        val normalized = (0 until 12 step 2)
            .joinToString(":") { idx -> hex.substring(idx, idx + 2) }
        val oui = normalized.substring(0, 8)
        val firstByte = hex.substring(0, 2).toInt(16)
        val isMulticast = (firstByte and 0x01) != 0
        val isLocallyAdministered = (firstByte and 0x02) != 0

        val knownVendor = OuiDatabase.lookupVendor(normalized)
        val vendor = when {
            !knownVendor.isNullOrBlank() -> knownVendor
            isLocallyAdministered -> "Endereço Privado / Randomizado (Android/iOS/Windows)"
            else -> "Fabricante não mapeado (OUI público)"
        }

        return MacAnalysisResult(
            rawInput = rawMac,
            isValid = true,
            normalizedMac = normalized,
            ouiPrefix = oui,
            vendor = vendor,
            isLocallyAdministered = isLocallyAdministered,
            isMulticast = isMulticast,
            administrationLabel = if (isLocallyAdministered) {
                "Localmente Administrado (Privado / Randomizado)"
            } else {
                "Universalmente Administrado (IEEE OUI)"
            },
            castLabel = if (isMulticast) "Multicast / Grupo" else "Unicast"
        )
    }

    fun buildWakeOnLanPacket(mac: String): ByteArray {
        val hex = mac.trim().uppercase().replace(Regex("[^0-9A-F]"), "")
        require(hex.length == 12) { "Endereço MAC inválido para Wake-on-LAN." }

        val macBytes = ByteArray(6) { idx ->
            hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }

        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) {
            packet[i] = 0xFF.toByte()
        }
        for (rep in 0 until 16) {
            val offset = 6 + rep * 6
            System.arraycopy(macBytes, 0, packet, offset, 6)
        }
        return packet
    }

    fun classifyDevice(
        isGateway: Boolean,
        hostname: String? = null,
        mdnsName: String? = null,
        ssdpFriendlyName: String? = null,
        ssdpServer: String? = null,
        ssdpManufacturer: String? = null,
        netbiosName: String? = null,
        vendor: String? = null,
        openPorts: List<Int> = emptyList()
    ): DeviceType {
        if (isGateway) return DeviceType.ROUTER

        val combined = listOfNotNull(
            hostname,
            mdnsName,
            ssdpFriendlyName,
            ssdpServer,
            ssdpManufacturer,
            netbiosName,
            vendor
        ).joinToString(" ").lowercase()

        return when {
            combined.containsAny("router", "gateway", "mikrotik", "ubiquiti", "unifi", "tp-link", "intelbras", "openwrt", "asuswrt", "mercusys", "tenda") &&
                (53 in openPorts || 80 in openPorts || 443 in openPorts) -> DeviceType.ROUTER

            9100 in openPorts || 631 in openPorts || 515 in openPorts ||
                combined.containsAny("printer", "laserjet", "deskjet", "epson", "brother", "canon", "_ipp", "xerox", "hp ") -> DeviceType.PRINTER

            554 in openPorts || 8554 in openPorts || 37777 in openPorts ||
                combined.containsAny("hikvision", "dahua", "rtsp", "camera", "ipcam", "nvr", "dvr", "onvif") -> DeviceType.CAMERA_IOT

            8008 in openPorts || 8009 in openPorts ||
                combined.containsAny("chromecast", "googlecast", "bravia", "smarttv", "smart tv", "webos", "tizen", "roku", "apple tv", "fire tv", "dlna", "media", "lg electronics", "playstation", "xbox", "nintendo", "airplay") -> DeviceType.TV_MEDIA

            combined.containsAny("synology", "qnap", "truenas", "proxmox", "raspberry", "vmware", "qemu", "virtualbox", "server", "nas") ||
                (22 in openPorts && (80 in openPorts || 443 in openPorts || 445 in openPorts) && !combined.containsAny("iphone", "android")) -> DeviceType.SERVER_NAS

            combined.containsAny("espressif", "tuya", "sonoff", "shelly", "philips", "hue", "zigbee", "smart plug", "alexa", "echo") ||
                1883 in openPorts -> DeviceType.SMART_HOME

            62078 in openPorts ||
                combined.containsAny("iphone", "ipad", "pixel", "galaxy", "xiaomi", "redmi", "poco", "motorola", "android", "oneplus", "realme", "oppo") -> DeviceType.PHONE

            445 in openPorts || 3389 in openPorts || 548 in openPorts || 5900 in openPorts ||
                !netbiosName.isNullOrBlank() ||
                combined.containsAny("macbook", "imac", "desktop", "laptop", "notebook", "windows", "ubuntu", "linux", "dell", "lenovo", "thinkpad", "apple") -> DeviceType.COMPUTER

            else -> DeviceType.UNKNOWN
        }
    }

    private fun String.containsAny(vararg needles: String): Boolean {
        return needles.any { this.contains(it) }
    }
}
