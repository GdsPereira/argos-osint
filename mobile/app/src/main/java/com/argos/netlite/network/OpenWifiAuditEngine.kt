package com.argos.netlite.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import com.argos.netlite.model.OpenWifiAuditResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import kotlin.coroutines.resume

/**
 * Motor defensivo de auditoria OPSEC para redes Wi-Fi abertas.
 *
 * Executa exclusivamente verificações passivas/defensivas (Captive Portal,
 * integridade DNS, validação TLS/MITM e exposição do gateway/isolamento de clientes)
 * usando o Network API oficial do Android com consentimento explícito do usuário.
 */
object OpenWifiAuditEngine {

    private val KNOWN_ONE_ONE_IPS = setOf("1.1.1.1", "1.0.0.1")

    suspend fun auditOpenNetwork(
        context: Context,
        ssid: String,
        bssid: String,
        currentConnectedBssid: String?
    ): OpenWifiAuditResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@withContext OpenWifiAuditResult(
                ssid = ssid,
                bssid = bssid,
                testedAtMs = now,
                connectedSuccessfully = false,
                hasCaptivePortal = false,
                verdictBadge = "ERRO",
                error = "ConnectivityManager indisponível neste aparelho."
            )

        val alreadyConnected = !currentConnectedBssid.isNullOrBlank() &&
            currentConnectedBssid.equals(bssid, ignoreCase = true)

        if (alreadyConnected) {
            val activeWifi = findActiveWifiNetwork(cm)
            if (activeWifi != null) {
                return@withContext runChecksOnNetwork(cm, activeWifi, ssid, bssid, now)
            }
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext OpenWifiAuditResult(
                ssid = ssid,
                bssid = bssid,
                testedAtMs = now,
                connectedSuccessfully = false,
                hasCaptivePortal = false,
                verdictBadge = "CONECTE MANUAL",
                error = "No Android 9 ou inferior, conecte-se manualmente à rede aberta e toque em Auditar novamente."
            )
        }

        val cleanSsid = ssid.trim()
        if (cleanSsid.isBlank() || cleanSsid == "<SSID Oculto>") {
            return@withContext OpenWifiAuditResult(
                ssid = ssid,
                bssid = bssid,
                testedAtMs = now,
                connectedSuccessfully = false,
                hasCaptivePortal = false,
                verdictBadge = "SSID OCULTO",
                error = "Não é possível solicitar conexão automática para SSID oculto."
            )
        }

        val specifierBuilder = WifiNetworkSpecifier.Builder().setSsid(cleanSsid)
        runCatching { MacAddress.fromString(bssid) }.getOrNull()?.let { mac ->
            specifierBuilder.setBssid(mac)
        }

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .setNetworkSpecifier(specifierBuilder.build())
            .build()

