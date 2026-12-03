package com.argos.netlite.network

import android.content.Context
import android.net.wifi.WifiManager
import com.argos.netlite.model.DeviceProfileOverride
import com.argos.netlite.model.DiscoveredHost
import com.argos.netlite.model.HostSecurityFinding
import com.argos.netlite.model.LanScanProgress
import com.argos.netlite.model.RiskLevel
import com.argos.netlite.model.WifiNetworkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

object LanDiscoveryEngine {

    private val QUICK_PROBE_PORTS = listOf(
        80, 443, 22, 23, 21, 445, 53, 8080, 8443,
        548, 62078, 9100, 554, 3389, 5555, 5900, 6379, 8008
    )

    private data class MutableHost(
        val ip: String,
        var isGateway: Boolean = false,
        var isSelf: Boolean = false,
        var isNewInScan: Boolean = false,
        var hostname: String? = null,
        var mdnsName: String? = null,
        var ssdpFriendlyName: String? = null,
        var ssdpManufacturer: String? = null,
        var ssdpModel: String? = null,
        var ssdpServer: String? = null,
        var netbiosName: String? = null,
        var httpTitle: String? = null,
        var httpServer: String? = null,
        var tlsCommonName: String? = null,
        var onvifModel: String? = null,
        var snmpSysName: String? = null,
        var snmpSysDescr: String? = null,
        var mac: String? = null,
        var latencyMs: Double? = null,
        val openPorts: MutableSet<Int> = linkedSetOf(),
        val discoverySources: MutableSet<String> = linkedSetOf()
    ) {
        fun toImmutable(overrides: Map<String, DeviceProfileOverride>): DiscoveredHost {
            val macAnalysis = mac?.let { SubnetAndMacUtils.analyzeMac(it) }
            val cleanMac = macAnalysis?.takeIf { it.isValid }?.normalizedMac ?: mac
            val vendor = macAnalysis?.takeIf { it.isValid && !it.vendor.startsWith("Fabricante não") }?.vendor
                ?: ssdpManufacturer?.takeIf { it.isNotBlank() }
            val isRandomized = macAnalysis?.isLocallyAdministered ?: false
            val sortedPorts = openPorts.sorted()
            val services = sortedPorts.mapNotNull { PortScannerEngine.PORT_SERVICES[it] }

            val override = cleanMac?.uppercase(Locale.ROOT)?.let { overrides[it] }
                ?: overrides["ip:$ip"]

            val (riskLevel, findings) = evaluateHostSecurity(sortedPorts, isGateway)
            val deviceType = override?.customType ?: SubnetAndMacUtils.classifyDevice(
                isGateway = isGateway,
                hostname = hostname ?: tlsCommonName ?: httpTitle,
                mdnsName = mdnsName,
                ssdpFriendlyName = ssdpFriendlyName,
                ssdpServer = ssdpServer ?: httpServer,
                ssdpManufacturer = ssdpManufacturer,
                netbiosName = netbiosName,
                vendor = vendor,
                openPorts = sortedPorts
            )

            return DiscoveredHost(
                ip = ip,
                isGateway = isGateway,
                isSelf = isSelf,
                isNewInScan = isNewInScan,
                hostname = hostname,
                mdnsName = mdnsName,
                ssdpFriendlyName = ssdpFriendlyName,
                ssdpManufacturer = ssdpManufacturer,
                ssdpModel = ssdpModel,
                ssdpServer = ssdpServer,
                netbiosName = netbiosName,
                httpTitle = httpTitle,
                httpServer = httpServer,
                tlsCommonName = tlsCommonName,
                onvifModel = onvifModel,
                snmpSysName = snmpSysName,
                snmpSysDescr = snmpSysDescr,
                customName = override?.customName?.takeIf { it.isNotBlank() },
                isTrusted = override?.isTrusted ?: false,
                mac = cleanMac,
                vendor = vendor,
                isRandomizedMac = isRandomized,
                latencyMs = latencyMs,
                openPorts = sortedPorts,
                services = services,
                discoverySources = discoverySources.toSet(),
                securityFindings = findings,
                riskLevel = riskLevel,
                deviceType = deviceType
            )
        }
    }

