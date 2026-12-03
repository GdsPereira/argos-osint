package com.argos.netlite.network

/**
 * Base offline de fabricantes IEEE OUI para identificação instantânea de hardware na LAN
 * sem depender de API externa. Inclui todos os prefixos do Argos OSINT + principais fabricantes
 * de roteadores, smartphones, computadores, Smart TVs, câmeras IP, IoT e virtualização.
 */
object OuiDatabase {

    private val OUI_MAP: Map<String, String> = mapOf(
        // Prefixos já presentes no backend Argos (entity_intel.py)
        "00:00:0C" to "Cisco Systems",
        "00:0C:29" to "VMware, Inc.",
        "00:1A:11" to "Google, Inc.",
        "00:1B:63" to "Apple, Inc.",
        "00:50:56" to "VMware, Inc.",
        "08:00:27" to "Oracle VirtualBox",
        "18:65:90" to "Apple, Inc.",
        "28:CF:E9" to "Apple, Inc.",
        "3C:22:FB" to "Apple, Inc.",
        "44:38:39" to "Cumulus Networks",
        "52:54:00" to "QEMU / KVM Virtual NIC",
        "70:85:C2" to "ASRock Incorporation",
        "AC:DE:48" to "Private / IEEE Test",
        "B8:27:EB" to "Raspberry Pi Foundation",
        "DC:A6:32" to "Raspberry Pi Trading Ltd",
        "E4:5F:01" to "Raspberry Pi Trading Ltd",
        "F0:18:98" to "Apple, Inc.",
        "FC:FB:FB" to "Cisco Systems",
        "2C:CF:67" to "Raspberry Pi Trading Ltd",
        "D8:3A:DD" to "Raspberry Pi Trading Ltd",

        // Apple
        "00:03:93" to "Apple, Inc.",
        "00:17:F2" to "Apple, Inc.",
        "00:25:00" to "Apple, Inc.",
        "34:36:3B" to "Apple, Inc.",
        "58:55:CA" to "Apple, Inc.",
        "60:F8:1D" to "Apple, Inc.",
        "7C:D1:C3" to "Apple, Inc.",
        "88:66:5A" to "Apple, Inc.",
        "A4:83:E7" to "Apple, Inc.",
        "BC:52:B7" to "Apple, Inc.",
        "DC:2B:2A" to "Apple, Inc.",
        "F4:5C:89" to "Apple, Inc.",

        // Samsung
        "00:12:FB" to "Samsung Electronics",
        "00:16:32" to "Samsung Electronics",
        "00:21:19" to "Samsung Electronics",
        "18:3A:2D" to "Samsung Electronics",
        "34:23:BA" to "Samsung Electronics",
        "50:01:BB" to "Samsung Electronics",
        "5C:0A:5B" to "Samsung Electronics",
        "84:25:DB" to "Samsung Electronics",
        "94:35:0A" to "Samsung Electronics",
        "CC:07:AB" to "Samsung Electronics",
        "D0:22:BE" to "Samsung Electronics",
        "EC:1F:72" to "Samsung Electronics",

        // Xiaomi / Redmi / POCO
        "0C:1D:AF" to "Xiaomi Communications",
        "14:F6:5A" to "Xiaomi Communications",
        "28:6C:07" to "Xiaomi Communications",
        "34:CE:00" to "Xiaomi Communications",
        "50:8F:4C" to "Xiaomi Communications",
        "64:09:80" to "Xiaomi Communications",
        "64:B4:73" to "Xiaomi Communications",
        "74:23:44" to "Xiaomi Communications",
        "78:11:DC" to "Xiaomi Communications",
        "8C:BE:BE" to "Xiaomi Communications",
        "9C:99:A0" to "Xiaomi Communications",
        "F8:A4:5F" to "Xiaomi Communications",

        // Motorola / Lenovo / Google
        "14:1A:A3" to "Motorola Mobility",
        "40:78:6A" to "Motorola Mobility",
        "60:BE:B5" to "Motorola Mobility",
        "90:68:C3" to "Motorola Mobility",
        "F4:F5:D8" to "Google, Inc.",
        "54:60:09" to "Google, Inc.",
        "30:FD:38" to "Google, Inc.",
        "E4:F0:42" to "Google, Inc.",
        "00:21:CC" to "Lenovo",
        "50:7B:9D" to "Lenovo",
        "98:FA:9B" to "Lenovo",

        // TP-Link / Mercusys / Tenda / Intelbras / D-Link / ASUS / Netgear / Linksys
        "00:27:19" to "TP-Link Technologies",
        "14:CC:20" to "TP-Link Technologies",
        "18:A6:F7" to "TP-Link Technologies",
        "50:C7:BF" to "TP-Link Technologies",
        "60:E3:27" to "TP-Link Technologies",
        "74:DA:88" to "TP-Link Technologies",
        "98:DA:C4" to "TP-Link Technologies",
        "B0:BE:76" to "TP-Link Technologies",
        "C0:06:C3" to "TP-Link Technologies",
        "D8:07:B6" to "TP-Link Technologies",
        "E4:C3:2A" to "TP-Link Technologies",
        "EC:08:6B" to "TP-Link Technologies",
        "3C:46:D8" to "TP-Link Technologies",
        "C4:71:54" to "TP-Link (Mercusys)",
        "04:95:E6" to "Tenda Technology",
        "C8:3A:35" to "Tenda Technology",
        "D8:32:14" to "Tenda Technology",
        "00:1A:3F" to "Intelbras S.A.",
        "10:BF:48" to "ASUSTek Computer",
        "1C:87:2C" to "ASUSTek Computer",
        "2C:FD:A1" to "ASUSTek Computer",
        "50:46:5D" to "ASUSTek Computer",
        "B0:6E:BF" to "ASUSTek Computer",
        "00:1B:11" to "D-Link Corporation",
        "1C:7E:E5" to "D-Link Corporation",
        "B8:A3:86" to "D-Link Corporation",
        "00:14:6C" to "Netgear",
        "28:C6:8E" to "Netgear",
        "9C:3D:CF" to "Netgear",
        "00:18:F8" to "Cisco-Linksys",
        "C0:56:27" to "Belkin / Linksys",

        // Ubiquiti / MikroTik / Huawei / Aruba / ZTE
        "00:27:22" to "Ubiquiti Networks",
        "04:18:D6" to "Ubiquiti Networks",
        "18:E8:29" to "Ubiquiti Networks",
        "24:A4:3C" to "Ubiquiti Networks",
        "44:D9:E7" to "Ubiquiti Networks",
        "68:72:51" to "Ubiquiti Networks",
        "74:83:C2" to "Ubiquiti Networks",
        "78:8A:20" to "Ubiquiti Networks",
        "80:2A:A8" to "Ubiquiti Networks",
        "B4:FB:E4" to "Ubiquiti Networks",
        "DC:9F:DB" to "Ubiquiti Networks",
        "F0:9F:C2" to "Ubiquiti Networks",
        "00:0C:42" to "MikroTik (RouterBoard)",
        "4C:5E:0C" to "MikroTik (RouterBoard)",
        "64:D1:54" to "MikroTik (RouterBoard)",
        "74:4D:28" to "MikroTik (RouterBoard)",
        "B8:69:F4" to "MikroTik (RouterBoard)",
        "CC:2D:E0" to "MikroTik (RouterBoard)",
        "D4:CA:6D" to "MikroTik (RouterBoard)",
        "E4:8D:8C" to "MikroTik (RouterBoard)",
        "00:E0:FC" to "Huawei Technologies",
        "20:A6:80" to "Huawei Technologies",
        "48:46:FB" to "Huawei Technologies",
        "70:72:3C" to "Huawei Technologies",
        "C8:D1:5E" to "Huawei Technologies",
        "00:0B:86" to "Aruba Networks (HPE)",
        "24:DE:C6" to "Aruba Networks (HPE)",
        "54:E6:FC" to "ZTE Corporation",

        // PCs, NICs & Servidores (Intel, Realtek, Dell, HP, Synology, QNAP)
        "00:1B:21" to "Intel Corporate",
        "3C:A9:F4" to "Intel Corporate",
        "48:51:B7" to "Intel Corporate",
        "7C:B2:7D" to "Intel Corporate",
        "80:86:F2" to "Intel Corporate",
        "A4:34:D9" to "Intel Corporate",
        "D8:F2:CA" to "Intel Corporate",
        "00:E0:4C" to "Realtek Semiconductor",
        "52:54:4C" to "Realtek Semiconductor",
        "80:FA:5B" to "Realtek / Clevo",
        "00:14:22" to "Dell Inc.",
        "18:03:73" to "Dell Inc.",
        "D4:BE:D9" to "Dell Inc.",
        "00:1E:0B" to "Hewlett Packard",
        "3C:D9:2B" to "Hewlett Packard",
        "00:11:32" to "Synology Incorporated",
        "24:5E:BE" to "QNAP Systems",

        // Smart TVs, Consoles & Streaming (LG, Sony, Philips, Hisense, Roku, Amazon, Nintendo)
        "00:E0:91" to "LG Electronics",
        "10:68:3F" to "LG Electronics",
        "34:E6:E6" to "LG Electronics",
        "58:A2:B5" to "LG Electronics",
        "78:5D:C8" to "LG Electronics",
        "A8:23:FE" to "LG Electronics",
        "00:04:1F" to "Sony Interactive (PlayStation)",
        "00:1D:BA" to "Sony Corporation",
        "28:0D:FC" to "Sony Interactive (PlayStation)",
        "78:C8:81" to "Sony Corporation",
        "00:17:88" to "Philips Lighting (Hue)",
        "00:0D:4B" to "Roku, Inc.",
        "B0:A7:37" to "Roku, Inc.",
        "CC:6D:A0" to "Roku, Inc.",
        "00:FC:8B" to "Amazon Technologies",
        "40:B4:CD" to "Amazon Technologies",
        "74:C2:46" to "Amazon Technologies",
        "84:D6:D0" to "Amazon Technologies",
        "F0:F0:A4" to "Amazon Technologies",
        "00:1F:32" to "Nintendo Co., Ltd.",
        "98:B6:E9" to "Nintendo Co., Ltd.",
        "E0:E7:51" to "Nintendo Co., Ltd.",

        // IoT, Automação & Câmeras (Espressif, Tuya, Sonoff, Hikvision, Dahua)
        "18:FE:34" to "Espressif (ESP8266/ESP32)",
        "24:0A:C4" to "Espressif (ESP8266/ESP32)",
        "30:AE:A4" to "Espressif (ESP8266/ESP32)",
        "48:3F:DA" to "Espressif (ESP8266/ESP32)",
        "84:CC:A8" to "Espressif (ESP8266/ESP32)",
        "A4:CF:12" to "Espressif (ESP8266/ESP32)",
        "DC:4F:22" to "Espressif (ESP8266/ESP32)",
        "EC:FA:BC" to "Espressif (ESP8266/ESP32)",
        "10:D5:61" to "Tuya Smart IoT",
        "50:8A:06" to "Tuya Smart IoT",
        "68:57:2D" to "Tuya Smart IoT",
        "D8:F1:5B" to "ITEAD / Sonoff",
        "00:12:12" to "Hikvision Digital",
        "44:19:B6" to "Hikvision Digital",
        "54:C4:15" to "Hikvision Digital",
        "C0:56:E3" to "Hikvision Digital",
        "14:A7:8B" to "Dahua Technology",
        "3C:EF:8C" to "Dahua Technology",
        "90:02:A9" to "Dahua Technology",

        // Impressoras (Brother, Epson, Canon)
        "00:1B:A9" to "Brother Industries",
        "30:05:5C" to "Brother Industries",
        "00:00:48" to "Seiko Epson",
        "44:D2:44" to "Seiko Epson",
        "64:EB:8C" to "Seiko Epson",
        "00:1E:8F" to "Canon Inc.",
        "F4:81:39" to "Canon Inc.",

        // Hypervisors extra
        "00:15:5D" to "Microsoft Hyper-V",
        "00:1C:42" to "Parallels Desktop"
    )

    fun normalizeOui(mac: String): String? {
        val hex = mac.uppercase().replace(Regex("[^0-9A-F]"), "")
        if (hex.length < 6) return null
        return "${hex.substring(0, 2)}:${hex.substring(2, 4)}:${hex.substring(4, 6)}"
    }

    fun lookupVendor(mac: String): String? {
        val oui = normalizeOui(mac) ?: return null
        return OUI_MAP[oui]
    }
}
