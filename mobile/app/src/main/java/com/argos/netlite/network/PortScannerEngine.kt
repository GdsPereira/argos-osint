package com.argos.netlite.network

import com.argos.netlite.model.PortResult
import com.argos.netlite.model.PortScanPreset
import com.argos.netlite.model.PortScanProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

object PortScannerEngine {

    val TOP_25_PORTS: List<Int> = listOf(
        21, 22, 23, 25, 53, 80, 110, 135, 139, 143,
        443, 445, 548, 554, 631, 993, 995, 1433, 3306, 3389,
        5432, 5900, 8080, 8443, 9100
    )

    val WEB_REMOTE_PORTS: List<Int> = listOf(
        22, 80, 443, 3000, 3389, 5000, 5900, 8000, 8080, 8443, 8888, 9000, 9443
    )

    val TOP_100_PORTS: List<Int> = listOf(
        7, 9, 20, 21, 22, 23, 25, 37, 49, 53,
        67, 68, 69, 80, 81, 88, 110, 111, 113, 119,
        123, 135, 137, 138, 139, 143, 161, 162, 179, 199,
        389, 427, 443, 444, 445, 465, 500, 514, 515, 543,
        544, 548, 554, 587, 631, 636, 873, 902, 990, 993,
        995, 1080, 1194, 1433, 1521, 1723, 1883, 2049, 2082, 2083,
        2181, 2375, 2376, 3000, 3128, 3306, 3389, 3690, 4000, 4443,
        4500, 4848, 5000, 5001, 5060, 5353, 5432, 5601, 5672, 5800,
        5900, 5985, 5986, 6379, 6443, 7001, 7070, 7443, 8000, 8008,
        8009, 8080, 8081, 8443, 8883, 8888, 9000, 9090, 9100, 9200,
        9443, 11211, 27017, 37777, 62078
    ).distinct()

    val PORT_SERVICES: Map<Int, String> = mapOf(
        7 to "Echo",
        9 to "Discard / WoL",
        20 to "FTP-Data",
        21 to "FTP",
        22 to "SSH",
        23 to "Telnet",
        25 to "SMTP",
        53 to "DNS",
        80 to "HTTP",
        81 to "HTTP-Alt",
        88 to "Kerberos",
        110 to "POP3",
        111 to "RPCBind",
        123 to "NTP",
        135 to "MSRPC",
        139 to "NetBIOS-SSN",
        143 to "IMAP",
        161 to "SNMP",
        389 to "LDAP",
        427 to "SLP",
        443 to "HTTPS",
        445 to "SMB",
        465 to "SMTPS",
        514 to "Syslog",
        515 to "LPD Printer",
        548 to "AFP (Apple)",
        554 to "RTSP (Câmera)",
        587 to "SMTP-Sub",
        631 to "IPP (Impressora)",
        636 to "LDAPS",
        873 to "Rsync",
        993 to "IMAPS",
        995 to "POP3S",
        1080 to "SOCKS",
        1194 to "OpenVPN",
        1433 to "MSSQL",
        1521 to "Oracle DB",
        1883 to "MQTT",
        2049 to "NFS",
        2375 to "Docker API",
        2376 to "Docker TLS",
        3000 to "Node / Grafana",
        3128 to "Squid Proxy",
        3306 to "MySQL / MariaDB",
        3389 to "RDP",
        5000 to "UPnP / Synology",
        5001 to "Synology HTTPS",
        5060 to "SIP",
        5353 to "mDNS",
        5432 to "PostgreSQL",
        5555 to "ADB (Android Debug)",
        5601 to "Kibana",
        5672 to "RabbitMQ",
        5900 to "VNC",
        5985 to "WinRM HTTP",
        5986 to "WinRM HTTPS",
        6379 to "Redis",
        6443 to "Kubernetes API",
        8000 to "HTTP Dev",
        8008 to "Chromecast HTTP",
        8009 to "Chromecast / AJP",
        8080 to "HTTP-Proxy / Alt",
        8081 to "HTTP-Admin",
        8443 to "HTTPS-Alt",
        8883 to "MQTT TLS",
        8888 to "Jupyter / WebUI",
        9000 to "Sonar / Portainer",
        9090 to "Prometheus / Cockpit",
        9100 to "RAW Print (JetDirect)",
        9200 to "Elasticsearch",
        9443 to "Portainer HTTPS",
        11211 to "Memcached",
        27017 to "MongoDB",
        37777 to "Dahua DVR/Cam",
        62078 to "Apple iDevice Sync"
    )

    fun portsForPreset(preset: PortScanPreset, customInput: String): List<Int> {
        return when (preset) {
            PortScanPreset.TOP_25 -> TOP_25_PORTS
            PortScanPreset.TOP_100 -> TOP_100_PORTS
            PortScanPreset.WEB_REMOTE -> WEB_REMOTE_PORTS
            PortScanPreset.CUSTOM -> parseCustomPorts(customInput)
        }
    }