    internal fun evaluateHostSecurity(
        openPorts: List<Int>,
        isGateway: Boolean
    ): Pair<RiskLevel, List<HostSecurityFinding>> {
        val findings = mutableListOf<HostSecurityFinding>()
        val portSet = openPorts.toSet()

        if (23 in portSet) {
            findings.add(HostSecurityFinding(23, "Telnet Exposto", "Acesso remoto sem criptografia (texto claro).", RiskLevel.HIGH))
        }
        if (21 in portSet) {
            findings.add(HostSecurityFinding(21, "FTP Sem Criptografia", "Protocolo FTP trafega credenciais sem TLS.", RiskLevel.HIGH))
        }
        if (2375 in portSet) {
            findings.add(HostSecurityFinding(2375, "Docker API Sem TLS", "Daemon Docker exposto sem autenticação mTLS.", RiskLevel.HIGH))
        }
        if (5555 in portSet) {
            findings.add(HostSecurityFinding(5555, "ADB over TCP Aberto", "Depuração Android acessível pela rede local.", RiskLevel.HIGH))
        }
        if (6379 in portSet) {
            findings.add(HostSecurityFinding(6379, "Redis Exposto", "Banco em memória acessível na LAN sem TLS padrão.", RiskLevel.HIGH))
        }
        if (445 in portSet) {
            findings.add(HostSecurityFinding(445, "Compartilhamento SMB", "Serviço de arquivos Windows/Samba acessível na LAN.", RiskLevel.MEDIUM))
        }
        if (3389 in portSet) {
            findings.add(HostSecurityFinding(3389, "RDP Remoto", "Área de Trabalho Remota acessível na rede.", RiskLevel.MEDIUM))
        }
        if (5900 in portSet) {
            findings.add(HostSecurityFinding(5900, "VNC Remoto", "Controle gráfico VNC aberto na rede local.", RiskLevel.MEDIUM))
        }
        if (554 in portSet) {
            findings.add(HostSecurityFinding(554, "Stream RTSP", "Stream de vídeo/câmera IP acessível na porta 554.", RiskLevel.MEDIUM))
        }
        if (!isGateway && (80 in portSet || 8080 in portSet) && 443 !in portSet && 8443 !in portSet) {
            val httpPort = if (80 in portSet) 80 else 8080
            findings.add(HostSecurityFinding(httpPort, "Painel HTTP Sem HTTPS", "Interface web sem criptografia TLS detectada.", RiskLevel.MEDIUM))
        }

        val maxRisk = when {
            findings.any { it.risk == RiskLevel.HIGH } -> RiskLevel.HIGH
            findings.any { it.risk == RiskLevel.MEDIUM } -> RiskLevel.MEDIUM
            else -> RiskLevel.SAFE
        }
        return maxRisk to findings
    }

    internal fun computeNetworkSecurityScore(hosts: List<DiscoveredHost>): Triple<Int, Int, Int> {
        val highCount = hosts.count { it.riskLevel == RiskLevel.HIGH }
        val mediumCount = hosts.count { it.riskLevel == RiskLevel.MEDIUM }
        val score = (100 - (highCount * 18) - (mediumCount * 6)).coerceIn(15, 100)
        return Triple(score, highCount, mediumCount)
    }

