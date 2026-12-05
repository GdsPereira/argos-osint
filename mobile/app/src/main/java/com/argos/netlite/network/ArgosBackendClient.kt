package com.argos.netlite.network

import com.argos.netlite.model.AiChatMessage
import com.argos.netlite.model.ArgosBackendStatus
import com.argos.netlite.model.ConsolidatedAiReport
import com.argos.netlite.model.DiscoveredHost
import com.argos.netlite.model.ForensicsArtifactState
import com.argos.netlite.model.GeoWifiPoint
import com.argos.netlite.model.GraphEdge
import com.argos.netlite.model.GraphNode
import com.argos.netlite.model.InstagramHighlightItem
import com.argos.netlite.model.InstagramMediaSlide
import com.argos.netlite.model.InstagramReportSummary
import com.argos.netlite.model.InstagramScanState
import com.argos.netlite.model.InstagramStoryItem
import com.argos.netlite.model.InstagramTopPost
import com.argos.netlite.model.MobileCaseDetail
import com.argos.netlite.model.MobileCaseGraph
import com.argos.netlite.model.MobileCaseItem
import com.argos.netlite.model.MultiSearchAiAudit
import com.argos.netlite.model.MultiSearchItem
import com.argos.netlite.model.MultiSearchRunItem
import com.argos.netlite.model.MultiSearchSummary
import com.argos.netlite.model.OmniHunterState
import com.argos.netlite.model.QuickOsintResult
import com.argos.netlite.model.QuickOsintTool
import com.argos.netlite.model.ScanSettings
import com.argos.netlite.model.ServerApiKeyStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Collections
import java.util.Locale
import java.util.UUID

object ArgosBackendClient {

    private fun applySecurityHeaders(conn: HttpURLConnection, settings: ScanSettings) {
        conn.setRequestProperty("User-Agent", "Argos-Android/2.1.0")
        conn.setRequestProperty("Accept", "application/json")
        if (settings.apiToken.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer ${settings.apiToken.trim()}")
            conn.setRequestProperty("X-API-Key", settings.apiToken.trim())
        }
        if (settings.cfAccessClientId.isNotBlank() && settings.cfAccessClientSecret.isNotBlank()) {
            conn.setRequestProperty("CF-Access-Client-Id", settings.cfAccessClientId.trim())
            conn.setRequestProperty("CF-Access-Client-Secret", settings.cfAccessClientSecret.trim())
        }
    }

    private fun normalizeBaseUrl(raw: String): String {
        val clean = raw.trim().trimEnd('/')
        return if (clean.startsWith("http://") || clean.startsWith("https://")) clean else "https://$clean"
    }