        var callbackRef: ConnectivityManager.NetworkCallback? = null
        try {
            val boundNetwork = withTimeoutOrNull(22_000L) {
                suspendCancellableCoroutine<Network?> { cont ->
                    val cb = object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            if (cont.isActive) cont.resume(network)
                        }

                        override fun onUnavailable() {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                    callbackRef = cb
                    cont.invokeOnCancellation {
                        runCatching { cm.unregisterNetworkCallback(cb) }
                    }
                    runCatching { cm.requestNetwork(request, cb, 20_000) }
                        .onFailure { if (cont.isActive) cont.resume(null) }
                }
            }

            if (boundNetwork == null) {
                return@withContext OpenWifiAuditResult(
                    ssid = ssid,
                    bssid = bssid,
                    testedAtMs = now,
                    connectedSuccessfully = false,
                    hasCaptivePortal = false,
                    verdictBadge = "CANCELADO",
                    error = "Conexão temporária não autorizada ou fora de alcance. Aceite o prompt do Android para auditar."
                )
            }

            runChecksOnNetwork(cm, boundNetwork, ssid, bssid, now)
        } catch (e: Exception) {
            OpenWifiAuditResult(
                ssid = ssid,
                bssid = bssid,
                testedAtMs = now,
                connectedSuccessfully = false,
                hasCaptivePortal = false,
                verdictBadge = "ERRO",
                error = "Falha durante auditoria: ${e.message}"
            )
        } finally {
            callbackRef?.let { cb -> runCatching { cm.unregisterNetworkCallback(cb) } }
        }
    }

    private fun findActiveWifiNetwork(cm: ConnectivityManager): Network? {
        val active = cm.activeNetwork
        if (active != null) {
            val caps = cm.getNetworkCapabilities(active)
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) return active
        }
        return cm.allNetworks.firstOrNull { net ->
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    private fun runChecksOnNetwork(
        cm: ConnectivityManager,
        network: Network,
        ssid: String,
        bssid: String,
        testedAtMs: Long
    ): OpenWifiAuditResult {
        // 1. Captive Portal & Saída Internet
        var hasCaptivePortal = false
        var captiveUrl: String? = null
        var hasInternet = false

        runCatching {
            val conn = (network.openConnection(URL("http://connectivitycheck.gstatic.com/generate_204")) as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 4_500
                readTimeout = 4_500
            }
            try {
                val code = conn.responseCode
                when {
                    code == 204 -> hasInternet = true
                    code in 300..399 -> {
                        hasCaptivePortal = true
                        captiveUrl = conn.getHeaderField("Location")
                    }
                    code == 200 -> {
                        val len = conn.contentLength
                        if (len != 0) {
                            hasCaptivePortal = true
                            captiveUrl = conn.url?.toString()
                        } else {
                            hasInternet = true
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }

        // 2. Integridade DNS (compara resolução de one.one.one.one)
        var dnsHijack = false
        var dnsDetails = "Sem resposta DNS"
        runCatching {
            val addrs = network.getAllByName("one.one.one.one")
                .filterIsInstance<Inet4Address>()
                .mapNotNull { it.hostAddress }
            if (addrs.isNotEmpty()) {
                val hasPrivate = addrs.any { isPrivateOrBogusIpv4(it) }
                val matchesKnown = addrs.any { it in KNOWN_ONE_ONE_IPS }
                dnsHijack = !hasCaptivePortal && (hasPrivate || !matchesKnown)
                dnsDetails = "one.one.one.one -> ${addrs.joinToString(", ")}"
            }
        }.onFailure {
            dnsDetails = "Falha DNS: ${it.message ?: "timeout"}"
        }

        // 3. Integridade TLS / Detecção de Interceptação MITM
        var tlsMitm = false
        var tlsDetails = if (hasCaptivePortal) "Bloqueado por Portal Cativo" else "Não verificado"
        if (hasInternet) {
            runCatching {
                val conn = (network.openConnection(URL("https://www.cloudflare.com/cdn-cgi/trace")) as HttpsURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5_000
                    readTimeout = 5_000
                }
                try {
                    conn.connect()
                    val cert = conn.serverCertificates.firstOrNull() as? X509Certificate
                    val issuer = cert?.issuerX500Principal?.name ?: ""
                    val subject = cert?.subjectX500Principal?.name ?: ""
                    val looksTrusted = issuer.contains("Google", ignoreCase = true) ||
                        issuer.contains("DigiCert", ignoreCase = true) ||
                        issuer.contains("Cloudflare", ignoreCase = true) ||
                        issuer.contains("GlobalSign", ignoreCase = true) ||
                        issuer.contains("Let's Encrypt", ignoreCase = true) ||
                        issuer.contains("Sectigo", ignoreCase = true)
                    if (cert != null && !looksTrusted) {
                        tlsMitm = true
                        tlsDetails = "Emissor incomum: ${issuer.take(70)}"
                    } else {
                        tlsDetails = "TLS íntegro (${issuer.substringAfter("O=").substringBefore(",").ifBlank { subject.take(40) }})"
                    }
                } finally {
                    conn.disconnect()
                }
            }.onFailure { err ->
                if (err is SSLHandshakeException) {
                    tlsMitm = true
                    tlsDetails = "Erro de certificado TLS (possível MITM/proxy): ${err.message?.take(70)}"
                } else {
                    tlsDetails = "HTTPS indisponível: ${err.message?.take(60)}"
                }
            }
        }

        // 4. Gateway Exposto & Isolamento de Clientes
        val linkProps = cm.getLinkProperties(network)
        val gatewayIp = linkProps?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
            ?.gateway?.hostAddress

        val gatewayOpenPorts = mutableListOf<Int>()
        if (!gatewayIp.isNullOrBlank()) {
            for (port in listOf(22, 23, 80, 443, 8080)) {
                if (isPortOpenOnNetwork(network, gatewayIp, port, 550)) {
                    gatewayOpenPorts.add(port)
                }
            }
        }

        var clientIsolationWeak = false
        val localIpv4 = linkProps?.linkAddresses
            ?.mapNotNull { it.address as? Inet4Address }
            ?.firstOrNull { !it.isLoopbackAddress }
            ?.hostAddress
        if (!localIpv4.isNullOrBlank()) {
            val parts = localIpv4.split(".")
            if (parts.size == 4) {
                val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
                val myOctet = parts[3].toIntOrNull() ?: -1
                val gwOctet = gatewayIp?.split(".")?.lastOrNull()?.toIntOrNull() ?: 1
                val probeOctets = listOf(2, 3, 10, 20, myOctet - 1, myOctet + 1)
                    .filter { it in 2..253 && it != myOctet && it != gwOctet }
                    .distinct()
                    .take(4)
                for (oct in probeOctets) {
                    val peerIp = "$prefix.$oct"
                    if (isPortOpenOnNetwork(network, peerIp, 80, 280) ||
                        isPortOpenOnNetwork(network, peerIp, 443, 280) ||
                        isPortOpenOnNetwork(network, peerIp, 445, 280)
                    ) {
                        clientIsolationWeak = true
                        break
                    }
                }
            }
        }

        val (riskScore, badge, findings) = evaluateAuditRisk(
            hasCaptivePortal = hasCaptivePortal,
            hasInternet = hasInternet,
            dnsHijack = dnsHijack,
            tlsMitm = tlsMitm,
            gatewayOpenPorts = gatewayOpenPorts,
            clientIsolationWeak = clientIsolationWeak,
            captiveUrl = captiveUrl
        )

        return OpenWifiAuditResult(
            ssid = ssid,
            bssid = bssid,
            testedAtMs = testedAtMs,
            connectedSuccessfully = true,
            hasCaptivePortal = hasCaptivePortal,
            captivePortalUrl = captiveUrl,
            hasInternetAccess = hasInternet,
            dnsHijackSuspected = dnsHijack,
            dnsDetails = dnsDetails,
            tlsMitmSuspected = tlsMitm,
            tlsDetails = tlsDetails,
            gatewayIp = gatewayIp,
            gatewayOpenPorts = gatewayOpenPorts,
            clientIsolationWeak = clientIsolationWeak,
            riskScore = riskScore,
            verdictBadge = badge,
            findings = findings
        )
    }

    private fun isPortOpenOnNetwork(network: Network, ip: String, port: Int, timeoutMs: Int): Boolean {
        return runCatching {
            network.socketFactory.createSocket().use { sock ->
                sock.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    fun isPrivateOrBogusIpv4(ip: String): Boolean {
        return ip.startsWith("10.") ||
            ip.startsWith("192.168.") ||
            ip.startsWith("127.") ||
            ip.startsWith("169.254.") ||
            ip == "0.0.0.0" ||
            Regex("^172\\.(1[6-9]|2[0-9]|3[0-1])\\.").containsMatchIn(ip)
    }

    fun evaluateAuditRisk(
        hasCaptivePortal: Boolean,
        hasInternet: Boolean,
        dnsHijack: Boolean,
        tlsMitm: Boolean,
        gatewayOpenPorts: List<Int>,
        clientIsolationWeak: Boolean,
        captiveUrl: String? = null
    ): Triple<Int, String, List<String>> {
        var score = 25 // Baseline: rede aberta sem criptografia de camada 2
        val findings = mutableListOf("Tráfego Wi-Fi sem criptografia (Open/Clear-text) — use VPN obrigatória.")

        if (tlsMitm) {
            score += 45
            findings.add("CRÍTICO: Possível interceptação TLS/MITM detectada.")
        }
        if (dnsHijack) {
            score += 30
            findings.add("ALTO: Resolução DNS diverge do esperado (suspeita de DNS Hijacking).")
        }
        if (23 in gatewayOpenPorts) {
            score += 20
            findings.add("ALTO: Gateway expõe Telnet (porta 23) em texto claro.")
        }
        if (80 in gatewayOpenPorts || 8080 in gatewayOpenPorts) {
            score += 10
            findings.add("MÉDIO: Painel HTTP do gateway acessível (${gatewayOpenPorts.joinToString(", ")}).")
        }
        if (clientIsolationWeak) {
            score += 15
            findings.add("MÉDIO: Isolamento de clientes (AP Isolation) aparenta estar desativado na sub-rede.")
        }
        if (hasCaptivePortal) {
            findings.add("Portal Cativo detectado${captiveUrl?.let { " ($it)" } ?: ""}.")
        } else if (hasInternet) {
            findings.add("Acesso direto à internet liberado sem autenticação.")
        } else {
            findings.add("Rede sem saída direta à internet no momento do teste.")
        }

        val finalScore = score.coerceIn(0, 100)
        val badge = when {
            tlsMitm -> "MITM / TLS"
            dnsHijack -> "DNS SUSPEITO"
            finalScore >= 70 -> "RISCO CRÍTICO"
            clientIsolationWeak -> "SEM ISOLAMENTO"
            23 in gatewayOpenPorts || 80 in gatewayOpenPorts -> "GATEWAY EXPOSTO"
            hasCaptivePortal -> "PORTAL CATIVO"
            hasInternet -> "ABERTA DIRETA"
            else -> "SEM INTERNET"
        }
        return Triple(finalScore, badge, findings)
    }
}
