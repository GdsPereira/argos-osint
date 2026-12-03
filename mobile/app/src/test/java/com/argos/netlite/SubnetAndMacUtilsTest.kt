package com.argos.netlite

import com.argos.netlite.model.DeviceType
import com.argos.netlite.network.SubnetAndMacUtils
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubnetAndMacUtilsTest {

    @Test
    fun `calculateSubnet computes valid slash-24 subnet`() {
        val info = SubnetAndMacUtils.calculateSubnet("192.168.1.42/24")
        assertNotNull(info)
        info!!
        assertEquals("192.168.1.0/24", info.cidr)
        assertEquals("192.168.1.0", info.networkAddress)
        assertEquals("192.168.1.255", info.broadcastAddress)
        assertEquals("255.255.255.0", info.subnetMask)
        assertEquals("0.0.0.255", info.wildcardMask)
        assertEquals("192.168.1.1", info.firstUsableHost)
        assertEquals("192.168.1.254", info.lastUsableHost)
        assertEquals(256L, info.totalAddresses)
        assertEquals(254L, info.usableHosts)
        assertTrue(info.isPrivate)
    }

    @Test
    fun `calculateSubnet computes slash-16, slash-30, slash-32 and handles invalid inputs`() {
        val slash16 = SubnetAndMacUtils.calculateSubnet("172.16.40.5/16")!!
        assertEquals("172.16.0.0", slash16.networkAddress)
        assertEquals("172.16.255.255", slash16.broadcastAddress)
        assertEquals(65536L, slash16.totalAddresses)
        assertEquals(65534L, slash16.usableHosts)
        assertTrue(slash16.isPrivate)

        val slash30 = SubnetAndMacUtils.calculateSubnet("8.8.8.9/30")!!
        assertEquals("8.8.8.8", slash30.networkAddress)
        assertEquals("8.8.8.11", slash30.broadcastAddress)
        assertEquals(2L, slash30.usableHosts)
        assertFalse(slash30.isPrivate)

        val slash32 = SubnetAndMacUtils.calculateSubnet("10.0.0.1/32")!!
        assertEquals("10.0.0.1", slash32.firstUsableHost)
        assertEquals("10.0.0.1", slash32.lastUsableHost)
        assertEquals(1L, slash32.usableHosts)

        assertNull(SubnetAndMacUtils.calculateSubnet("999.1.1.1/24"))
        assertNull(SubnetAndMacUtils.calculateSubnet("192.168.1.1/33"))
        assertNull(SubnetAndMacUtils.calculateSubnet(""))
    }

    @Test
    fun `enumerateLocalScanIps caps slash-16 to local slash-24 window`() {
        val (ips24, capped24) = SubnetAndMacUtils.enumerateLocalScanIps("192.168.0.15", 24)
        assertFalse(capped24)
        assertEquals(254, ips24.size)
        assertEquals("192.168.0.1", ips24.first())
        assertEquals("192.168.0.254", ips24.last())

        val (ips16, capped16) = SubnetAndMacUtils.enumerateLocalScanIps("10.20.30.40", 16)
        assertTrue(capped16)
        assertEquals(254, ips16.size)
        assertEquals("10.20.30.1", ips16.first())
        assertEquals("10.20.30.254", ips16.last())
    }

    @Test
    fun `analyzeMac identifies vendor OUI, randomized bit and rejects invalid MAC`() {
        val pi = SubnetAndMacUtils.analyzeMac("b8-27-eb-aa-bb-cc")
        assertTrue(pi.isValid)
        assertEquals("B8:27:EB:AA:BB:CC", pi.normalizedMac)
        assertEquals("B8:27:EB", pi.ouiPrefix)
        assertTrue(pi.vendor.contains("Raspberry Pi"))
        assertFalse(pi.isLocallyAdministered)

        val rand = SubnetAndMacUtils.analyzeMac("02:11:22:33:44:55")
        assertTrue(rand.isValid)
        assertTrue(rand.isLocallyAdministered)
        assertFalse(rand.isMulticast)

        val invalid = SubnetAndMacUtils.analyzeMac("ZZ:11:22")
        assertFalse(invalid.isValid)
    }

    @Test
    fun `buildWakeOnLanPacket produces valid 102-byte magic packet`() {
        val packet = SubnetAndMacUtils.buildWakeOnLanPacket("AA:BB:CC:DD:EE:FF")
        assertEquals(102, packet.size)
        assertArrayEquals(
            byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()),
            packet.copyOfRange(0, 6)
        )
        val expectedMac = byteArrayOf(
            0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(),
            0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte()
        )
        for (rep in 0 until 16) {
            val start = 6 + rep * 6
            assertArrayEquals(expectedMac, packet.copyOfRange(start, start + 6))
        }
    }

    @Test
    fun `classifyDevice accurately categorizes common network devices`() {
        assertEquals(
            DeviceType.ROUTER,
            SubnetAndMacUtils.classifyDevice(isGateway = true, vendor = "TP-Link Technologies")
        )
        assertEquals(
            DeviceType.PRINTER,
            SubnetAndMacUtils.classifyDevice(isGateway = false, openPorts = listOf(9100), vendor = "Brother Industries")
        )
        assertEquals(
            DeviceType.CAMERA_IOT,
            SubnetAndMacUtils.classifyDevice(isGateway = false, openPorts = listOf(554), vendor = "Hikvision Digital")
        )
        assertEquals(
            DeviceType.PHONE,
            SubnetAndMacUtils.classifyDevice(isGateway = false, openPorts = listOf(62078), mdnsName = "iPhone-GP.local")
        )
        assertEquals(
            DeviceType.COMPUTER,
            SubnetAndMacUtils.classifyDevice(isGateway = false, netbiosName = "WORKSTATION-01", openPorts = listOf(445))
        )
    }
}
