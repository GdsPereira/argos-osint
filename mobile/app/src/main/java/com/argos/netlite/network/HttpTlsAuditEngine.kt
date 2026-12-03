package com.argos.netlite.network

import com.argos.netlite.model.HttpTlsAuditResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

object HttpTlsAuditEngine {

    val OWASP_HEADERS: List<String> = listOf(
        "strict-transport-security",
        "content-security-policy",
        "x-frame-options",
        "x-content-type-options",
        "referrer-policy",
        "permissions-policy"
    )

    fun evaluateSecurityHeaders(headersLower: Map<String, String>): Triple<Int, String, List<String>> {
        val presentCount = OWASP_HEADERS.count { !headersLower[it].isNullOrBlank() }
        val score = ((presentCount.toDouble() / OWASP_HEADERS.size) * 100.0).toInt()
        val grade = when {
            score >= 85 -> "A"
            score >= 65 -> "B"
            score >= 45 -> "C"
            score >= 25 -> "D"
            else -> "F"
        }
        val missing = OWASP_HEADERS.filter { headersLower[it].isNullOrBlank() }
        return Triple(score, grade, missing)
    }

    suspend fun audit(rawTarget: String): HttpTlsAuditResult = withContext(Dispatchers.IO) {
        val trimmed = rawTarget.trim()
        if (trimmed.isBlank()) {
            return@withContext HttpTlsAuditResult(requestedTarget = "", error = "Informe uma URL, domínio ou IP.")
        }

        val normalizedUrl = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val parsed = runCatching { URL(normalizedUrl) }.getOrNull()
            ?: return@withContext HttpTlsAuditResult(requestedTarget = trimmed, error = "URL inválida: $trimmed")

        val t0 = System.currentTimeMillis()
        var currentUrl = parsed
        var conn: HttpURLConnection? = null
        var statusCode: Int? = null
        var finalUrl: String = normalizedUrl
        val headersLower = linkedMapOf<String, String>()
        var htmlPreview = ""
        var httpError: String? = null

        try {
            var redirects = 0
            while (redirects < 5) {
                conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = 6000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Argos/2.0")
                }
                val code = conn.responseCode
                statusCode = code
                finalUrl = currentUrl.toString()

                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) break
                    currentUrl = URL(currentUrl, location)
                    redirects++
                    continue
                }

                conn.headerFields.forEach { (key, values) ->
                    if (!key.isNullOrBlank() && !values.isNullOrEmpty()) {
                        headersLower[key.lowercase(Locale.ROOT)] = values.joinToString(", ")
                    }
                }

