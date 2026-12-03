package com.argos.netlite

import com.argos.netlite.network.HttpTlsAuditEngine
import com.argos.netlite.network.LanDiscoveryEngine
import com.argos.netlite.network.PingEngine
import com.argos.netlite.network.PortScannerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkParsersTest {

    @Test
    fun `parsePingLatencyMs extracts RTT from Android ping output`() {
        val sampleOut = """
            PING 1.1.1.1 (1.1.1.1) 56(84) bytes of data.
            64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=14.8 ms

            --- 1.1.1.1 ping statistics ---
            1 packets transmitted, 1 received, 0% packet loss, time 0ms
        """.trimIndent()
        val ms = PingEngine.parsePingLatencyMs(sampleOut)
        assertNotNull(ms)
        assertEquals(14.8, ms!!, 0.001)

        val subMsOut = "64 bytes from 192.168.1.1: icmp_seq=1 ttl=64 time<1 ms"
        assertNull(PingEngine.parsePingLatencyMs("100% packet loss"))
        assertNotNull(PingEngine.parsePingLatencyMs(subMsOut))
    }

    @Test
    fun `parseCustomPorts parses lists, ranges, deduplicates and enforces max cap`() {
        val parsed = PortScannerEngine.parseCustomPorts("443, 22, 80, 8000-8003, 22")
        assertEquals(listOf(22, 80, 443, 8000, 8001, 8002, 8003), parsed)

        val reversedRange = PortScannerEngine.parseCustomPorts("8082-8080")
        assertEquals(listOf(8080, 8081, 8082), reversedRange)

        val capped = PortScannerEngine.parseCustomPorts("1-5000", maxPorts = 100)
        assertEquals(100, capped.size)
    }

    @Test
    fun `LanDiscoveryEngine parses SSDP headers and device XML metadata`() {
        val ssdpRaw = """
            HTTP/1.1 200 OK
            CACHE-CONTROL: max-age=1800
            LOCATION: http://192.168.1.50:8008/ssdp/device-desc.xml
            SERVER: Linux/3.8.13 UPnP/1.0 Portable SDK for UPnP devices/1.6.18
            ST: urn:dial-multiscreen-org:service:dial:1
        """.trimIndent()
        val headers = LanDiscoveryEngine.parseSsdpResponseHeaders(ssdpRaw)
        assertEquals("http://192.168.1.50:8008/ssdp/device-desc.xml", headers["location"])
        assertTrue(headers["server"]!!.contains("UPnP"))

        val xml = """
            <root><device>
              <friendlyName>Sala Smart TV</friendlyName>
              <manufacturer>LG Electronics</manufacturer>
              <modelName>OLED55C3</modelName>
            </device></root>
        """.trimIndent()
        val (friendly, manufacturer, model) = LanDiscoveryEngine.parseSsdpDeviceXml(xml)
        assertEquals("Sala Smart TV", friendly)
        assertEquals("LG Electronics", manufacturer)
        assertEquals("OLED55C3", model)
    }

    @Test
    fun `LanDiscoveryEngine parses NetBIOS NBSTAT response for name and MAC`() {
        // Synthetic NBSTAT response packet:
        // Header (12 bytes) + Compressed name ptr (0xC0, 0x0C) + Type/Class/TTL/RDLength (10 bytes)
        // + NUM_NAMES (1) + 18-byte entry ("DESKTOP-ARGOS  ", suffix=0x00, flags=0x0400)
        // + 6-byte MAC (00:1B:21:AA:BB:CC)
        val packet = ArrayList<Byte>()
        repeat(12) { packet.add(0) } // Header
        packet.addAll(listOf(0xC0.toByte(), 0x0C.toByte())) // Pointer name
        packet.addAll(listOf(0x00, 0x21, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x19)) // Type NBSTAT + IN + TTL + RDLen
        packet.add(0x01) // NUM_NAMES = 1
        val nameBytes = "DESKTOP-ARGOS  ".toByteArray(Charsets.US_ASCII)
        nameBytes.forEach { packet.add(it) }
        packet.add(0x00) // Suffix 0x00 (workstation)
        packet.addAll(listOf(0x04, 0x00)) // Unique flag (bit 0x8000 not set)
        packet.addAll(listOf(0x00, 0x1B, 0x21, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte()))

        val arr = packet.toByteArray()
        val parsed = LanDiscoveryEngine.parseNetbiosNbstatResponse(arr, arr.size)
        assertNotNull(parsed)
        assertEquals("DESKTOP-ARGOS", parsed!!.first)
        assertEquals("00:1B:21:AA:BB:CC", parsed.second)
    }

    @Test
    fun `HttpTlsAuditEngine evaluates OWASP security score and grade`() {
        val fullHeaders = mapOf(
            "strict-transport-security" to "max-age=31536000",
            "content-security-policy" to "default-src 'self'",
            "x-frame-options" to "DENY",
            "x-content-type-options" to "nosniff",
            "referrer-policy" to "no-referrer",
            "permissions-policy" to "geolocation=()"
        )
        val (scoreA, gradeA, missingA) = HttpTlsAuditEngine.evaluateSecurityHeaders(fullHeaders)
        assertEquals(100, scoreA)
        assertEquals("A", gradeA)
        assertTrue(missingA.isEmpty())

        val partialHeaders = mapOf(
            "strict-transport-security" to "max-age=31536000",
            "x-content-type-options" to "nosniff"
        )
        val (scoreD, gradeD, missingD) = HttpTlsAuditEngine.evaluateSecurityHeaders(partialHeaders)
        assertEquals(33, scoreD)
        assertEquals("D", gradeD)
        assertEquals(4, missingD.size)

        val (scoreF, gradeF, _) = HttpTlsAuditEngine.evaluateSecurityHeaders(emptyMap())
        assertEquals(0, scoreF)
        assertEquals("F", gradeF)
    }
}