    suspend fun testConnection(settings: ScanSettings): ArgosBackendStatus = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(settings.serverUrl)
        if (baseUrl.isBlank()) {
            return@withContext ArgosBackendStatus(error = "Informe a URL do Servidor Argos.")
        }
        runCatching {
            val url = URL("$baseUrl/api/config")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = false
                applySecurityHeaders(this, settings)
            }
            try {
                val code = conn.responseCode
                if (code in 301..308) {
                    val loc = conn.getHeaderField("Location") ?: ""
                    if (loc.contains("cloudflareaccess.com")) {
                        return@withContext ArgosBackendStatus(
                            isConnected = false,
                            error = "Bloqueado pelo Cloudflare Access (302). Verifique CF-Access-Client-Id e CF-Access-Client-Secret."
                        )
                    }
                }
                if (code == 401 || code == 403) {
                    return@withContext ArgosBackendStatus(
                        isConnected = false,
                        error = "Acesso negado (HTTP $code). Verifique o ARGOS_API_TOKEN e o Service Token da Cloudflare."
                    )
                }
                if (code !in 200..299) {
                    return@withContext ArgosBackendStatus(
                        isConnected = false,
                        error = "Servidor retornou HTTP $code."
                    )
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val dbObj = json.optJSONObject("database") ?: JSONObject()
                val aiObj = json.optJSONObject("ai_config") ?: JSONObject()
                ArgosBackendStatus(
                    isChecking = false,
                    isConnected = true,
                    dbEngine = dbObj.optString("dialect", dbObj.optString("engine", "PostgreSQL")).uppercase(),
                    dbConnected = dbObj.optBoolean("connected", true),
                    aiProvider = aiObj.optString("provider", aiObj.optString("active_provider", "Gemini")).uppercase(),
                    aiModel = aiObj.optString("model", aiObj.optString("active_model", "Default")),
                    authEnabled = json.optBoolean("auth_enabled", settings.apiToken.isNotBlank()),
                    version = json.optString("version", "2.1.0"),
                    message = "Conectado com sucesso via Cloudflare Zero Trust + API Token"
                )
            } finally {
                conn.disconnect()
            }
        }.getOrElse { e ->
            ArgosBackendStatus(
                isConnected = false,
                error = "Falha de conexão: ${e.message ?: "Verifique sua internet ou URL"}"
            )
        }
    }

    suspend fun runOmniSearchWithPolling(
        settings: ScanSettings,
        query: String,
        onStatusUpdate: (OmniHunterState) -> Unit
    ): OmniHunterState = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(settings.serverUrl)
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return@withContext OmniHunterState(error = "Informe um alvo (E-mail, IP, Domínio, CPF, CNPJ, @username, CVE, Hash...)")
        }

        onStatusUpdate(
            OmniHunterState(
                isRunning = true,
                query = cleanQuery,
                statusLabel = "Enviando para Omni-Hunter..."
            )
        )

        runCatching {
            val startUrl = URL("$baseUrl/api/osint/omni-search/async")
            val payload = JSONObject().apply {
                put("query", cleanQuery)
                put("auto_save", true)
            }.toString()

            val conn = (startUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 15_000
                doOutput = true
                instanceFollowRedirects = false
                applySecurityHeaders(this, settings)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            val jobId: String
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val errText = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull() ?: "HTTP $code"
                    return@withContext OmniHunterState(query = cleanQuery, error = "Falha ao iniciar Omni-Hunter ($code): $errText")
                }
                val resp = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                jobId = resp.optString("job_id")
            } finally {
                conn.disconnect()
            }

            if (jobId.isBlank()) {
                return@withContext OmniHunterState(query = cleanQuery, error = "Job ID não retornado pelo servidor.")
            }

            // Poll job status
            repeat(45) { attempt ->
                delay(1600L)
                val pollUrl = URL("$baseUrl/api/jobs/$jobId")
                val pollConn = (pollUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    instanceFollowRedirects = false
                    applySecurityHeaders(this, settings)
                }
                try {
                    if (pollConn.responseCode in 200..299) {
                        val jobObj = JSONObject(pollConn.inputStream.bufferedReader().use { it.readText() })
                        val status = jobObj.optString("status", "running")
                        val progressMsg = jobObj.optString("progress", "Executando Transforms OSINT (${attempt + 1}s)...")
                        onStatusUpdate(
                            OmniHunterState(
                                isRunning = true,
                                query = cleanQuery,
                                jobId = jobId,
                                statusLabel = progressMsg
                            )
                        )
                        if (status.equals("completed", ignoreCase = true) || status.equals("done", ignoreCase = true)) {
                            val resultData = jobObj.optJSONObject("result_data") ?: jobObj.optJSONObject("result") ?: JSONObject()
                            return@withContext parseOmniDossier(cleanQuery, jobId, resultData)
                        } else if (status.equals("failed", ignoreCase = true) || status.equals("error", ignoreCase = true)) {
                            val err = jobObj.optString("error", "Falha na investigação OSINT.")
                            return@withContext OmniHunterState(query = cleanQuery, jobId = jobId, error = err)
                        }
                    }
                } finally {
                    pollConn.disconnect()
                }
            }
            OmniHunterState(query = cleanQuery, jobId = jobId, error = "Timeout aguardando conclusão do Job $jobId.")
        }.getOrElse { e ->
            OmniHunterState(query = cleanQuery, error = "Erro Omni-Hunter: ${e.message}")
        }
    }

    private fun parseOmniDossier(query: String, jobId: String, dossier: JSONObject): OmniHunterState {
        val entityType = dossier.optString("entity_type", dossier.optJSONObject("classification")?.optString("entity_type") ?: "entidade")
        val caseId = dossier.optString("case_id").ifBlank { null }
        val sha256 = dossier.optString("sha256_hash").ifBlank { null }
        val graph = dossier.optJSONObject("graph") ?: dossier.optJSONObject("entity_graph") ?: JSONObject()
        val nodesCount = graph.optJSONArray("nodes")?.length() ?: 0
        val edgesCount = graph.optJSONArray("edges")?.length() ?: graph.optJSONArray("links")?.length() ?: 0

        val lines = mutableListOf<String>()
        lines.add("Tipo Classificado: ${entityType.uppercase()}")
        if (nodesCount > 0) lines.add("Grafo Maltego: $nodesCount nós e $edgesCount vínculos mapeados")

        dossier.optJSONObject("summary")?.let { sum ->
            val keys = sum.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = sum.opt(k)
                if (v != null && v.toString().isNotBlank() && v.toString() != "null") {
                    lines.add("$k: ${v.toString().take(140)}")
                }
            }
        }

        dossier.optJSONArray("findings")?.let { arr ->
            for (i in 0 until arr.length().coerceAtMost(8)) {
                val item = arr.opt(i)
                when (item) {
                    is JSONObject -> {
                        val title = item.optString("title", item.optString("label", item.optString("source", "Achado")))
                        val detail = item.optString("detail", item.optString("value", item.optString("url", "")))
                        lines.add("• $title: ${detail.take(120)}")
                    }
                    is String -> lines.add("• $item")
                }
            }
        }

        // Extract top-level informative fields if findings/summary were sparse
        if (lines.size <= 2) {
            val keys = dossier.keys()
            while (keys.hasNext() && lines.size < 10) {
                val k = keys.next()
                if (k in setOf("graph", "entity_graph", "raw", "case_id", "sha256_hash")) continue
                val v = dossier.opt(k)
                when (v) {
                    is JSONObject -> {
                        val subSummary = v.keys().asSequence().take(4).mapNotNull { sk ->
                            val sv = v.opt(sk)
                            if (sv is String || sv is Number || sv is Boolean) "$sk=$sv" else null
                        }.joinToString(", ")
                        if (subSummary.isNotBlank()) lines.add("[$k] $subSummary")
                    }
                    is JSONArray -> if (v.length() > 0) lines.add("[$k] ${v.length()} registros encontrados")
                    is String, is Number, is Boolean -> if (v.toString().isNotBlank()) lines.add("$k: $v")
                }
            }
        }

        return OmniHunterState(
            isRunning = false,
            query = query,
            entityType = entityType,
            jobId = jobId,
            statusLabel = "Investigação concluída",
            caseId = caseId,
            sha256Hash = sha256,
            summaryLines = lines,
            graphNodesCount = nodesCount,
            graphEdgesCount = edgesCount,
            rawDossierJson = dossier.toString()
        )
    }

    suspend fun requestAiAssessment(
        settings: ScanSettings,
        rawDossierJson: String
    ): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(settings.serverUrl)
        runCatching {
            val url = URL("$baseUrl/api/osint/ai-assessment")
            val payload = JSONObject().apply {
                put("dossier", JSONObject(rawDossierJson))
            }.toString()
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 45_000
                doOutput = true
                instanceFollowRedirects = false
                applySecurityHeaders(this, settings)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) {
                    val err = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull() ?: "HTTP ${conn.responseCode}"
                    return@withContext "Falha na Avaliação IA: $err" to "UNKNOWN"
                }
                val res = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val risk = res.optString("risk_level", res.optString("opsec_risk", "ANALISADO"))
                val summary = res.optString(
                    "executive_summary",
                    res.optString("briefing", res.optString("summary", res.toString(2)))
                )
                summary to risk
            } finally {
                conn.disconnect()
            }
        }.getOrElse { e ->
            "Erro ao consultar motor de IA: ${e.message}" to "ERROR"
        }
    }

    suspend fun uploadFileForForensics(
        settings: ScanSettings,
        filename: String,
        fileBytes: ByteArray
    ): ForensicsArtifactState = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(settings.serverUrl)
        val boundary = "----ArgosForensicsBoundary${UUID.randomUUID().toString().replace("-", "")}"

        runCatching {
            val url = URL("$baseUrl/api/osint/forensics/file")
            val bodyBytes = ByteArrayOutputStream().use { bos ->
                DataOutputStream(bos).use { dos ->
                    // Field: check_hash_intel
                    dos.writeBytes("--$boundary\r\n")
                    dos.writeBytes("Content-Disposition: form-data; name=\"check_hash_intel\"\r\n\r\n")
                    dos.writeBytes("true\r\n")
                    // Field: auto_save
                    dos.writeBytes("--$boundary\r\n")
                    dos.writeBytes("Content-Disposition: form-data; name=\"auto_save\"\r\n\r\n")
                    dos.writeBytes("true\r\n")
                    // File payload
                    dos.writeBytes("--$boundary\r\n")
                    dos.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n")
                    dos.writeBytes("Content-Type: application/octet-stream\r\n\r\n")
                    dos.write(fileBytes)
                    dos.writeBytes("\r\n--$boundary--\r\n")
                    dos.flush()
                }
                bos.toByteArray()
            }

            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 35_000
                doOutput = true
                instanceFollowRedirects = false
                applySecurityHeaders(this, settings)
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setFixedLengthStreamingMode(bodyBytes.size)
            }
            try {
                conn.outputStream.use { it.write(bodyBytes) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull() ?: "HTTP $code"
                    return@withContext ForensicsArtifactState(filename = filename, error = "Falha na análise forense ($code): $err")
                }
                val res = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val hashes = res.optJSONObject("hashes") ?: JSONObject()
                val sha256 = hashes.optString("sha256", res.optString("sha256", ""))
                val category = res.optString("category", res.optString("file_type", "artifact"))
                val riskScore = res.optInt("risk_score", 0)
                val caseId = res.optString("case_id").ifBlank { null }

                val findingsList = mutableListOf<String>()
                res.optJSONArray("risk_factors")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        findingsList.add(arr.optString(i))
                    }
                }
                res.optJSONObject("threat_intel")?.let { ti ->
                    val status = ti.optString("verdict", ti.optString("status", ""))
                    if (status.isNotBlank()) findingsList.add("Threat Intel (MalwareBazaar/ThreatFox/NSRL): $status")
                }

                var exifSummary: String? = null
                res.optJSONObject("image_forensics")?.let { img ->
                    val camera = img.optString("camera_model", "")
                    val gps = img.optJSONObject("gps")
                    exifSummary = buildString {
                        if (camera.isNotBlank()) append("Câmera: $camera ")
                        if (gps != null && gps.has("latitude")) {
                            append("• GPS: ${gps.optDouble("latitude")}, ${gps.optDouble("longitude")}")
                        }
                    }.ifBlank { null }
                }

                val iocsList = mutableListOf<String>()
                res.optJSONObject("extracted_iocs")?.let { iocs ->
                    val keys = iocs.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val arr = iocs.optJSONArray(k)
                        if (arr != null && arr.length() > 0) {
                            val sample = (0 until arr.length().coerceAtMost(3)).map { arr.optString(it) }.joinToString(", ")
                            iocsList.add("$k (${arr.length()}): $sample")
                        }
                    }
                }

                ForensicsArtifactState(
                    isRunning = false,
                    filename = filename,
                    fileCategory = category,
                    sha256 = sha256,
                    riskScore = riskScore,
                    findings = findingsList,
                    exifGpsSummary = exifSummary,
                    iocsSummary = iocsList,
                    caseId = caseId
                )
            } finally {
                conn.disconnect()
            }
        }.getOrElse { e ->
            ForensicsArtifactState(filename = filename, error = "Erro no upload forense: ${e.message}")
        }
    }

    suspend fun saveLanScanOrHostCase(
        settings: ScanSettings,
        title: String,
        ssid: String,
        subnetCidr: String,
        hosts: List<DiscoveredHost>,
        notes: String = "Sincronizado via Argos Android App"
    ): Result<String> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(settings.serverUrl)
        runCatching {
            val nodes = JSONArray()
            val edges = JSONArray()
            val rootId = "network:$ssid"
            nodes.put(
                JSONObject().apply {
                    put("id", rootId)
                    put("label", "$ssid ($subnetCidr)")
                    put("type", "network")
                    put("category", "infrastructure")
                }
            )
            hosts.forEach { h ->
                val hostId = "ip:${h.ip}"
                nodes.put(
                    JSONObject().apply {
                        put("id", hostId)
                        put("label", "${h.displayName} (${h.ip})")
                        put("type", "ip")
                        put("ip", h.ip)
                        put("mac", h.mac ?: "")
                        put("vendor", h.vendor ?: "")
                        put("open_ports", JSONArray(h.openPorts))
                        put("risk_level", h.riskLevel.name)
                    }
                )
                edges.put(
                    JSONObject().apply {
                        put("source", rootId)
                        put("target", hostId)
                        put("label", if (h.isGateway) "GATEWAY" else h.deviceType.label)
                    }
                )
            }

            val caseData = JSONObject().apply {
                put("query", title)
                put("entity_type", "lan_scan")
                put("ssid", ssid)
                put("subnet_cidr", subnetCidr)
                put("host_count", hosts.size)
                put("graph", JSONObject().apply {
                    put("nodes", nodes)
                    put("edges", edges)
                })
            }

            val payload = JSONObject().apply {
                put("title", title)
                put("case_data", caseData)
                put("pivots_trail", JSONArray().put(ssid).put(subnetCidr))
                put("analyst_notes", notes)
            }.toString()

            val url = URL("$baseUrl/api/osint/cases")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 15_000
                doOutput = true
                instanceFollowRedirects = false
                applySecurityHeaders(this, settings)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull() ?: "HTTP $code"
                    throw IllegalStateException("Falha HTTP $code: $err")
                }
                val res = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val caseId = res.optString("id", "salvo")
                "Caso salvo no PostgreSQL do Argos (ID: ${caseId.take(8)})"
            } finally {
                conn.disconnect()
            }
        }
    }

    // ==========================================
    // BFF /api/mobile/* — Thin-Client Offload
    // ==========================================

    private fun executeTextRequest(
        settings: ScanSettings,
        method: String,
        path: String,
        jsonBody: String? = null,
        readTimeoutMs: Int = 25_000
    ): String {
        val baseUrl = normalizeBaseUrl(settings.serverUrl)
        if (baseUrl.isBlank()) throw IllegalStateException("URL do servidor Argos não configurada.")
        val url = URL("$baseUrl$path")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = readTimeoutMs
            instanceFollowRedirects = false
            applySecurityHeaders(this, settings)
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (jsonBody != null) {
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: ""
                throw IllegalStateException("Bloqueado pelo Cloudflare Access ($code -> $loc). Verifique Service Token.")
            }
            if (code !in 200..299) {
                val err = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull() ?: "HTTP $code"
                throw IllegalStateException("HTTP $code: $err")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }

    private fun parseConsolidatedAiReport(obj: JSONObject?): ConsolidatedAiReport? {
        if (obj == null || !obj.has("executive_summary")) return null
        return ConsolidatedAiReport(
            riskLevel = obj.optString("risk_level", "MEDIUM").uppercase(),
            riskScore = obj.optInt("risk_score", 0),
            executiveSummary = obj.optString("executive_summary", ""),
            keyFindings = jsonStringList(obj.optJSONArray("key_findings")),
            iocs = jsonStringList(obj.optJSONArray("iocs")),
            recommendedPivots = jsonStringList(obj.optJSONArray("recommended_pivots")),
            confidence = obj.optString("confidence", "MEDIUM"),
            generatedAt = obj.optString("generated_at").ifBlank { null }
        )
    }

    private fun parseCaseDetail(obj: JSONObject): MobileCaseDetail {
        return MobileCaseDetail(
            id = obj.optString("id"),
            title = obj.optString("title", "Caso OSINT"),
            entityType = obj.optString("entity_type", "entity"),
            sha256Hash = obj.optString("sha256_hash").ifBlank { null },
            nodesCount = obj.optInt("nodes_count", 0),
            edgesCount = obj.optInt("edges_count", 0),
            summaryLines = jsonStringList(obj.optJSONArray("summary_lines")),
            topFindings = jsonStringList(obj.optJSONArray("top_findings")),
            iocsSummary = jsonStringList(obj.optJSONArray("iocs_summary")),
            analystNotes = obj.optString("analyst_notes", ""),
            pivotsTrail = jsonStringList(obj.optJSONArray("pivots_trail")),
            aiReport = parseConsolidatedAiReport(obj.optJSONObject("ai_report")),
            updatedAt = obj.optString("updated_at").ifBlank { null }
        )
    }

    private fun parsePostArray(arr: JSONArray?): List<InstagramTopPost> = buildList {
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val slidesArr = p.optJSONArray("media_items")
                val slides = buildList {
                    if (slidesArr != null) {
                        for (j in 0 until slidesArr.length()) {
                            val s = slidesArr.optJSONObject(j) ?: continue
                            add(
                                InstagramMediaSlide(
                                    imageUrl = s.optString("image_url").ifBlank { null },
                                    videoUrl = s.optString("video_url").ifBlank { null },
                                    isVideo = s.optBoolean("is_video", false)
                                )
                            )
                        }
                    }
                }
                add(
                    InstagramTopPost(
                        shortcode = p.optString("shortcode"),
                        url = p.optString("url"),
                        imageUrl = p.optString("image_url").ifBlank { null },
                        videoUrl = p.optString("video_url").ifBlank { null },
                        mediaItems = slides,
                        caption = p.optString("caption"),
                        likes = p.optInt("likes", 0),
                        comments = p.optInt("comments", 0),
                        mediaType = p.optString("media_type", "post"),
                        isVideo = p.optBoolean("is_video", false),
                        timestamp = p.optString("timestamp").ifBlank { null },
                        location = p.optString("location").ifBlank { null }
                    )
                )
            }
        }
    }

    private fun parseStoryArray(arr: JSONArray?): List<InstagramStoryItem> = buildList {
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                add(
                    InstagramStoryItem(
                        url = s.optString("url"),
                        imageUrl = s.optString("image_url").ifBlank { null },
                        videoUrl = s.optString("video_url").ifBlank { null },
                        isVideo = s.optBoolean("is_video", false),
                        timestamp = s.optString("timestamp").ifBlank { null },
                        caption = s.optString("caption").ifBlank { null },
                        linkSticker = s.optString("link_sticker").ifBlank { null }
                    )
                )
            }
        }
    }

    private fun parseInstagramSummary(obj: JSONObject): InstagramReportSummary {
        val topPosts = parsePostArray(obj.optJSONArray("top_posts"))
        val taggedPosts = parsePostArray(obj.optJSONArray("tagged_posts"))
        val stories = parseStoryArray(obj.optJSONArray("stories"))
        val hlArr = obj.optJSONArray("highlights")
        val highlights = buildList {
            if (hlArr != null) {
                for (i in 0 until hlArr.length()) {
                    val h = hlArr.optJSONObject(i) ?: continue
                    add(
                        InstagramHighlightItem(
                            title = h.optString("title", "Destaque"),
                            url = h.optString("url"),
                            coverUrl = h.optString("cover_url").ifBlank { null },
                            itemsCount = h.optInt("items_count", 0),
                            items = parseStoryArray(h.optJSONArray("items"))
                        )
                    )
                }
            }
        }
        val sent = obj.optJSONObject("comments_sentiment") ?: JSONObject()
        val bestHour = if (obj.has("best_hour") && !obj.isNull("best_hour")) obj.optInt("best_hour") else null
        val postsPerWeek = if (obj.has("posts_per_week") && !obj.isNull("posts_per_week")) obj.optDouble("posts_per_week") else null
        return InstagramReportSummary(
            id = obj.optString("id"),
            username = obj.optString("username"),
            fullName = obj.optString("full_name"),
            biography = obj.optString("biography"),
            isVerified = obj.optBoolean("is_verified", false),
            isPrivate = obj.optBoolean("is_private", false),
            isBusiness = obj.optBoolean("is_business", false),
            category = obj.optString("category").ifBlank { null },
            externalUrl = obj.optString("external_url").ifBlank { null },
            profilePicUrl = obj.optString("profile_pic_url").ifBlank { null },
            followers = obj.optInt("followers", 0),
            following = obj.optInt("following", 0),
            postsCount = obj.optInt("posts_count", 0),
            engagementRate = obj.optDouble("engagement_rate", 0.0),
            avgLikes = obj.optDouble("avg_likes", 0.0),
            avgComments = obj.optDouble("avg_comments", 0.0),
            postsPerWeek = postsPerWeek,
            bestDay = obj.optString("best_day").ifBlank { null },
            bestHour = bestHour,
            totalInteractions = obj.optInt("total_interactions", 0),
            topPosts = topPosts,
            stories = stories,
            highlights = highlights,
            taggedPosts = taggedPosts,
            topHashtags = jsonStringList(obj.optJSONArray("top_hashtags")),
            topMentions = jsonStringList(obj.optJSONArray("top_mentions")),
            topLocations = jsonStringList(obj.optJSONArray("top_locations")),
            commentsTotal = sent.optInt("total", 0),
            commentsPositive = sent.optInt("positivo", 0),
            commentsNeutral = sent.optInt("neutro", 0),
            commentsNegative = sent.optInt("negativo", 0),
            aiSummary = obj.optString("ai_summary").ifBlank { null },
            createdAt = obj.optString("created_at").ifBlank { null }
        )
    }

    suspend fun consolidateCaseReport(
        settings: ScanSettings,
        caseId: String
    ): Result<ConsolidatedAiReport> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeTextRequest(
                settings = settings,
                method = "POST",
                path = "/api/mobile/cases/${URLEncoder.encode(caseId, "UTF-8")}/consolidate",
                jsonBody = "{}",
                readTimeoutMs = 60_000
            )
            val json = JSONObject(raw)
            parseConsolidatedAiReport(json.optJSONObject("ai_report"))
                ?: throw IllegalStateException("Relatório consolidado vazio na resposta do servidor.")
        }
    }

    suspend fun fetchCases(
        settings: ScanSettings,
        query: String = "",
        limit: Int = 25
    ): Result<List<MobileCaseItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val encodedQ = URLEncoder.encode(query.trim(), "UTF-8")
            val raw = executeTextRequest(
                settings = settings,
                method = "GET",
                path = "/api/mobile/cases?limit=$limit&q=$encodedQ"
            )
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        MobileCaseItem(
                            id = o.optString("id"),
                            title = o.optString("title", "Caso OSINT"),
                            entityType = o.optString("entity_type", "entity"),
                            riskLevel = o.optString("risk_level", "UNKNOWN"),
                            nodesCount = o.optInt("nodes_count", 0),
                            edgesCount = o.optInt("edges_count", 0),
                            hasAiReport = o.optBoolean("has_ai_report", false),
                            updatedAt = o.optString("updated_at").ifBlank { null }
                        )
                    )
                }
            }
        }
    }

    suspend fun fetchCaseDetail(
        settings: ScanSettings,
        caseId: String
    ): Result<MobileCaseDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeTextRequest(
                settings = settings,
                method = "GET",
                path = "/api/mobile/cases/${URLEncoder.encode(caseId, "UTF-8")}"
            )
            parseCaseDetail(JSONObject(raw))
        }
    }

    suspend fun updateCaseNotes(
        settings: ScanSettings,
        caseId: String,
        notes: String,
        addPivot: String? = null
    ): Result<MobileCaseDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("analyst_notes", notes)
                if (!addPivot.isNullOrBlank()) put("add_pivot", addPivot.trim())
            }.toString()
            val raw = executeTextRequest(
                settings = settings,
                method = "PATCH",
                path = "/api/mobile/cases/${URLEncoder.encode(caseId, "UTF-8")}/notes",
                jsonBody = payload
            )
            parseCaseDetail(JSONObject(raw))
        }
    }

    suspend fun deleteCase(
        settings: ScanSettings,
        caseId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            executeTextRequest(
                settings = settings,
                method = "DELETE",
                path = "/api/mobile/cases/${URLEncoder.encode(caseId, "UTF-8")}"
            )
            Unit
        }
    }

    suspend fun exportCaseReport(
        settings: ScanSettings,
        caseId: String,
        format: String = "md"
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            executeTextRequest(
                settings = settings,
                method = "GET",
                path = "/api/mobile/cases/${URLEncoder.encode(caseId, "UTF-8")}/export?format=$format"
            )
        }
    }

    suspend fun runInstagramScanWithPolling(
        settings: ScanSettings,
        username: String,
        maxPosts: Int = 15,
        withStories: Boolean = true,
        withHighlights: Boolean = true,
        withTagged: Boolean = true,
        withComments: Boolean = false,
        onStatusUpdate: (InstagramScanState) -> Unit
    ): InstagramScanState = withContext(Dispatchers.IO) {
        val cleanUser = username.trim().removePrefix("@")
        if (cleanUser.isBlank()) {
            return@withContext InstagramScanState(error = "Informe um @username do Instagram.")
        }

        onStatusUpdate(
            InstagramScanState(
                isRunning = true,
                username = cleanUser,
                statusLabel = "Enfileirando scan no servidor..."
            )
        )

        runCatching {
            val startPayload = JSONObject().apply {
                put("username", cleanUser)
                put("max_posts", maxPosts)
                put("mode", "auto")
                put("with_stories", withStories)
                put("with_highlights", withHighlights)
                put("with_tagged", withTagged)
                put("with_comments", withComments)
            }.toString()

            val startResp = JSONObject(
                executeTextRequest(
                    settings = settings,
                    method = "POST",
                    path = "/api/mobile/instagram/scan",
                    jsonBody = startPayload
                )
            )
            val jobId = startResp.optString("job_id")
            if (jobId.isBlank()) {
                return@withContext InstagramScanState(username = cleanUser, error = "Servidor não retornou job_id.")
            }

            repeat(55) { attempt ->
                delay(1800L)
                val poll = JSONObject(
                    executeTextRequest(
                        settings = settings,
                        method = "GET",
                        path = "/api/mobile/instagram/jobs/${URLEncoder.encode(jobId, "UTF-8")}"
                    )
                )
                val status = poll.optString("status", "running")
                val progress = poll.optString("progress", "Coletando @${cleanUser} (${attempt + 1})...")

                onStatusUpdate(
                    InstagramScanState(
                        isRunning = true,
                        username = cleanUser,
                        jobId = jobId,
                        statusLabel = progress
                    )
                )

                if (status.equals("completed", ignoreCase = true)) {
                    val reportId = poll.optString("report_id").ifBlank { null }
                    val sumObj = poll.optJSONObject("summary") ?: JSONObject()
                    val summary = parseInstagramSummary(sumObj).let {
                        if (it.id.isBlank() && reportId != null) it.copy(id = reportId) else it
                    }
                    return@withContext InstagramScanState(
                        isRunning = false,
                        username = cleanUser,
                        jobId = jobId,
                        statusLabel = "Scan concluído",
                        reportId = reportId ?: summary.id.ifBlank { null },
                        summary = summary,
                        aiDiagnosis = summary.aiSummary
                    )
                } else if (status.equals("failed", ignoreCase = true) || status.equals("cancelled", ignoreCase = true)) {
                    val err = poll.optString("error", "Falha no scan do Instagram.")
                    return@withContext InstagramScanState(username = cleanUser, jobId = jobId, error = err)
                }
            }
            InstagramScanState(username = cleanUser, jobId = jobId, error = "Timeout aguardando conclusão do scan ($jobId).")
        }.getOrElse { e ->
            InstagramScanState(username = cleanUser, error = "Erro no scan Instagram: ${e.message}")
        }
    }

    suspend fun fetchInstagramReports(
        settings: ScanSettings,
        limit: Int = 20
    ): Result<List<InstagramReportSummary>> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeTextRequest(
                settings = settings,
                method = "GET",
                path = "/api/mobile/instagram/reports?limit=$limit"
            )
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(parseInstagramSummary(o))
                }
            }
        }
    }

    suspend fun fetchInstagramReportDetail(
        settings: ScanSettings,
        reportId: String
    ): Result<InstagramReportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeTextRequest(
                settings = settings,
                method = "GET",
                path = "/api/mobile/instagram/reports/${URLEncoder.encode(reportId, "UTF-8")}"
            )
            parseInstagramSummary(JSONObject(raw))
        }
    }

    suspend fun requestInstagramAiDiagnose(
        settings: ScanSettings,
        reportId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeTextRequest(
                settings = settings,
                method = "POST",
                path = "/api/mobile/instagram/reports/${URLEncoder.encode(reportId, "UTF-8")}/ai-diagnose",
                jsonBody = "{}",
                readTimeoutMs = 60_000
            )
            val json = JSONObject(raw)
            val score = json.optInt("health_score", -1)
            val summary = json.optString("executive_summary", "")
            val quickWins = jsonStringList(json.optJSONArray("quick_wins"))
            buildString {
                if (score >= 0) appendLine("Score de Saúde/OPSEC: $score/100")
                if (summary.isNotBlank()) {
                    appendLine()
                    appendLine(summary)
                }
                if (quickWins.isNotEmpty()) {
                    appendLine()
                    appendLine("Alertas & Ações Rápidas:")
                    quickWins.forEach { appendLine("• $it") }
                }
            }.trim()
        }
    }

    suspend fun sendInstagramAiChat(
        settings: ScanSettings,
        reportId: String,
        message: String,
        history: List<AiChatMessage>
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val histArr = JSONArray().apply {
                history.takeLast(8).forEach { msg ->
                    put(JSONObject().apply {
                        put("role", msg.role)
                        put("content", msg.content)
                    })
                }
            }
            val payload = JSONObject().apply {
                put("message", message.trim())
                put("history", histArr)
            }.toString()
            val raw = executeTextRequest(
                settings = settings,
                method = "POST",
                path = "/api/mobile/instagram/reports/${URLEncoder.encode(reportId, "UTF-8")}/ai-chat",
                jsonBody = payload,
                readTimeoutMs = 60_000
            )
            JSONObject(raw).optString("reply", "").ifBlank { "Sem resposta da IA." }
        }
    }

    // ==========================================
    // Proxy Anônimo de Mídia via Servidor Argos
    // ==========================================

    private val imageMemoryCache: MutableMap<String, ByteArray> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ByteArray>(36, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean = size > 36
        }
    )

    suspend fun fetchProxiedImageBytes(
        settings: ScanSettings,
        remoteUrl: String
    ): ByteArray? = withContext(Dispatchers.IO) {
        val clean = remoteUrl.trim()
        if (clean.isBlank()) return@withContext null
        imageMemoryCache[clean]?.let { return@withContext it }

        val baseUrl = normalizeBaseUrl(settings.serverUrl)
        if (baseUrl.isBlank()) return@withContext null

        runCatching {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = URL("$baseUrl/api/proxy-image?url=$encoded")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                applySecurityHeaders(this, settings)
                setRequestProperty("Accept", "image/*,*/*")
            }
            try {
                if (conn.responseCode !in 200..299) return@withContext null
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) {
                    imageMemoryCache[clean] = bytes
                }
                bytes.takeIf { it.isNotEmpty() }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    suspend fun downloadProxiedVideoToCache(
        settings: ScanSettings,
        remoteUrl: String,
        cacheDir: File
    ): File? = withContext(Dispatchers.IO) {
        val clean = remoteUrl.trim()
        val baseUrl = normalizeBaseUrl(settings.serverUrl)
        if (clean.isBlank() || baseUrl.isBlank()) return@withContext null

        val fileName = "argos_anon_${clean.hashCode().toUInt()}.mp4"
        val outFile = File(cacheDir, fileName)
        if (outFile.exists() && outFile.length() > 1024L) {
            return@withContext outFile
        }

        runCatching {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = URL("$baseUrl/api/proxy-video?url=$encoded")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 45_000
                instanceFollowRedirects = false
                applySecurityHeaders(this, settings)
                setRequestProperty("Accept", "video/*,*/*")
            }
            try {
                if (conn.responseCode !in 200..299) return@withContext null
                conn.inputStream.use { input ->
                    outFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                outFile.takeIf { it.exists() && it.length() > 0L }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    // ==========================================
    // Grafo de Entidades Enxuto (/api/mobile/cases/{id}/graph)
    // ==========================================

    suspend fun fetchCaseGraph(
        settings: ScanSettings,
        caseId: String
    ): Result<MobileCaseGraph> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeTextRequest(
                settings = settings,
                method = "GET",
                path = "/api/mobile/cases/${URLEncoder.encode(caseId, "UTF-8")}/graph"
            )
            val json = JSONObject(raw)
            val nodesArr = json.optJSONArray("nodes") ?: JSONArray()
            val edgesArr = json.optJSONArray("edges") ?: JSONArray()
            val nodes = buildList {
                for (i in 0 until nodesArr.length()) {
                    val o = nodesArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isBlank()) continue
                    add(
                        GraphNode(
                            id = id,
                            label = o.optString("label", id),
                            type = o.optString("type", "entity"),
                            risk = o.optString("risk", "LOW"),
                            value = o.optString("value", id)
                        )
                    )
                }
            }
            val edges = buildList {
                for (i in 0 until edgesArr.length()) {
                    val o = edgesArr.optJSONObject(i) ?: continue
                    val src = o.optString("source").trim()
                    val dst = o.optString("target").trim()
                    if (src.isBlank() || dst.isBlank()) continue
                    add(
                        GraphEdge(
                            source = src,
                            target = dst,
                            label = o.optString("label", "")
                        )
                    )
                }
            }
            MobileCaseGraph(
                caseId = json.optString("case_id", caseId),
                target = json.optString("target", caseId),
                totalNodes = json.optInt("total_nodes", nodes.size),
                totalEdges = json.optInt("total_edges", edges.size),
                nodes = nodes,
                edges = edges
            )
        }
    }

    // ==========================================
    // Multi-Rede 360° (/api/mobile/multi-search/*)
    // ==========================================

    private fun parseMultiSearchSummary(obj: JSONObject): MultiSearchSummary {
        val countsObj = obj.optJSONObject("platform_counts") ?: JSONObject()
        val counts = LinkedHashMap<String, Int>()
        val keys = countsObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            counts[k] = countsObj.optInt(k, 0)
        }
        val itemsArr = obj.optJSONArray("top_items") ?: JSONArray()
        val topItems = buildList {
            for (i in 0 until itemsArr.length()) {
                val it = itemsArr.optJSONObject(i) ?: continue
                add(
                    MultiSearchItem(
                        platform = it.optString("platform", "web"),
                        title = it.optString("title", ""),
                        author = it.optString("author", ""),
                        url = it.optString("url", ""),
                        engagement = it.optInt("engagement", 0),
                        publishedAt = it.optString("published_at", "")
                    )
                )
            }
        }
        return MultiSearchSummary(
            searchId = obj.optString("search_id", ""),
            query = obj.optString("query", ""),
            searchMode = obj.optString("search_mode", "topic"),
            platforms = jsonStringList(obj.optJSONArray("platforms")),
            totalItems = obj.optInt("total_items", topItems.size),
            platformCounts = counts,
            topItems = topItems
        )
    }

    suspend fun runMultiSearchWithPolling(
        settings: ScanSettings,
        query: String,
        searchMode: String,
        platforms: List<String>,
        onProgress: (String) -> Unit
    ): Result<MultiSearchSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("query", query.trim())
                put("search_mode", searchMode)
                put("platforms", JSONArray(platforms))
                put("limit", 20)
            }.toString()
            val startJson = JSONObject(
                executeTextRequest(
                    settings = settings,
                    method = "POST",
                    path = "/api/mobile/multi-search",
                    jsonBody = payload
                )
            )
            val jobId = startJson.optString("job_id")
            if (jobId.isBlank()) throw IllegalStateException("Servidor não retornou job_id Multi-Rede.")

            repeat(55) { attempt ->
                delay(1800L)
                val poll = JSONObject(
                    executeTextRequest(
                        settings = settings,
                        method = "GET",
                        path = "/api/mobile/multi-search/jobs/${URLEncoder.encode(jobId, "UTF-8")}"
                    )
                )
                val status = poll.optString("status", "running")
                val progress = poll.optString("progress", "Consultando redes (${attempt + 1})...")
                onProgress(progress)

                if (status.equals("completed", ignoreCase = true)) {
                    val sumObj = poll.optJSONObject("summary") ?: JSONObject()
                    return@runCatching parseMultiSearchSummary(sumObj)
                }
                if (status.equals("failed", ignoreCase = true) || status.equals("cancelled", ignoreCase = true)) {
                    throw IllegalStateException(poll.optString("error", "Job Multi-Rede falhou."))
                }
            }
            throw IllegalStateException("Timeout aguardando busca Multi-Rede ($jobId).")
        }
    }

    suspend fun fetchMultiSearchRuns(
        settings: ScanSettings,
        limit: Int = 15
    ): Result<List<MultiSearchRunItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeTextRequest(
                settings = settings,
                method = "GET",
                path = "/api/mobile/multi-search/runs?limit=$limit"
            )
            val arr = JSONObject(raw).optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        MultiSearchRunItem(
                            id = o.optString("id"),
                            query = o.optString("query"),
                            searchMode = o.optString("search_mode", "topic"),
                            platforms = jsonStringList(o.optJSONArray("platforms")),
                            totalItems = o.optInt("total_items", 0),
                            createdAt = o.optString("created_at").ifBlank { null }
                        )
                    )
                }
            }
        }
    }

    suspend fun fetchMultiSearchRunDetail(
        settings: ScanSettings,
        searchId: String
    ): Result<MultiSearchSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeTextRequest(
                settings = settings,
                method = "GET",
                path = "/api/mobile/multi-search/runs/${URLEncoder.encode(searchId, "UTF-8")}"
            )
            parseMultiSearchSummary(JSONObject(raw))
        }
    }

    suspend fun requestMultiSearchAiAudit(
        settings: ScanSettings,
        searchId: String
    ): Result<MultiSearchAiAudit> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = executeTextRequest(
                settings = settings,
                method = "POST",
                path = "/api/mobile/multi-search/runs/${URLEncoder.encode(searchId, "UTF-8")}/ai-audit",
                jsonBody = "{}",
                readTimeoutMs = 60_000
            )
            val obj = JSONObject(raw)
            MultiSearchAiAudit(
                searchId = obj.optString("search_id", searchId),
                executiveSummary = obj.optString("executive_summary", ""),
                keyInsights = jsonStringList(obj.optJSONArray("key_insights")),
                contentIdeas = jsonStringList(obj.optJSONArray("content_ideas")),
                provider = obj.optString("provider", ""),
                model = obj.optString("model", "")
            )
        }
    }

    // ==========================================
    // OSINT Lab (Ferramentas Rápidas & Chaves BYOK)
    // ==========================================

    suspend fun runQuickOsintTool(
        settings: ScanSettings,
        tool: QuickOsintTool,
        input: String
    ): Result<QuickOsintResult> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = input.trim()
            if (clean.isBlank()) throw IllegalArgumentException("Informe um alvo ou conteúdo para análise.")

            when (tool) {
                QuickOsintTool.BREACH -> {
                    val body = JSONObject().apply {
                        put("target", clean)
                        put("entity_type", "auto")
                    }.toString()
                    val obj = JSONObject(executeTextRequest(settings, "POST", "/api/argos/breach-check", body, 45_000))
                    val breaches = obj.optInt("breaches_found", obj.optInt("total_breaches", 0))
                    val stealers = obj.optInt("stealers_found", obj.optInt("infostealers_count", 0))
                    val risk = obj.optString("risk_level", if (breaches > 0 || stealers > 0) "HIGH" else "LOW").uppercase()
                    val detailsArr = obj.optJSONArray("breach_details") ?: obj.optJSONArray("breaches") ?: JSONArray()
                    val highlights = buildList {
                        for (i in 0 until minOf(detailsArr.length(), 10)) {
                            val d = detailsArr.opt(i)
                            when (d) {
                                is JSONObject -> {
                                    val name = d.optString("name", d.optString("title", "Vazamento"))
                                    val date = d.optString("date", d.optString("breach_date", ""))
                                    add(listOfNotNull(name, date.ifBlank { null }).joinToString(" • "))
                                }
                                is String -> add(d)
                            }
                        }
                    }
                    QuickOsintResult(
                        tool = tool,
                        target = clean,
                        title = "Auditoria de Vazamentos: $clean",
                        riskLevel = risk,
                        summaryLines = listOf(
                            "Data Breaches detectados: $breaches",
                            "Logs de Infostealers: $stealers",
                            obj.optString("summary", "").take(220)
                        ).filter { it.isNotBlank() },
                        highlights = highlights,
                        rawJsonPreview = obj.toString(2).take(1400)
                    )
                }

                QuickOsintTool.PWNED_PASSWORD -> {
                    val body = JSONObject().apply { put("password_or_sha1", clean) }.toString()
                    val obj = JSONObject(executeTextRequest(settings, "POST", "/api/argos/pwned-password", body, 25_000))
                    val pwned = obj.optBoolean("pwned", obj.optBoolean("compromised", false))
                    val count = obj.optInt("count", obj.optInt("occurrences", 0))
                    QuickOsintResult(
                        tool = tool,
                        target = "***",
                        title = if (pwned) "Senha COMPROMETIDA ($count ocorrencias)" else "Senha não encontrada nos vazamentos",
                        riskLevel = if (pwned) "CRITICAL" else "LOW",
                        summaryLines = listOf(
                            "Status HIBP k-Anonymity: ${if (pwned) "VAZADA" else "Limpa"}",
                            "Ocorrências em dumps públicos: $count",
                            "Prefixo SHA-1 consultado: ${obj.optString("hash_prefix", obj.optString("prefix", "-"))}"
                        )
                    )
                }

                QuickOsintTool.CNPJ -> {
                    val body = JSONObject().apply { put("cnpj", clean) }.toString()
                    val obj = JSONObject(executeTextRequest(settings, "POST", "/api/argos/corporate-br", body, 35_000))
                    val razao = obj.optString("razao_social", obj.optString("nome", clean))
                    val fantasia = obj.optString("nome_fantasia", "")
                    val situacao = obj.optString("situacao_cadastral", obj.optString("situacao", ""))
                    val qsaArr = obj.optJSONArray("qsa") ?: obj.optJSONArray("socios") ?: JSONArray()
                    val socios = buildList {
                        for (i in 0 until minOf(qsaArr.length(), 10)) {
                            val s = qsaArr.optJSONObject(i) ?: continue
                            val nome = s.optString("nome_socio", s.optString("nome", ""))
                            val qual = s.optString("qualificacao_socio", s.optString("qualificacao", ""))
                            if (nome.isNotBlank()) add(listOfNotNull(nome, qual.ifBlank { null }).joinToString(" — "))
                        }
                    }
                    QuickOsintResult(
                        tool = tool,
                        target = clean,
                        title = razao,
                        riskLevel = if (situacao.contains("ATIVA", ignoreCase = true)) "LOW" else "MEDIUM",
                        summaryLines = listOfNotNull(
                            fantasia.takeIf { it.isNotBlank() }?.let { "Fantasia: $it" },
                            situacao.takeIf { it.isNotBlank() }?.let { "Situação: $it" },
                            obj.optString("cnae_fiscal_descricao").takeIf { it.isNotBlank() }?.let { "CNAE: $it" },
                            obj.optString("municipio").takeIf { it.isNotBlank() }?.let { "Cidade/UF: $it/${obj.optString("uf")}" }
                        ),
                        highlights = socios,
                        rawJsonPreview = obj.toString(2).take(1400)
                    )
                }

                QuickOsintTool.DORK -> {
                    val body = JSONObject().apply {
                        put("query", clean)
                        put("preset", "reputation")
                        put("max_results", 15)
                    }.toString()
                    val obj = JSONObject(executeTextRequest(settings, "POST", "/api/argos/dork", body, 45_000))
                    val resArr = obj.optJSONArray("results") ?: JSONArray()
                    val lines = buildList {
                        for (i in 0 until minOf(resArr.length(), 12)) {
                            val r = resArr.optJSONObject(i) ?: continue
                            val t = r.optString("title", r.optString("url", ""))
                            val u = r.optString("url", r.optString("href", ""))
                            add(listOfNotNull(t.take(90), u.ifBlank { null }).joinToString(" • "))
                        }
                    }
                    QuickOsintResult(
                        tool = tool,
                        target = clean,
                        title = "Dork Web: $clean (${resArr.length()} resultados)",
                        riskLevel = if (resArr.length() > 5) "MEDIUM" else "LOW",
                        summaryLines = listOf("Query utilizada: ${obj.optString("dork_used", clean)}"),
                        highlights = lines
                    )
                }

                QuickOsintTool.WAYBACK -> {
                    val body = JSONObject().apply {
                        put("url", clean)
                        put("limit", 12)
                    }.toString()
                    val obj = JSONObject(executeTextRequest(settings, "POST", "/api/argos/archive-lookup", body, 35_000))
                    val snaps = obj.optJSONArray("snapshots") ?: obj.optJSONArray("items") ?: JSONArray()
                    val lines = buildList {
                        for (i in 0 until minOf(snaps.length(), 12)) {
                            val s = snaps.optJSONObject(i) ?: continue
                            val ts = s.optString("timestamp", s.optString("date", ""))
                            val status = s.optString("statuscode", s.optString("status", ""))
                            val archUrl = s.optString("archive_url", s.optString("url", ""))
                            add(listOfNotNull(ts, status.ifBlank { null }, archUrl.take(90)).joinToString(" • "))
                        }
                    }
                    QuickOsintResult(
                        tool = tool,
                        target = clean,
                        title = "Wayback CDX: ${snaps.length()} capturas",
                        riskLevel = "LOW",
                        summaryLines = listOf("URL analisada: $clean", "Snapshots recuperados: ${snaps.length()}"),
                        highlights = lines
                    )
                }

                QuickOsintTool.BULK_IOC -> {
                    val body = JSONObject().apply {
                        put("raw_text", clean)
                        put("source_label", "Argos Mobile Lab")
                        put("auto_save", false)
                    }.toString()
                    val obj = JSONObject(executeTextRequest(settings, "POST", "/api/argos/forensics/bulk", body, 30_000))
                    val summary = obj.optJSONObject("summary") ?: obj.optJSONObject("counts") ?: JSONObject()
                    val summaryLines = buildList {
                        val keys = summary.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            add("$k: ${summary.opt(k)}")
                        }
                    }
                    val graphNodes = obj.optJSONObject("entity_graph")?.optJSONArray("nodes") ?: JSONArray()
                    val highlights = buildList {
                        for (i in 0 until minOf(graphNodes.length(), 15)) {
                            val n = graphNodes.optJSONObject(i) ?: continue
                            add("[${n.optString("type", "ioc").uppercase()}] ${n.optString("label")}")
                        }
                    }
                    QuickOsintResult(
                        tool = tool,
                        target = "${clean.length} chars",
                        title = "Extrator de IOCs (${highlights.size} entidades)",
                        riskLevel = if (highlights.size >= 5) "MEDIUM" else "LOW",
                        summaryLines = summaryLines.ifEmpty { listOf("Processamento de texto bruto concluído.") },
                        highlights = highlights
                    )
                }

                QuickOsintTool.GOOGLE_MAPS -> {
                    val body = JSONObject().apply {
                        put("query", clean)
                        put("max_results", 8)
                    }.toString()
                    val obj = JSONObject(executeTextRequest(settings, "POST", "/api/argos/maps-intel", body, 70_000))
                    val places = obj.optJSONArray("places") ?: JSONArray()
                    val highlights = buildList {
                        for (i in 0 until minOf(places.length(), 8)) {
                            val p = places.optJSONObject(i) ?: continue
                            val name = p.optString("name", "Local")
                            val cat = p.optString("category", "")
                            val phone = p.optString("phone", "")
                            val addr = p.optString("address", "")
                            val site = p.optString("website", "")
                            add(
                                listOfNotNull(
                                    name,
                                    cat.ifBlank { null },
                                    phone.ifBlank { null },
                                    addr.ifBlank { null },
                                    site.ifBlank { null }
                                ).joinToString(" • ")
                            )
                        }
                    }
                    QuickOsintResult(
                        tool = tool,
                        target = clean,
                        title = "Google Maps Intel: ${places.length()} local(is)",
                        riskLevel = "LOW",
                        summaryLines = listOf(
                            "Consulta: $clean",
                            "Fonte: Apify Google Places (${places.length()} resultados)"
                        ),
                        highlights = highlights
                    )
                }

                QuickOsintTool.FACEBOOK -> {
                    val body = JSONObject().apply { put("target", clean) }.toString()
                    val obj = JSONObject(executeTextRequest(settings, "POST", "/api/argos/facebook-intel", body, 65_000))
                    val pages = obj.optJSONArray("pages") ?: JSONArray()
                    val first = pages.optJSONObject(0)
                    val summaryLines = if (first != null) {
                        listOfNotNull(
                            first.optString("category").takeIf { it.isNotBlank() }?.let { "Categoria: $it" },
                            "Seguidores: ${first.optInt("followers", 0)} • Curtidas: ${first.optInt("likes", 0)}",
                            first.optString("phone").takeIf { it.isNotBlank() }?.let { "Telefone: $it" },
                            first.optString("email").takeIf { it.isNotBlank() }?.let { "E-mail: $it" },
                            first.optString("website").takeIf { it.isNotBlank() }?.let { "Site: $it" },
                            first.optString("address").takeIf { it.isNotBlank() }?.let { "Endereço: $it" }
                        )
                    } else {
                        listOf("Nenhuma página pública encontrada para '$clean'.")
                    }
                    val highlights = buildList {
                        first?.optString("intro")?.takeIf { it.isNotBlank() }?.let { add(it) }
                        first?.optString("page_url")?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                    QuickOsintResult(
                        tool = tool,
                        target = clean,
                        title = first?.optString("title")?.ifBlank { null } ?: "Facebook Intel: $clean",
                        riskLevel = "LOW",
                        summaryLines = summaryLines,
                        highlights = highlights
                    )
                }

                QuickOsintTool.FILE_FORENSICS -> {
                    QuickOsintResult(
                        tool = tool,
                        target = "Forense",
                        title = "Perícia Forense de Arquivos",
                        summaryLines = listOf("Selecione um arquivo no seletor acima ou use Compartilhar -> Argos.")
                    )
                }
            }
        }
    }

    suspend fun fetchServerKeys(settings: ScanSettings): Result<List<ServerApiKeyStatus>> = withContext(Dispatchers.IO) {
        runCatching {
            val obj = JSONObject(executeTextRequest(settings, "GET", "/api/argos/keys"))
            val arr = obj.optJSONArray("keys") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val k = arr.optJSONObject(i) ?: continue
                    val id = k.optString("key_id").trim()
                    if (id.isBlank()) continue
                    add(
                        ServerApiKeyStatus(
                            keyName = id,
                            configured = k.optBoolean("configured", false),
                            maskedValue = k.optString("masked_preview", "")
                        )
                    )
                }
            }
        }
    }

    suspend fun saveServerKey(
        settings: ScanSettings,
        keyName: String,
        value: String
    ): Result<List<ServerApiKeyStatus>> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("keys", JSONObject().apply { put(keyName.trim(), value.trim()) })
            }.toString()
            val obj = JSONObject(executeTextRequest(settings, "POST", "/api/argos/keys", body))
            val arr = obj.optJSONArray("keys") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val k = arr.optJSONObject(i) ?: continue
                    val id = k.optString("key_id").trim()
                    if (id.isBlank()) continue
                    add(
                        ServerApiKeyStatus(
                            keyName = id,
                            configured = k.optBoolean("configured", false),
                            maskedValue = k.optString("masked_preview", "")
                        )
                    )
                }
            }
        }
    }

    suspend fun saveWifiMapCase(
        settings: ScanSettings,
        points: List<GeoWifiPoint>,
        currentLat: Double?,
        currentLon: Double?
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val openCount = points.count { it.isOpen }
            val evilCount = points.count { it.isEvilTwinSuspect }
            val targetLabel = if (currentLat != null && currentLon != null) {
                String.format(Locale.US, "wifi-map-%.4f,%.4f", currentLat, currentLon)
            } else {
                "wifi-map-local"
            }
            val nodesArr = JSONArray()
            val edgesArr = JSONArray()
            val findingsArr = JSONArray()

            nodesArr.put(JSONObject().apply {
                put("id", "root_wifi_scan")
                put("label", "Mapa Wi-Fi (${points.size} APs)")
                put("type", "wifi_radar")
                put("risk", if (evilCount > 0 || openCount > 0) "HIGH" else "LOW")
            })

            points.take(35).forEach { pt ->
                val nodeId = "bssid_${pt.bssid}"
                nodesArr.put(JSONObject().apply {
                    put("id", nodeId)
                    put("label", "${pt.ssid} (${pt.rssiDbm} dBm)")
                    put("type", if (pt.isOpen || pt.isEvilTwinSuspect) "alert" else "wifi_ap")
                    put("risk", if (pt.isEvilTwinSuspect) "CRITICAL" else if (pt.isOpen) "HIGH" else "LOW")
                    put("value", pt.bssid)
                })
                edgesArr.put(JSONObject().apply {
                    put("source", "root_wifi_scan")
                    put("target", nodeId)
                    put("label", "${pt.band} CH${pt.channel}")
                })
                if (pt.isOpen || pt.isEvilTwinSuspect) {
                    findingsArr.put(JSONObject().apply {
                        put("title", if (pt.isEvilTwinSuspect) "Suspeita Evil Twin: ${pt.ssid}" else "Rede Aberta: ${pt.ssid}")
                        put("detail", "BSSID ${pt.bssid} • ${pt.securityType} • ${pt.rssiDbm} dBm • Lat ${pt.latitude ?: "-"}, Lon ${pt.longitude ?: "-"}")
                    })
                }
            }

            val caseData = JSONObject().apply {
                put("target", targetLabel)
                put("entity_type", "wifi_wardrive")
                put("title", "Mapa Wi-Fi Geolocalizado (${points.size} APs)")
                put("summary", JSONObject().apply {
                    put("total_aps", points.size)
                    put("open_networks", openCount)
                    put("evil_twin_suspects", evilCount)
                    put("gps_lat", currentLat ?: JSONObject.NULL)
                    put("gps_lon", currentLon ?: JSONObject.NULL)
                })
                put("findings", findingsArr)
                put("entity_graph", JSONObject().apply {
                    put("total_nodes", nodesArr.length())
                    put("total_edges", edgesArr.length())
                    put("nodes", nodesArr)
                    put("edges", edgesArr)
                })
                put("wifi_points", JSONArray().apply {
                    points.take(150).forEach { pt ->
                        put(JSONObject().apply {
                            put("ssid", pt.ssid)
                            put("bssid", pt.bssid)
                            put("rssi_dbm", pt.rssiDbm)
                            put("channel", pt.channel)
                            put("band", pt.band)
                            put("security", pt.securityType)
                            put("is_open", pt.isOpen)
                            put("evil_twin_suspect", pt.isEvilTwinSuspect)
                            put("vendor", pt.vendor ?: "")
                            put("latitude", pt.latitude ?: JSONObject.NULL)
                            put("longitude", pt.longitude ?: JSONObject.NULL)
                            put("audit_badge", pt.auditBadge ?: JSONObject.NULL)
                            put("audit_risk_score", pt.auditRiskScore ?: JSONObject.NULL)
                            put("audit_summary", pt.auditSummary ?: JSONObject.NULL)
                        })
                    }
                })
            }

            val payload = JSONObject().apply {
                put("title", "Mapa Wi-Fi Geo (${points.size} APs • $openCount abertas)")
                put("analyst_notes", "Captura de espectro e geolocalização Wi-Fi enviada pelo Argos Mobile.")
                put("pivots_trail", JSONArray(listOf(targetLabel)))
                put("case_data", caseData)
            }.toString()

            val resp = JSONObject(executeTextRequest(settings, "POST", "/api/osint/cases", payload))
            val cid = resp.optString("id", resp.optString("case_id", ""))
            "Mapa Wi-Fi salvo no Argos (Caso $cid • ${points.size} APs)"
        }
    }
}