    fun scanNetwork(
        context: Context,
        wifiInfo: WifiNetworkInfo,
        previousHostIps: Set<String> = emptySet(),
        probeTimeoutMs: Int = 260,
        deviceOverrides: Map<String, DeviceProfileOverride> = emptyMap()
    ): Flow<LanScanProgress> = channelFlow {
        val localIp = wifiInfo.localIp
        if (!wifiInfo.isConnected || localIp.isNullOrBlank()) {
            send(
                LanScanProgress(
                    isScanning = false,
                    phaseLabel = "Sem rede local",
                    error = "Conecte-se a uma rede Wi-Fi para escanear dispositivos na LAN."
                )
            )
            return@channelFlow
        }

        val startMs = System.currentTimeMillis()
        val (targetIps, wasCapped) = SubnetAndMacUtils.enumerateLocalScanIps(localIp, wifiInfo.prefixLength)
        if (targetIps.isEmpty()) {
            send(
                LanScanProgress(
                    isScanning = false,
                    error = "Não foi possível calcular a faixa de IPs da sub-rede local."
                )
            )
            return@channelFlow
        }

        val hosts = ConcurrentHashMap<String, MutableHost>()
        fun getOrCreateHost(ip: String): MutableHost {
            return hosts.computeIfAbsent(ip) { key ->
                MutableHost(
                    ip = key,
                    isGateway = (key == wifiInfo.gatewayIp),
                    isSelf = (key == localIp),
                    isNewInScan = previousHostIps.isNotEmpty() && key !in previousHostIps
                )
            }
        }

        wifiInfo.gatewayIp?.let { gw ->
            val gwHost = getOrCreateHost(gw)
            gwHost.isGateway = true
            gwHost.discoverySources.add("Gateway")
            if (!wifiInfo.bssid.isNullOrBlank()) {
                gwHost.mac = wifiInfo.bssid
            }
        }
        val selfHost = getOrCreateHost(localIp)
        selfHost.isSelf = true
        selfHost.latencyMs = 0.2
        selfHost.discoverySources.add("Local")

        fun buildProgress(
            isScanning: Boolean,
            scannedCount: Int,
            phaseLabel: String
        ): LanScanProgress {
            val snapshot = hosts.values
                .map { it.toImmutable(deviceOverrides) }
                .sortedWith(
                    compareBy<DiscoveredHost>(
                        { !it.isGateway },
                        { !it.isSelf },
                        { SubnetAndMacUtils.ipToLong(it.ip) ?: Long.MAX_VALUE }
                    )
                )
            val (secScore, highCount, medCount) = computeNetworkSecurityScore(snapshot)
            return LanScanProgress(
                isScanning = isScanning,
                scannedCount = scannedCount,
                totalCount = targetIps.size,
                phaseLabel = phaseLabel,
                wasSubnetCapped = wasCapped,
                hosts = snapshot,
                networkSecurityScore = secScore,
                highRiskCount = highCount,
                mediumRiskCount = medCount,
                elapsedMs = System.currentTimeMillis() - startMs
            )
        }

        val total = targetIps.size
        val scanned = AtomicInteger(0)

        send(buildProgress(true, 0, "Varrendo LAN (ICMP + TCP + mDNS + SSDP)..."))

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("argos-lan-scan")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        try {
            coroutineScope {
                val ssdpJob = launch {
                    val ssdpHits = discoverSsdp(timeoutWindowMs = 2200L)
                    for ((ip, info) in ssdpHits) {
                        val h = getOrCreateHost(ip)
                        h.discoverySources.add("SSDP")
                        if (!info.server.isNullOrBlank()) h.ssdpServer = info.server
                        if (!info.friendlyName.isNullOrBlank()) h.ssdpFriendlyName = info.friendlyName
                        if (!info.manufacturer.isNullOrBlank()) h.ssdpManufacturer = info.manufacturer
                        if (!info.modelName.isNullOrBlank()) h.ssdpModel = info.modelName
                    }
                }

                val mdnsJob = launch {
                    val mdnsHits = discoverMdns(timeoutWindowMs = 2100L)
                    for ((ip, name) in mdnsHits) {
                        val h = getOrCreateHost(ip)
                        h.discoverySources.add("mDNS")
                        if (h.mdnsName.isNullOrBlank()) {
                            h.mdnsName = name
                        }
                    }
                }

                val onvifJob = launch {
                    val onvifHits = discoverOnvifWsDiscovery(timeoutWindowMs = 1900L)
                    for ((ip, model) in onvifHits) {
                        val h = getOrCreateHost(ip)
                        h.discoverySources.add("ONVIF")
                        if (!model.isNullOrBlank()) {
                            h.onvifModel = model
                        }
                    }
                }

                val semaphore = Semaphore(48)
                targetIps.map { ip ->
                    async {
                        semaphore.withPermit {
                            val probe = probeHostQuick(ip, probeTimeoutMs)
                            if (probe.alive || ip == localIp || ip == wifiInfo.gatewayIp) {
                                val h = getOrCreateHost(ip)
                                if (probe.latencyMs != null && h.latencyMs == null) {
                                    h.latencyMs = probe.latencyMs
                                }
                                h.openPorts.addAll(probe.openPorts)
                                h.discoverySources.addAll(probe.sources)
                            }
                            val done = scanned.incrementAndGet()
                            if (probe.alive || done % 10 == 0 || done == total) {
                                trySend(buildProgress(true, done, "Varrendo IPs ($done/$total)..."))
                            }
                        }
                    }
                }.awaitAll()

                ssdpJob.join()
                mdnsJob.join()
                onvifJob.join()
            }

            send(buildProgress(true, total, "Identificando NetBIOS, SNMP, ONVIF, HTTP Titles, TLS e MACs..."))

            // Best-effort /proc/net/arp + ip neigh
            val arpMap = readProcArpSafe() + readIpNeighSafe()
            for ((ip, mac) in arpMap) {
                hosts[ip]?.let {
                    if (it.mac.isNullOrBlank()) it.mac = mac
                }
            }

            coroutineScope {
                val liveHosts = hosts.values.toList()
                val enrichSem = Semaphore(16)
                liveHosts.map { host ->
                    async {
                        enrichSem.withPermit {
                            // 1. NetBIOS NBSTAT (UDP 137)
                            val nb = queryNetbiosNbstat(host.ip, timeoutMs = 340)
                            if (nb != null) {
                                host.discoverySources.add("NetBIOS")
                                if (!nb.first.isNullOrBlank()) host.netbiosName = nb.first
                                if (!nb.second.isNullOrBlank() && host.mac.isNullOrBlank()) {
                                    host.mac = nb.second
                                }
                            }

                            // 2. HTTP Title & Server Fingerprinting (LAN apenas)
                            val httpPort = listOf(80, 8080, 8008).firstOrNull { it in host.openPorts }
                            if (httpPort != null && SubnetAndMacUtils.isPrivateIp(host.ip)) {
                                val fp = probeLanHttpFingerprint(host.ip, httpPort)
                                if (fp != null) {
                                    host.discoverySources.add("HTTP")
                                    if (!fp.first.isNullOrBlank()) host.httpTitle = fp.first
                                    if (!fp.second.isNullOrBlank()) host.httpServer = fp.second
                                }
                            }

                            // 3. Leitura passiva do CN do certificado TLS (LAN apenas)
                            val tlsPort = listOf(443, 8443).firstOrNull { it in host.openPorts }
                            if (tlsPort != null && SubnetAndMacUtils.isPrivateIp(host.ip)) {
                                val cn = probeLanTlsCommonName(host.ip, tlsPort)
                                if (!cn.isNullOrBlank()) {
                                    host.discoverySources.add("TLS")
                                    host.tlsCommonName = cn
                                }
                            }

                            // 4. Reverse DNS com timeout curto
                            if (host.hostname.isNullOrBlank() && host.mdnsName.isNullOrBlank()) {
                                val rdns = withTimeoutOrNull(350L) {
                                    runCatching {
                                        val resolved = InetAddress.getByName(host.ip).canonicalHostName
                                        if (resolved != host.ip) resolved else null
                                    }.getOrNull()
                                }
                                if (!rdns.isNullOrBlank()) {
                                    host.hostname = rdns
                                }
                            }

                            // 5. SNMPv2c sysName & sysDescr (UDP 161) para switches, roteadores e impressoras
                            val snmpInfo = querySnmpSysInfo(host.ip, timeoutMs = 320)
                            if (snmpInfo != null) {
                                host.discoverySources.add("SNMP")
                                if (!snmpInfo.first.isNullOrBlank()) host.snmpSysName = snmpInfo.first
                                if (!snmpInfo.second.isNullOrBlank()) host.snmpSysDescr = snmpInfo.second
                            }
                        }
                    }
                }.awaitAll()
            }

            send(buildProgress(false, total, "Concluído"))
        } finally {
            runCatching {
                if (multicastLock?.isHeld == true) {
                    multicastLock.release()
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private data class QuickHostProbe(
        val alive: Boolean,
        val latencyMs: Double?,
        val openPorts: List<Int>,
        val sources: Set<String>
    )

    private suspend fun probeHostQuick(ip: String, tcpTimeoutMs: Int): QuickHostProbe = coroutineScope {
        val sources = linkedSetOf<String>()
        val openPorts = mutableListOf<Int>()
        var latency: Double? = null

        val icmpDeferred = async {
            PingEngine.singlePingIcmp(ip, timeoutSec = 1)
        }

        val tcpJobs = QUICK_PROBE_PORTS.map { port ->
            async {
                val t0 = System.nanoTime()
                val ok = runCatching {
                    Socket().use { s -> s.connect(InetSocketAddress(ip, port), tcpTimeoutMs) }
                    true
                }.getOrDefault(false)
                if (ok) port to ((System.nanoTime() - t0) / 1_000_000.0) else null
            }
        }

        val icmpLat = icmpDeferred.await()
        if (icmpLat != null) {
            latency = icmpLat
            sources.add("ICMP")
        }

        val tcpHits = tcpJobs.awaitAll().filterNotNull()
        if (tcpHits.isNotEmpty()) {
            sources.add("TCP")
            for ((p, lat) in tcpHits) {
                openPorts.add(p)
                if (latency == null) latency = lat
            }
        }

        QuickHostProbe(
            alive = icmpLat != null || tcpHits.isNotEmpty(),
            latencyMs = latency,
            openPorts = openPorts,
            sources = sources
        )
    }

    internal fun extractHttpFingerprint(rawResponse: String): Pair<String?, String?> {
        if (rawResponse.isBlank()) return null to null
        val serverMatch = Regex("""(?im)^Server:\s*([^\r\n]+)""").find(rawResponse)
        val server = serverMatch?.groupValues?.getOrNull(1)?.trim()?.take(64)?.ifBlank { null }

        val titleMatch = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(rawResponse)
        val rawTitle = titleMatch?.groupValues?.getOrNull(1)
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(64)
        val uselessTitles = setOf("404 not found", "403 forbidden", "401 unauthorized", "301 moved permanently", "302 found", "bad request", "error", "welcome", "index of /")
        val title = rawTitle?.takeIf { it.isNotBlank() && it.lowercase(Locale.ROOT) !in uselessTitles }
        return title to server
    }

    private fun probeLanHttpFingerprint(ip: String, port: Int): Pair<String?, String?>? {
        if (!SubnetAndMacUtils.isPrivateIp(ip)) return null
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), 650)
                socket.soTimeout = 650
                val req = "GET / HTTP/1.0\r\nHost: $ip\r\nUser-Agent: Argos/2.0\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                val buf = ByteArray(6144)
                val totalRead = socket.getInputStream().read(buf)
                if (totalRead <= 0) return null
                val raw = String(buf, 0, totalRead, Charsets.UTF_8)
                val fp = extractHttpFingerprint(raw)
                if (fp.first == null && fp.second == null) null else fp
            }
        }.getOrNull()
    }

