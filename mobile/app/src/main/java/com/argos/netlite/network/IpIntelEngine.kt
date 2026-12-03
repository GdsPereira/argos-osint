package com.argos.netlite.network

import com.argos.netlite.model.IpIntelResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL

object IpIntelEngine {

    internal data class ShodanInternetDbData(
        val ports: List<Int> = emptyList(),
        val cves: List<String> = emptyList(),
        val hostnames: List<String> = emptyList(),
        val tags: List<String> = emptyList(),
        val cpes: List<String> = emptyList()
    )

    internal fun parseShodanInternetDbJson(jsonStr: String): ShodanInternetDbData {
        val obj = JSONObject(jsonStr)
        fun readIntArray(key: String): List<Int> {
            val arr = obj.optJSONArray(key) ?: JSONArray()
            return (0 until arr.length()).map { arr.optInt(it) }.sorted()
        }
        fun readStringArray(key: String): List<String> {
            val arr = obj.optJSONArray(key) ?: JSONArray()
            return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }
        return ShodanInternetDbData(
            ports = readIntArray("ports"),
            cves = readStringArray("vulns"),
            hostnames = readStringArray("hostnames"),
            tags = readStringArray("tags"),
            cpes = readStringArray("cpes")
        )
    }

    suspend fun investigate(rawTarget: String): IpIntelResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val clean = rawTarget.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore(":")
            .trim()

        if (clean.isBlank()) {
            return@withContext IpIntelResult(query = "", error = "Informe um IP público ou domínio para análise OSINT.")
        }

        val resolvedIp = if (SubnetAndMacUtils.ipToLong(clean) != null) {
            clean
        } else {
            runCatching {
                InetAddress.getAllByName(clean)
                    .firstOrNull { it is Inet4Address }?.hostAddress
                    ?: InetAddress.getByName(clean).hostAddress
            }.getOrNull()
        }

        if (resolvedIp.isNullOrBlank()) {
            return@withContext IpIntelResult(
                query = clean,
                elapsedMs = System.currentTimeMillis() - t0,
                error = "Não foi possível resolver o alvo '$clean'."
            )
        }

        if (SubnetAndMacUtils.isPrivateIp(resolvedIp)) {
            return@withContext IpIntelResult(
                query = clean,
                resolvedIp = resolvedIp,
                elapsedMs = System.currentTimeMillis() - t0,
                error = "O endereço $resolvedIp é privado (RFC1918). Use o Port Scanner na aba Ferramentas para IPs locais."
            )
        }

        coroutineScope {
            val shodanDef = async {
                runCatching {
                    val body = getJson("https://internetdb.shodan.io/$resolvedIp")
                    parseShodanInternetDbJson(body)
                }.getOrNull()
            }

            val geoDef = async {
                runCatching {
                    val body = getJson("https://ipwho.is/$resolvedIp")
                    JSONObject(body)
                }.getOrNull()
            }

            val rdapDef = async {
                runCatching {
                    val body = getJson("https://rdap.org/ip/$resolvedIp")
                    JSONObject(body)
                }.getOrNull()
            }

            val shodan = shodanDef.await()
            val geo = geoDef.await()
            val rdap = rdapDef.await()

            val conn = geo?.optJSONObject("connection")
            val tz = geo?.optJSONObject("timezone")
            val asnNum = conn?.optInt("asn", 0)?.takeIf { it > 0 }
            val startAddr = rdap?.optString("startAddress")?.takeIf { it.isNotBlank() }
            val endAddr = rdap?.optString("endAddress")?.takeIf { it.isNotBlank() }
            val rdapRange = if (startAddr != null && endAddr != null) "$startAddr - $endAddr" else null

            IpIntelResult(
                query = clean,
                resolvedIp = resolvedIp,
                country = geo?.optString("country")?.takeIf { it.isNotBlank() },
                city = geo?.optString("city")?.takeIf { it.isNotBlank() },
                isp = conn?.optString("isp")?.takeIf { it.isNotBlank() },
                org = conn?.optString("org")?.takeIf { it.isNotBlank() },
                asn = asnNum?.let { "AS$it" },
                timezone = tz?.optString("id")?.takeIf { it.isNotBlank() },
                shodanPorts = shodan?.ports ?: emptyList(),
                shodanCves = shodan?.cves ?: emptyList(),
                shodanHostnames = shodan?.hostnames ?: emptyList(),
                shodanTags = shodan?.tags ?: emptyList(),
                shodanCpes = shodan?.cpes ?: emptyList(),
                rdapName = rdap?.optString("name")?.takeIf { it.isNotBlank() },
                rdapRange = rdapRange,
                rdapCountry = rdap?.optString("country")?.takeIf { it.isNotBlank() },
                elapsedMs = System.currentTimeMillis() - t0,
                error = if (shodan == null && geo == null && rdap == null) {
                    "Fontes OSINT externas indisponíveis no momento."
                } else {
                    null
                }
            )
        }
    }

    private fun getJson(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Argos/2.0")
        }
        return try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