                val stream = runCatching { conn.inputStream }.getOrNull() ?: conn.errorStream
                if (stream != null) {
                    htmlPreview = stream.bufferedReader().use { reader ->
                        val chars = CharArray(32768)
                        val read = reader.read(chars)
                        if (read > 0) String(chars, 0, read) else ""
                    }
                }
                break
            }
        } catch (exc: Exception) {
            httpError = exc.message ?: "Falha na conexão HTTP"
        } finally {
            conn?.disconnect()
        }

        val elapsed = System.currentTimeMillis() - t0
        val (score, grade, missing) = evaluateSecurityHeaders(headersLower)
        val secHeaderValues = OWASP_HEADERS.associateWith { headersLower[it] }
        val serverHdr = headersLower["server"]
        val poweredByHdr = headersLower["x-powered-by"]
        val title = extractHtmlTitle(htmlPreview)
        val techs = detectTechnologies(headersLower, htmlPreview)

        // Auditoria direta TLS/X.509 se destino usar HTTPS ou porta 443
        val finalParsed = runCatching { URL(finalUrl) }.getOrNull() ?: parsed
        val tlsHost = finalParsed.host
        val tlsPort = if (finalParsed.port > 0) finalParsed.port else 443
        val shouldInspectTls = finalParsed.protocol.equals("https", ignoreCase = true) ||
            normalizedUrl.startsWith("https://", ignoreCase = true)

        val tlsInfo = if (shouldInspectTls && tlsHost.isNotBlank()) {
            inspectTlsCertificate(tlsHost, tlsPort)
        } else {
            null
        }

        if (statusCode == null && tlsInfo == null) {
            return@withContext HttpTlsAuditResult(
                requestedTarget = trimmed,
                error = httpError ?: "Sem resposta HTTP ou TLS do alvo."
            )
        }

        HttpTlsAuditResult(
            requestedTarget = trimmed,
            finalUrl = finalUrl,
            statusCode = statusCode,
            responseTimeMs = elapsed,
            pageTitle = title,
            serverHeader = serverHdr,
            poweredByHeader = poweredByHdr,
            securityScore = score,
            securityGrade = grade,
            securityHeaders = secHeaderValues,
            missingHeaders = missing,
            technologies = techs,
            tlsAvailable = tlsInfo != null,
            tlsProtocol = tlsInfo?.protocol,
            tlsCipherSuite = tlsInfo?.cipherSuite,
            certSubject = tlsInfo?.subject,
            certIssuer = tlsInfo?.issuer,
            certValidFrom = tlsInfo?.validFrom,
            certValidUntil = tlsInfo?.validUntil,
            certDaysRemaining = tlsInfo?.daysRemaining,
            certSans = tlsInfo?.sans ?: emptyList(),
            error = httpError
        )
    }

    private fun extractHtmlTitle(html: String): String? {
        if (html.isBlank()) return null
        val match = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html) ?: return null
        return match.groupValues[1]
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(100)
            .ifBlank { null }
    }

    private fun detectTechnologies(headers: Map<String, String>, html: String): List<String> {
        val techs = linkedSetOf<String>()
        val server = headers["server"] ?: ""
        val powered = headers["x-powered-by"] ?: ""
        val lowerHtml = html.lowercase(Locale.ROOT)

        if (server.isNotBlank()) techs.add("Server: $server")
        if (powered.isNotBlank()) techs.add("Powered-By: $powered")
        if ("cf-ray" in headers || server.contains("cloudflare", ignoreCase = true)) techs.add("Cloudflare CDN/WAF")
        if ("x-vercel-id" in headers) techs.add("Vercel")
        if ("x-nf-request-id" in headers) techs.add("Netlify")
        if ("x-amz-cf-id" in headers) techs.add("AWS CloudFront")
        if ("wp-content" in lowerHtml || "wp-includes" in lowerHtml) techs.add("WordPress")
        if ("__next_data__" in lowerHtml || "/_next/static" in lowerHtml) techs.add("Next.js")
        if ("ng-version" in lowerHtml) techs.add("Angular")
        if ("data-reactroot" in lowerHtml || "react-dom" in lowerHtml) techs.add("React")
        if ("mikrotik" in lowerHtml || "routeros" in lowerHtml) techs.add("MikroTik WebFig")
        if ("luci" in lowerHtml && "openwrt" in lowerHtml) techs.add("OpenWrt LuCI")
        return techs.toList()
    }

    private data class TlsCertDetails(
        val protocol: String,
        val cipherSuite: String,
        val subject: String,
        val issuer: String,
        val validFrom: String,
        val validUntil: String,
        val daysRemaining: Long,
        val sans: List<String>
    )

    private fun inspectTlsCertificate(host: String, port: Int): TlsCertDetails? {
        return runCatching {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val socket = (factory.createSocket() as SSLSocket)
            socket.use { ssl ->
                ssl.connect(InetSocketAddress(host, port), 5500)
                ssl.soTimeout = 5500
                ssl.startHandshake()
                val session = ssl.session
                val cert = session.peerCertificates.firstOrNull() as? X509Certificate ?: return null
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val daysLeft = TimeUnit.MILLISECONDS.toDays(cert.notAfter.time - System.currentTimeMillis())
                val sans = runCatching {
                    cert.subjectAlternativeNames
                        ?.mapNotNull { entry -> entry.getOrNull(1)?.toString() }
                        ?.distinct()
                        ?.take(16)
                        ?: emptyList()
                }.getOrDefault(emptyList())

                TlsCertDetails(
                    protocol = session.protocol,
                    cipherSuite = session.cipherSuite,
                    subject = cert.subjectX500Principal.name,
                    issuer = cert.issuerX500Principal.name,
                    validFrom = sdf.format(cert.notBefore),
                    validUntil = sdf.format(cert.notAfter),
                    daysRemaining = daysLeft,
                    sans = sans
                )
            }
        }.getOrNull()
    }
}
