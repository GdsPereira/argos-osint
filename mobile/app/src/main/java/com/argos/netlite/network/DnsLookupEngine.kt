package com.argos.netlite.network

import com.argos.netlite.model.DnsLookupResult
import com.argos.netlite.model.DnsRecordEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder

object DnsLookupEngine {

    private val QUERY_TYPES = listOf("A", "AAAA", "MX", "NS", "TXT", "CNAME")

    suspend fun lookup(rawQuery: String): DnsLookupResult = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val clean = rawQuery.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore(":")
            .trim()
            .trimEnd('.')

        if (clean.isBlank()) {
            return@withContext DnsLookupResult(query = "", error = "Informe um domínio ou endereço IPv4.")
        }

        val isIp = SubnetAndMacUtils.ipToLong(clean) != null
        val recordsMap = linkedMapOf<String, List<DnsRecordEntry>>()
        var resolverUsed = "Cloudflare DoH"

        if (isIp) {
            val octets = clean.split(".").reversed().joinToString(".")
            val ptrDomain = "$octets.in-addr.arpa"
            val (ptrRecords, usedResolver) = queryDoHWithFallback(ptrDomain, "PTR")
            resolverUsed = usedResolver
            if (ptrRecords.isNotEmpty()) {
                recordsMap["PTR"] = ptrRecords
            } else {
                // Fallback Java reverse DNS
                val hostName = runCatching { InetAddress.getByName(clean).canonicalHostName }.getOrNull()
                if (!hostName.isNullOrBlank() && hostName != clean) {
                    recordsMap["PTR"] = listOf(DnsRecordEntry("PTR", ptrDomain, hostName, null))
                    resolverUsed = "Sistema Local"
                }
            }
            return@withContext DnsLookupResult(
                query = clean,
                isReverseLookup = true,
                recordsByType = recordsMap,
                resolverUsed = resolverUsed,
                elapsedMs = System.currentTimeMillis() - t0,
                error = if (recordsMap.isEmpty()) "Nenhum registro PTR encontrado para $clean." else null
            )
        }

        val results = coroutineScope {
            val mainQueries = QUERY_TYPES.map { qType ->
                async { qType to queryDoHWithFallback(clean, qType) }
            }
            val dmarcQuery = async { "DMARC" to queryDoHWithFallback("_dmarc.$clean", "TXT") }
            val all = mainQueries.awaitAll() + dmarcQuery.await()
            all
        }

        var spfRecord: String? = null
        var dmarcRecord: String? = null

        for ((label, pair) in results) {
            val (entries, used) = pair
            if (used.isNotBlank()) resolverUsed = used
            if (label == "DMARC") {
                val dmarcEntry = entries.firstOrNull { it.value.contains("v=DMARC1", ignoreCase = true) }
                if (dmarcEntry != null) {
                    dmarcRecord = dmarcEntry.value
                    recordsMap["DMARC"] = listOf(dmarcEntry)
                }
            } else if (entries.isNotEmpty()) {
                recordsMap[label] = entries
                if (label == "TXT") {
                    spfRecord = entries.firstOrNull { it.value.contains("v=spf1", ignoreCase = true) }?.value
                }
            }
        }

        // Fallback offline/local caso DoH esteja inacessível ou domínio seja .local
        if (recordsMap.isEmpty()) {
            val localAddrs = runCatching { InetAddress.getAllByName(clean).toList() }.getOrDefault(emptyList())
            if (localAddrs.isNotEmpty()) {
                val aList = localAddrs.mapNotNull { it.hostAddress }.map { ip ->
                    val type = if (':' in ip) "AAAA" else "A"
                    DnsRecordEntry(type, clean, ip, null)
                }
                recordsMap.putAll(aList.groupBy { it.type })
                resolverUsed = "Resolvedor do Sistema"
            }
        }

        DnsLookupResult(
            query = clean,
            isReverseLookup = false,
            recordsByType = recordsMap,
            spfRecord = spfRecord,
            dmarcRecord = dmarcRecord,
            resolverUsed = resolverUsed,
            elapsedMs = System.currentTimeMillis() - t0,
            error = if (recordsMap.isEmpty()) "Nenhum registro DNS encontrado para '$clean'." else null
        )
    }

    private fun queryDoHWithFallback(domain: String, type: String): Pair<List<DnsRecordEntry>, String> {
        val cf = runCatching {
            queryDoHEndpoint(
                baseUrl = "https://cloudflare-dns.com/dns-query",
                domain = domain,
                type = type
            )
        }.getOrNull()
        if (cf != null) return cf to "Cloudflare DoH"

        val google = runCatching {
            queryDoHEndpoint(
                baseUrl = "https://dns.google/resolve",
                domain = domain,
                type = type
            )
        }.getOrNull()
        if (google != null) return google to "Google DoH"

        return emptyList<DnsRecordEntry>() to ""
    }

    private fun queryDoHEndpoint(baseUrl: String, domain: String, type: String): List<DnsRecordEntry> {
        val encodedName = URLEncoder.encode(domain, "UTF-8")
        val url = URL("$baseUrl?name=$encodedName&type=$type")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4000
            readTimeout = 4000
            setRequestProperty("Accept", "application/dns-json")
            setRequestProperty("User-Agent", "Argos/2.0")
        }

        return try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("DoH HTTP ${conn.responseCode}")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val answerArr = json.optJSONArray("Answer") ?: return emptyList()
            val out = mutableListOf<DnsRecordEntry>()
            for (i in 0 until answerArr.length()) {
                val obj = answerArr.optJSONObject(i) ?: continue
                val data = obj.optString("data").trim().removeSurrounding("\"")
                val name = obj.optString("name").trim().trimEnd('.')
                val ttl = if (obj.has("TTL")) obj.optInt("TTL") else null
                if (data.isNotBlank()) {
                    out.add(DnsRecordEntry(type = type, name = name, value = data, ttl = ttl))
                }
            }
            out
        } finally {
            conn.disconnect()
        }
    }
}