    fun parseCustomPorts(input: String, maxPorts: Int = 1024): List<Int> {
        if (input.isBlank()) return emptyList()
        val collected = LinkedHashSet<Int>()
        val tokens = input.split(',', ';', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }

        for (token in tokens) {
            if (collected.size >= maxPorts) break
            if ('-' in token) {
                val bounds = token.split('-', limit = 2)
                val start = bounds.getOrNull(0)?.trim()?.toIntOrNull()
                val end = bounds.getOrNull(1)?.trim()?.toIntOrNull()
                if (start != null && end != null && start in 1..65535 && end in 1..65535) {
                    val low = minOf(start, end)
                    val high = maxOf(start, end)
                    for (p in low..high) {
                        collected.add(p)
                        if (collected.size >= maxPorts) break
                    }
                }
            } else {
                val p = token.toIntOrNull()
                if (p != null && p in 1..65535) {
                    collected.add(p)
                }
            }
        }
        return collected.sorted()
    }

    fun scanPorts(
        target: String,
        ports: List<Int>,
        timeoutMs: Int = 380
    ): Flow<PortScanProgress> = channelFlow {
        val cleanTarget = target.trim()
        if (cleanTarget.isEmpty() || ports.isEmpty()) {
            send(PortScanProgress(isScanning = false, target = cleanTarget, error = "Informe um host/IP e portas válidas."))
            return@channelFlow
        }

        val startTime = System.currentTimeMillis()
        val resolvedIp = runCatching { InetAddress.getByName(cleanTarget).hostAddress }.getOrNull()
        if (resolvedIp == null) {
            send(
                PortScanProgress(
                    isScanning = false,
                    target = cleanTarget,
                    error = "Não foi possível resolver o host '$cleanTarget'."
                )
            )
            return@channelFlow
        }

        val total = ports.size
        val openMap = ConcurrentHashMap<Int, PortResult>()
        val completed = AtomicInteger(0)
        val semaphore = Semaphore(64)

        send(
            PortScanProgress(
                isScanning = true,
                target = cleanTarget,
                resolvedIp = resolvedIp,
                scannedCount = 0,
                totalCount = total
            )
        )

        coroutineScope {
            ports.map { port ->
                async {
                    semaphore.withPermit {
                        val result = probeSinglePort(resolvedIp, port, timeoutMs)
                        if (result != null) {
                            openMap[port] = result
                        }
                        val done = completed.incrementAndGet()
                        if (result != null || done % 8 == 0 || done == total) {
                            trySend(
                                PortScanProgress(
                                    isScanning = done < total,
                                    target = cleanTarget,
                                    resolvedIp = resolvedIp,
                                    scannedCount = done,
                                    totalCount = total,
                                    openPorts = openMap.values.sortedBy { it.port },
                                    elapsedMs = System.currentTimeMillis() - startTime
                                )
                            )
                        }
                    }
                }
            }.awaitAll()
        }

        send(
            PortScanProgress(
                isScanning = false,
                target = cleanTarget,
                resolvedIp = resolvedIp,
                scannedCount = total,
                totalCount = total,
                openPorts = openMap.values.sortedBy { it.port },
                elapsedMs = System.currentTimeMillis() - startTime
            )
        )
    }.flowOn(Dispatchers.IO)

    private fun probeSinglePort(ip: String, port: Int, timeoutMs: Int): PortResult? {
        val t0 = System.currentTimeMillis()
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                val latency = System.currentTimeMillis() - t0
                val banner = runCatching { grabBanner(socket, ip, port) }.getOrNull()
                PortResult(
                    port = port,
                    serviceName = PORT_SERVICES[port] ?: "TCP/$port",
                    banner = banner,
                    latencyMs = latency
                )
            }
        }.getOrNull()
    }

    private fun grabBanner(socket: Socket, ip: String, port: Int): String? {
        socket.soTimeout = 550
        val httpPorts = setOf(80, 81, 3000, 5000, 8000, 8008, 8080, 8081, 8888, 9000, 9090)
        if (port in httpPorts) {
            val req = "HEAD / HTTP/1.0\r\nHost: $ip\r\nUser-Agent: Argos/2.0\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().flush()
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val statusLine = reader.readLine()?.trim()
            var serverLine: String? = null
            for (i in 0 until 10) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) break
                if (line.startsWith("Server:", ignoreCase = true)) {
                    serverLine = line.substringAfter(':').trim()
                    break
                }
            }
            val combined = listOfNotNull(statusLine, serverLine?.let { "Server: $it" }).joinToString(" • ")
            return sanitizeBanner(combined)
        }

        if (port in setOf(21, 22, 25, 110, 143, 554, 3306, 5900, 6379)) {
            if (port == 6379) {
                socket.getOutputStream().write("PING\r\n".toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
            }
            val buf = ByteArray(192)
            val read = socket.getInputStream().read(buf)
            if (read > 0) {
                return sanitizeBanner(String(buf, 0, read, Charsets.UTF_8))
            }
        }
        return null
    }

    private fun sanitizeBanner(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val clean = raw
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("[^\\x20-\\x7E]"), "")
            .trim()
            .take(96)
        return clean.ifBlank { null }
    }
}
