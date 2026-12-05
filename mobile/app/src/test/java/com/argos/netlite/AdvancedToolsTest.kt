package com.argos.netlite

import com.argos.netlite.model.RiskLevel
import com.argos.netlite.model.WifiAccessPoint
import com.argos.netlite.network.IpIntelEngine
import com.argos.netlite.network.LanDiscoveryEngine
import com.argos.netlite.network.OpenWifiAuditEngine
import com.argos.netlite.network.TracerouteEngine
import com.argos.netlite.network.WifiAnalyzerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedToolsTest {

    @Test
    fun `evaluateHostSecurity flags Telnet, ADB and Docker as HIGH and SMB, RDP as MEDIUM`() {
        val (highRisk, highFindings) = LanDiscoveryEngine.evaluateHostSecurity(
            openPorts = listOf(22, 23, 5555, 2375),
            isGateway = false
        )
        assertEquals(RiskLevel.HIGH, highRisk)
        assertEquals(3, highFindings.size)
        assertTrue(highFindings.all { it.risk == RiskLevel.HIGH })

        val (medRisk, medFindings) = LanDiscoveryEngine.evaluateHostSecurity(
            openPorts = listOf(445, 3389),
            isGateway = false
        )
        assertEquals(RiskLevel.MEDIUM, medRisk)
        assertEquals(2, medFindings.size)

        val (safeRisk, safeFindings) = LanDiscoveryEngine.evaluateHostSecurity(
            openPorts = listOf(22, 443),
            isGateway = false
        )
        assertEquals(RiskLevel.SAFE, safeRisk)
        assertTrue(safeFindings.isEmpty())
    }

    @Test
    fun `extractHttpFingerprint and extractCnFromDn parse LAN metadata cleanly`() {
        val rawHttp = """
            HTTP/1.1 200 OK
            Server: MikroTik-HTTP/2.0
            Content-Type: text/html

            <html><head><title>RouterOS WebFig v7</title></head></html>
        """.trimIndent()
        val (title, server) = LanDiscoveryEngine.extractHttpFingerprint(rawHttp)
        assertEquals("RouterOS WebFig v7", title)
        assertEquals("MikroTik-HTTP/2.0", server)

        val generic404 = "HTTP/1.1 404 Not Found\r\nServer: nginx\r\n\r\n<title>404 Not Found</title>"
        val (title404, server404) = LanDiscoveryEngine.extractHttpFingerprint(generic404)
        assertNull(title404)
        assertEquals("nginx", server404)

        assertEquals("nas-escritorio.local", LanDiscoveryEngine.extractCnFromDn("O=Synology, CN=nas-escritorio.local, C=BR"))
        assertNull(LanDiscoveryEngine.extractCnFromDn("CN=localhost, O=Test"))
    }

    @Test
    fun `TracerouteEngine parses intermediate, destination and timeout hops`() {
        val ttlExceededOut = "From 10.0.0.1 icmp_seq=1 Time to live exceeded"
        val hop1 = TracerouteEngine.parseTracerouteOutput(ttlExceededOut, ttl = 1, targetIp = "1.1.1.1", measuredMs = 4.2)
        assertFalse(hop1.timedOut)
        assertFalse(hop1.reachedTarget)
        assertEquals("10.0.0.1", hop1.ip)
        assertEquals(4.2, hop1.latencyMs!!, 0.01)

        val reachedOut = "64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=13.5 ms"
        val hopFinal = TracerouteEngine.parseTracerouteOutput(reachedOut, ttl = 8, targetIp = "1.1.1.1")
        assertFalse(hopFinal.timedOut)
        assertTrue(hopFinal.reachedTarget)
        assertEquals("1.1.1.1", hopFinal.ip)
        assertEquals(13.5, hopFinal.latencyMs!!, 0.01)

        val timeoutHop = TracerouteEngine.parseTracerouteOutput("1 packets transmitted, 0 received, 100% packet loss", ttl = 3, targetIp = "1.1.1.1")
        assertTrue(timeoutHop.timedOut)
        assertNull(timeoutHop.ip)
    }

    @Test
    fun `WifiAnalyzerEngine maps frequencies, security capabilities and best channels`() {
        assertEquals(1 to "2.4 GHz", WifiAnalyzerEngine.frequencyToChannelAndBand(2412))
        assertEquals(6 to "2.4 GHz", WifiAnalyzerEngine.frequencyToChannelAndBand(2437))
        assertEquals(36 to "5 GHz", WifiAnalyzerEngine.frequencyToChannelAndBand(5180))
        assertEquals(149 to "5 GHz", WifiAnalyzerEngine.frequencyToChannelAndBand(5745))

        assertEquals("WPA3" to false, WifiAnalyzerEngine.parseSecurityCapabilities("[WPA3-SAE-CCMP][ESS]"))
        assertEquals("WPA2" to false, WifiAnalyzerEngine.parseSecurityCapabilities("[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"))
        assertEquals("ABERTA (Sem Senha)" to true, WifiAnalyzerEngine.parseSecurityCapabilities("[ESS]"))

        val fakeAps = listOf(
            WifiAccessPoint("RedeA", "00:11:22:33:44:01", -45, 90, 2412, 1, "2.4 GHz", 20, "WPA2", false, null, false),
            WifiAccessPoint("RedeB", "00:11:22:33:44:02", -50, 85, 2437, 6, "2.4 GHz", 20, "WPA2", false, null, false),
            WifiAccessPoint("Rede5", "00:11:22:33:44:03", -42, 92, 5180, 36, "5 GHz", 80, "WPA3", false, null, false)
        )
        val (best24, best5) = WifiAnalyzerEngine.computeChannelRecommendations(fakeAps)
        assertEquals(11, best24)
        assertNotNull(best5)
        assertTrue(best5 != 36)
    }

    @Test
    fun `IpIntelEngine parses Shodan InternetDB JSON ports and CVEs`() {
        val sampleJson = """
            {
              "ip": "93.184.216.34",
              "ports": [443, 80, 22],
              "cpes": ["cpe:/a:nginx:nginx"],
              "hostnames": ["example.com"],
              "tags": ["cloud", "cdn"],
              "vulns": ["CVE-2023-44487", "CVE-2024-1234"]
            }
        """.trimIndent()
        val parsed = IpIntelEngine.parseShodanInternetDbJson(sampleJson)
        assertEquals(listOf(22, 80, 443), parsed.ports)
        assertEquals(listOf("CVE-2023-44487", "CVE-2024-1234"), parsed.cves)
        assertEquals(listOf("example.com"), parsed.hostnames)
        assertEquals(listOf("cloud", "cdn"), parsed.tags)
        assertEquals(listOf("cpe:/a:nginx:nginx"), parsed.cpes)
    }

    @Test
    fun `WifiAnalyzerEngine detects Evil Twin SSIDs and computes geo distances`() {
        val aps = listOf(
            WifiAccessPoint("CorpNet", "AA:BB:CC:11:22:01", -50, 80, 2412, 1, "2.4 GHz", 20, "WPA2", false, null, false),
            WifiAccessPoint("CorpNet", "DE:AD:BE:EF:00:02", -35, 95, 2412, 1, "2.4 GHz", 20, "ABERTA (Sem Senha)", true, null, false),
            WifiAccessPoint("HomeSafe", "AA:BB:CC:11:22:03", -60, 65, 5180, 36, "5 GHz", 80, "WPA3", false, null, false)
        )
        val suspects = WifiAnalyzerEngine.detectEvilTwinSsids(aps)
        assertEquals(setOf("CorpNet"), suspects)
        assertFalse("HomeSafe" in suspects)

        val dist = WifiAnalyzerEngine.haversineMeters(-23.5505, -46.6333, -23.5515, -46.6333)
        assertTrue(dist in 105.0..120.0)

        val nearM = WifiAnalyzerEngine.estimateDistanceMeters(-40, 2437)
        val farM = WifiAnalyzerEngine.estimateDistanceMeters(-85, 2437)
        assertTrue(farM > nearM)
    }

    @Test
    fun `OpenWifiAuditEngine evaluates MITM, DNS hijack and captive portal risks`() {
        assertTrue(OpenWifiAuditEngine.isPrivateOrBogusIpv4("192.168.1.1"))
        assertTrue(OpenWifiAuditEngine.isPrivateOrBogusIpv4("172.16.0.5"))
        assertFalse(OpenWifiAuditEngine.isPrivateOrBogusIpv4("1.1.1.1"))

        val (mitmScore, mitmBadge, mitmFindings) = OpenWifiAuditEngine.evaluateAuditRisk(
            hasCaptivePortal = false,
            hasInternet = true,
            dnsHijack = true,
            tlsMitm = true,
            gatewayOpenPorts = listOf(23, 80),
            clientIsolationWeak = true
        )
        assertEquals(100, mitmScore)
        assertEquals("MITM / TLS", mitmBadge)
        assertTrue(mitmFindings.any { it.contains("MITM") })

        val (captiveScore, captiveBadge, _) = OpenWifiAuditEngine.evaluateAuditRisk(
            hasCaptivePortal = true,
            hasInternet = false,
            dnsHijack = false,
            tlsMitm = false,
            gatewayOpenPorts = emptyList(),
            clientIsolationWeak = false,
            captiveUrl = "http://portal.local/login"
        )
        assertEquals(25, captiveScore)
        assertEquals("PORTAL CATIVO", captiveBadge)
    }
}