    internal fun extractCnFromDn(dn: String): String? {
        val match = Regex("""(?:^|,\s*)CN=([^,]+)""", RegexOption.IGNORE_CASE).find(dn) ?: return null
        val cn = match.groupValues[1].trim().removeSurrounding("\"")
        if (cn.isBlank() || cn.equals("localhost", ignoreCase = true) || cn == "*") return null
        return cn.take(64)
    }

    private fun probeLanTlsCommonName(ip: String, port: Int): String? {
        if (!SubnetAndMacUtils.isPrivateIp(ip)) return null
        return runCatching {
            val lanOnlyTrustManager = arrayOf<X509TrustManager>(
                object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                }
            )
            val sslCtx = SSLContext.getInstance("TLS")
            sslCtx.init(null, lanOnlyTrustManager, SecureRandom())
            val socket = sslCtx.socketFactory.createSocket() as SSLSocket
            socket.use { ssl ->
                ssl.connect(InetSocketAddress(ip, port), 650)
                ssl.soTimeout = 650
                ssl.startHandshake()
                val cert = ssl.session.peerCertificates.firstOrNull() as? X509Certificate ?: return null
                extractCnFromDn(cert.subjectX500Principal.name)
            }
        }.getOrNull()
    }

    internal data class SsdpDeviceInfo(
        val server: String? = null,
        val location: String? = null,
        val friendlyName: String? = null,
        val manufacturer: String? = null,
        val modelName: String? = null
    )

    internal fun parseSsdpResponseHeaders(rawResponse: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        for (line in rawResponse.lines()) {
            val idx = line.indexOf(':')
            if (idx > 0) {
                val k = line.substring(0, idx).trim().lowercase(Locale.ROOT)
                val v = line.substring(idx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    map[k] = v
                }
            }
        }
        return map
    }

    internal fun parseSsdpDeviceXml(xml: String): Triple<String?, String?, String?> {
        fun extractTag(tag: String): String? {
            val regex = Regex("<$tag[^>]*>([^<]+)</$tag>", RegexOption.IGNORE_CASE)
            return regex.find(xml)?.groupValues?.getOrNull(1)?.trim()?.ifBlank { null }
        }
        return Triple(
            extractTag("friendlyName"),
            extractTag("manufacturer"),
            extractTag("modelName")
        )
    }

    private suspend fun discoverSsdp(timeoutWindowMs: Long): Map<String, SsdpDeviceInfo> {
        val rawHits = LinkedHashMap<String, SsdpDeviceInfo>()
        val probe = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: 239.255.255.250:1900\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 2\r\n")
            append("ST: ssdp:all\r\n")
            append("\r\n")
        }.toByteArray(Charsets.US_ASCII)

        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 450
                val group = InetAddress.getByName("239.255.255.250")
                repeat(2) {
                    socket.send(DatagramPacket(probe, probe.size, group, 1900))
                }

                val deadline = System.currentTimeMillis() + timeoutWindowMs
                val buffer = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    val got = runCatching {
                        socket.receive(packet)
                        true
                    }.getOrDefault(false)
                    if (!got) continue

                    val ip = packet.address.hostAddress ?: continue
                    val body = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val headers = parseSsdpResponseHeaders(body)
                    val existing = rawHits[ip]
                    rawHits[ip] = SsdpDeviceInfo(
                        server = headers["server"] ?: existing?.server,
                        location = headers["location"] ?: existing?.location
                    )
                }
            }
        }

        return coroutineScope {
            rawHits.entries.map { (ip, info) ->
                async {
                    val loc = info.location
                    if (!loc.isNullOrBlank()) {
                        val parsedXml = fetchSsdpXmlSafe(loc)
                        if (parsedXml != null) {
                            ip to info.copy(
                                friendlyName = parsedXml.first,
                                manufacturer = parsedXml.second,
                                modelName = parsedXml.third
                            )
                        } else {
                            ip to info
                        }
                    } else {
                        ip to info
                    }
                }
            }.awaitAll().toMap()
        }
    }

    private fun fetchSsdpXmlSafe(locationUrl: String): Triple<String?, String?, String?>? {
        return runCatching {
            val url = URL(locationUrl)
            if (url.protocol !in listOf("http", "https")) return null
            if (!SubnetAndMacUtils.isPrivateIp(url.host)) return null
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 1300
                readTimeout = 1300
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode !in 200..299) return null
                val xml = conn.inputStream.bufferedReader().use { it.readText().take(24_000) }
                parseSsdpDeviceXml(xml)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun discoverMdns(timeoutWindowMs: Long): Map<String, String> {
        val hits = LinkedHashMap<String, String>()
        val queries = listOf(
            "_services._dns-sd._udp.local",
            "_googlecast._tcp.local",
            "_airplay._tcp.local",
            "_companion-link._tcp.local",
            "_hap._tcp.local",
            "_spotify-connect._tcp.local",
            "_androidtvremote2._tcp.local",
            "_ipp._tcp.local",
            "_http._tcp.local",
            "_smb._tcp.local"
        )

        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 400
                val mdnsAddr = InetAddress.getByName("224.0.0.251")
                for (q in queries) {
                    val packetBytes = buildMdnsPtrQuery(q)
                    socket.send(DatagramPacket(packetBytes, packetBytes.size, mdnsAddr, 5353))
                }

                val deadline = System.currentTimeMillis() + timeoutWindowMs
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(buf, buf.size)
                    val got = runCatching {
                        socket.receive(packet)
                        true
                    }.getOrDefault(false)
                    if (!got) continue

                    val ip = packet.address.hostAddress ?: continue
                    val extractedName = parseMdnsFriendlyLabel(packet.data, packet.length)
                    if (!extractedName.isNullOrBlank() && ip !in hits) {
                        hits[ip] = extractedName
                    }
                }
            }
        }
        return hits
    }

    private fun buildMdnsPtrQuery(name: String): ByteArray {
        val out = ArrayList<Byte>(64)
        out.addAll(listOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in name.split('.')) {
            val bytes = label.toByteArray(Charsets.UTF_8)
            out.add(bytes.size.toByte())
            bytes.forEach { out.add(it) }
        }
        out.add(0)
        out.addAll(listOf(0, 12))
        out.addAll(listOf(0, 1))
        return out.toByteArray()
    }

    internal fun decodeDnsName(data: ByteArray, length: Int, startOffset: Int): Pair<String, Int>? {
        if (startOffset < 0 || startOffset >= length) return null
        val labels = mutableListOf<String>()
        var pos = startOffset
        var jumped = false
        var nextOffset = startOffset
        var jumps = 0

        while (pos < length && jumps < 10) {
            val len = data[pos].toInt() and 0xFF
            if (len == 0) {
                if (!jumped) nextOffset = pos + 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                if (pos + 1 >= length) return null
                val ptr = ((len and 0x3F) shl 8) or (data[pos + 1].toInt() and 0xFF)
                if (!jumped) nextOffset = pos + 2
                jumped = true
                pos = ptr
                jumps++
                continue
            }
            pos += 1
            if (pos + len > length) return null
            val lbl = String(data, pos, len, Charsets.UTF_8)
            labels.add(lbl)
            pos += len
            if (!jumped) nextOffset = pos
        }
        return if (labels.isNotEmpty()) labels.joinToString(".") to nextOffset else null
    }

    private fun parseMdnsFriendlyLabel(data: ByteArray, length: Int): String? {
        if (length < 16) return null
        val text = String(data, 12, length - 12, Charsets.ISO_8859_1)
        val fnMatch = Regex("""fn=([A-Za-z0-9 _\-().]{2,40})""").find(text)
        if (fnMatch != null) return fnMatch.groupValues[1].trim()

        // Tenta decodificar o primeiro nome de registro na seção de respostas
        val qdCount = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        var cursor = 12
        repeat(qdCount.coerceAtMost(8)) {
            val skipped = decodeDnsName(data, length, cursor) ?: return@repeat
            cursor = skipped.second + 4
        }
        val anCount = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)
        if (anCount > 0 && cursor < length) {
            val ansName = decodeDnsName(data, length, cursor)?.first
            if (!ansName.isNullOrBlank() && ansName.endsWith(".local", ignoreCase = true) && !ansName.startsWith("_")) {
                return ansName
            }
        }

        val localMatch = Regex("""([A-Za-z0-9][A-Za-z0-9\-_]{1,32})\.local""").find(text)
        if (localMatch != null) return "${localMatch.groupValues[1]}.local"
        return null
    }

    internal fun parseNetbiosNbstatResponse(data: ByteArray, length: Int): Pair<String?, String?>? {
        if (length < 36 || length > data.size) return null

        var pos = 12
        while (pos < length) {
            val len = data[pos].toInt() and 0xFF
            if (len == 0) {
                pos += 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                pos += 2
                break
            }
            pos += 1 + len
        }
        pos += 10
        if (pos >= length) return null

        val numNames = data[pos].toInt() and 0xFF
        pos += 1
        if (numNames <= 0 || numNames > 64) return null

        var bestName: String? = null
        for (i in 0 until numNames) {
            if (pos + 18 > length) return null
            val rawName = String(data, pos, 15, Charsets.US_ASCII)
                .replace(Regex("[^\\x20-\\x7E]"), "")
                .trim()
            val suffix = data[pos + 15].toInt() and 0xFF
            val flags = ((data[pos + 16].toInt() and 0xFF) shl 8) or (data[pos + 17].toInt() and 0xFF)
            val isGroup = (flags and 0x8000) != 0

            if (!isGroup && rawName.isNotBlank() && (suffix == 0x00 || suffix == 0x20)) {
                if (bestName == null || suffix == 0x00) {
                    bestName = rawName
                }
            }
            pos += 18
        }

        var macStr: String? = null
        if (pos + 6 <= length) {
            val macBytes = (0 until 6).map { idx -> data[pos + idx].toInt() and 0xFF }
            if (macBytes.any { it != 0 }) {
                macStr = macBytes.joinToString(":") { "%02X".format(it) }
            }
        }

        if (bestName == null && macStr == null) return null
        return bestName to macStr
    }

    private fun queryNetbiosNbstat(ip: String, timeoutMs: Int): Pair<String?, String?>? {
        val query = byteArrayOf(
            0x82.toByte(), 0x28, 0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x20, 0x43, 0x4B, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
            0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41, 0x41,
            0x41, 0x00, 0x00, 0x21, 0x00, 0x01
        )
        return runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs
                val addr = InetAddress.getByName(ip)
                socket.send(DatagramPacket(query, query.size, addr, 137))
                val buf = ByteArray(1024)
                val resp = DatagramPacket(buf, buf.size)
                socket.receive(resp)
                parseNetbiosNbstatResponse(resp.data, resp.length)
            }
        }.getOrNull()
    }

    private fun readProcArpSafe(): Map<String, String> {
        val result = linkedMapOf<String, String>()
        runCatching {
            val file = File("/proc/net/arp")
            if (!file.exists() || !file.canRead()) return result
            file.readLines().drop(1).forEach { line ->
                val cols = line.trim().split(Regex("\\s+"))
                if (cols.size >= 4) {
                    val ip = cols[0]
                    val mac = cols[3].uppercase(Locale.ROOT)
                    if (SubnetAndMacUtils.ipToLong(ip) != null && mac != "00:00:00:00:00:00") {
                        result[ip] = mac
                    }
                }
            }
        }
        return result
    }

    private fun readIpNeighSafe(): Map<String, String> {
        val result = linkedMapOf<String, String>()
        runCatching {
            val proc = ProcessBuilder("/system/bin/ip", "neigh", "show")
                .redirectErrorStream(true)
                .start()
            val lines = proc.inputStream.bufferedReader().use { it.readLines() }
            proc.waitFor()
            val macRegex = Regex("""([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}""")
            for (line in lines) {
                val ip = line.trim().substringBefore(" ")
                val macMatch = macRegex.find(line) ?: continue
                val mac = macMatch.value.uppercase(Locale.ROOT)
                if (SubnetAndMacUtils.ipToLong(ip) != null && mac != "00:00:00:00:00:00") {
                    result[ip] = mac
                }
            }
        }
        return result
    }

    private fun discoverOnvifWsDiscovery(timeoutWindowMs: Long): Map<String, String> {
        val hits = LinkedHashMap<String, String>()
        val msgId = java.util.UUID.randomUUID().toString()
        val soapProbe = """
            <?xml version="1.0" encoding="UTF-8"?>
            <e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope"
                        xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                        xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                        xmlns:dn="http://www.onvif.org/ver10/network/wsdl">
              <e:Header>
                <w:MessageID>uuid:$msgId</w:MessageID>
                <w:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To>
                <w:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action>
              </e:Header>
              <e:Body>
                <d:Probe>
                  <d:Types>dn:NetworkVideoTransmitter</d:Types>
                </d:Probe>
              </e:Body>
            </e:Envelope>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 450
                val group = InetAddress.getByName("239.255.255.250")
                socket.send(DatagramPacket(soapProbe, soapProbe.size, group, 3702))

                val deadline = System.currentTimeMillis() + timeoutWindowMs
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    val got = runCatching {
                        socket.receive(pkt)
                        true
                    }.getOrDefault(false)
                    if (!got) continue

                    val ip = pkt.address.hostAddress ?: continue
                    val xml = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    val hardwareMatch = Regex("""onvif://www\.onvif\.org/hardware/([^\s<"]+)""", RegexOption.IGNORE_CASE).find(xml)
                    val nameMatch = Regex("""onvif://www\.onvif\.org/name/([^\s<"]+)""", RegexOption.IGNORE_CASE).find(xml)
                    val label = listOfNotNull(
                        nameMatch?.groupValues?.getOrNull(1)?.replace("%20", " "),
                        hardwareMatch?.groupValues?.getOrNull(1)?.replace("%20", " ")
                    ).firstOrNull()?.ifBlank { "Câmera ONVIF" } ?: "Câmera / NVR ONVIF"
                    hits[ip] = "ONVIF: $label"
                }
            }
        }
        return hits
    }

    private fun querySnmpSysInfo(ip: String, timeoutMs: Int): Pair<String?, String?>? {
        if (!SubnetAndMacUtils.isPrivateIp(ip)) return null
        // SNMPv2c GET-REQUEST community "public" para sysDescr.0 (1.3.6.1.2.1.1.1.0) e sysName.0 (1.3.6.1.2.1.1.5.0)
        val snmpPacket = byteArrayOf(
            0x30, 0x39,
            0x02, 0x01, 0x01, // version: v2c (1)
            0x04, 0x06, 0x70, 0x75, 0x62, 0x6C, 0x69, 0x63, // community: "public"
            0xA0.toByte(), 0x2C, // GetRequest-PDU
            0x02, 0x02, 0x1A, 0x2B, // request-id
            0x02, 0x01, 0x00, // error-status
            0x02, 0x01, 0x00, // error-index
            0x30, 0x20, // variable-bindings
            // VarBind 1: 1.3.6.1.2.1.1.5.0 (sysName.0)
            0x30, 0x0E,
            0x06, 0x08, 0x2B, 0x06, 0x01, 0x02, 0x01, 0x01, 0x05, 0x00,
            0x05, 0x00,
            // VarBind 2: 1.3.6.1.2.1.1.1.0 (sysDescr.0)
            0x30, 0x0E,
            0x06, 0x08, 0x2B, 0x06, 0x01, 0x02, 0x01, 0x01, 0x01, 0x00,
            0x05, 0x00
        )
        return runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs
                val addr = InetAddress.getByName(ip)
                socket.send(DatagramPacket(snmpPacket, snmpPacket.size, addr, 161))
                val buf = ByteArray(1500)
                val resp = DatagramPacket(buf, buf.size)
                socket.receive(resp)
                parseSnmpOctetStrings(resp.data, resp.length)
            }
        }.getOrNull()
    }

    internal fun parseSnmpOctetStrings(data: ByteArray, length: Int): Pair<String?, String?>? {
        if (length < 24) return null
        val strings = mutableListOf<String>()
        var i = 15 // Pula cabeçalho inicial e community "public"
        while (i < length - 2) {
            if (data[i] == 0x04.toByte()) {
                var strLen = data[i + 1].toInt() and 0xFF
                var offset = i + 2
                if ((strLen and 0x80) != 0) {
                    val numBytes = strLen and 0x7F
                    if (numBytes in 1..2 && offset + numBytes < length) {
                        strLen = 0
                        for (b in 0 until numBytes) {
                            strLen = (strLen shl 8) or (data[offset + b].toInt() and 0xFF)
                        }
                        offset += numBytes
                    } else {
                        i++
                        continue
                    }
                }
                if (strLen in 2..256 && offset + strLen <= length) {
                    val str = String(data, offset, strLen, Charsets.UTF_8)
                        .replace(Regex("[^\\x20-\\x7E]"), " ")
                        .trim()
                    if (str.isNotBlank() && str != "public") {
                        strings.add(str)
                    }
                    i = offset + strLen
                    continue
                }
            }
            i++
        }
        if (strings.isEmpty()) return null
        val sysName = strings.firstOrNull()?.take(64)
        val sysDescr = strings.getOrNull(1)?.take(100)
        return sysName to sysDescr
    }
}
