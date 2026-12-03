package com.argos.netlite.data

import android.content.Context
import com.argos.netlite.model.DeviceProfileOverride
import com.argos.netlite.model.DeviceType
import com.argos.netlite.model.DiscoveredHost
import com.argos.netlite.model.PortScanPreset
import com.argos.netlite.model.RiskLevel
import com.argos.netlite.model.SavedScanRecord
import com.argos.netlite.model.ScanSettings
import com.argos.netlite.network.PortScannerEngine
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ScanHistoryStore(context: Context) {

    private val prefs = context.getSharedPreferences("argos_net_lite_store", Context.MODE_PRIVATE)

    fun loadHistory(): List<SavedScanRecord> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<SavedScanRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val hostsArr = obj.optJSONArray("hosts") ?: JSONArray()
                val hosts = ArrayList<DiscoveredHost>(hostsArr.length())
                for (j in 0 until hostsArr.length()) {
                    val h = hostsArr.optJSONObject(j) ?: continue
                    hosts.add(decodeHost(h))
                }
                list.add(
                    SavedScanRecord(
                        id = obj.optString("id"),
                        timestampMs = obj.optLong("timestampMs"),
                        ssid = obj.optString("ssid", "Wi-Fi"),
                        subnetCidr = obj.optString("subnetCidr", ""),
                        gatewayIp = obj.optString("gatewayIp").ifBlank { null },
                        hostCount = obj.optInt("hostCount", hosts.size),
                        newDevicesCount = obj.optInt("newDevicesCount", 0),
                        securityScore = obj.optInt("securityScore", 100),
                        hosts = hosts
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }

    fun getPreviousHostIpsForSsid(ssid: String): Set<String> {
        val match = loadHistory().firstOrNull { it.ssid.equals(ssid, ignoreCase = true) }
        return match?.hosts?.map { it.ip }?.toSet() ?: emptySet()
    }

    fun saveScan(record: SavedScanRecord): List<SavedScanRecord> {
        val updated = listOf(record) + loadHistory().take(MAX_HISTORY - 1)
        persistHistory(updated)
        return updated
    }

    fun deleteRecord(id: String): List<SavedScanRecord> {
        val updated = loadHistory().filterNot { it.id == id }
        persistHistory(updated)
        return updated
    }

    fun clearHistory(): List<SavedScanRecord> {
        prefs.edit().remove(KEY_HISTORY).apply()
        return emptyList()
    }

    fun loadDeviceOverrides(): Map<String, DeviceProfileOverride> {
        val raw = prefs.getString(KEY_DEVICE_OVERRIDES, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = linkedMapOf<String, DeviceProfileOverride>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = obj.optJSONObject(key) ?: continue
                val customTypeStr = item.optString("customType")
                val customType = customTypeStr.takeIf { it.isNotBlank() }?.let {
                    runCatching { DeviceType.valueOf(it) }.getOrNull()
                }
                map[key] = DeviceProfileOverride(
                    key = key,
                    customName = item.optString("customName", ""),
                    isTrusted = item.optBoolean("isTrusted", false),
                    customType = customType
                )
            }
            map
        }.getOrDefault(emptyMap())
    }

    fun saveDeviceOverride(override: DeviceProfileOverride): Map<String, DeviceProfileOverride> {
        val current = loadDeviceOverrides().toMutableMap()
        if (override.customName.isBlank() && !override.isTrusted && override.customType == null) {
            current.remove(override.key)
        } else {
            current[override.key] = override
        }
        val json = JSONObject()
        current.forEach { (k, v) ->
            json.put(
                k,
                JSONObject().apply {
                    put("customName", v.customName)
                    put("isTrusted", v.isTrusted)
                    put("customType", v.customType?.name ?: "")
                }
            )
        }
        prefs.edit().putString(KEY_DEVICE_OVERRIDES, json.toString()).apply()
        return current
    }

    fun loadSettings(): ScanSettings {
        val timeout = prefs.getInt(KEY_TIMEOUT_MS, 260).coerceIn(120, 600)
        val presetName = prefs.getString(KEY_DEFAULT_PRESET, PortScanPreset.TOP_25.name)
        val preset = runCatching { PortScanPreset.valueOf(presetName ?: PortScanPreset.TOP_25.name) }
            .getOrDefault(PortScanPreset.TOP_25)
        val autoPublic = prefs.getBoolean(KEY_AUTO_PUBLIC_IP, true)
        val serverUrl = prefs.getString(KEY_SERVER_URL, "https://argos-api.gabesp.com.br") ?: "https://argos-api.gabesp.com.br"
        val apiToken = prefs.getString(KEY_API_TOKEN, "") ?: ""
        val cfClientId = prefs.getString(KEY_CF_CLIENT_ID, "") ?: ""
        val cfClientSecret = prefs.getString(KEY_CF_CLIENT_SECRET, "") ?: ""
        val sentinelEnabled = prefs.getBoolean(KEY_SENTINEL_ENABLED, false)
        val sentinelInterval = prefs.getInt(KEY_SENTINEL_INTERVAL_MIN, 30).coerceIn(15, 360)
        return ScanSettings(
            probeTimeoutMs = timeout,
            defaultPortPreset = preset,
            autoFetchPublicIp = autoPublic,
            serverUrl = serverUrl,
            apiToken = apiToken,
            cfAccessClientId = cfClientId,
            cfAccessClientSecret = cfClientSecret,
            sentinelEnabled = sentinelEnabled,
            sentinelIntervalMinutes = sentinelInterval
        )
    }

    fun saveSettings(settings: ScanSettings) {
        prefs.edit()
            .putInt(KEY_TIMEOUT_MS, settings.probeTimeoutMs)
            .putString(KEY_DEFAULT_PRESET, settings.defaultPortPreset.name)
            .putBoolean(KEY_AUTO_PUBLIC_IP, settings.autoFetchPublicIp)
            .putString(KEY_SERVER_URL, settings.serverUrl.trim().trimEnd('/'))
            .putString(KEY_API_TOKEN, settings.apiToken.trim())
            .putString(KEY_CF_CLIENT_ID, settings.cfAccessClientId.trim())
            .putString(KEY_CF_CLIENT_SECRET, settings.cfAccessClientSecret.trim())
            .putBoolean(KEY_SENTINEL_ENABLED, settings.sentinelEnabled)
            .putInt(KEY_SENTINEL_INTERVAL_MIN, settings.sentinelIntervalMinutes)
            .apply()
    }

    private fun persistHistory(records: List<SavedScanRecord>) {
        val arr = JSONArray()
        for (r in records) {
            val obj = JSONObject().apply {
                put("id", r.id)
                put("timestampMs", r.timestampMs)
                put("ssid", r.ssid)
                put("subnetCidr", r.subnetCidr)
                put("gatewayIp", r.gatewayIp ?: "")
                put("hostCount", r.hostCount)
                put("newDevicesCount", r.newDevicesCount)
                put("securityScore", r.securityScore)
                val hArr = JSONArray()
                r.hosts.forEach { hArr.put(encodeHost(it)) }
                put("hosts", hArr)
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    private fun encodeHost(h: DiscoveredHost): JSONObject {
        return JSONObject().apply {
            put("ip", h.ip)
            put("isGateway", h.isGateway)
            put("isSelf", h.isSelf)
            put("isNewInScan", h.isNewInScan)
            put("hostname", h.hostname ?: "")
            put("mdnsName", h.mdnsName ?: "")
            put("ssdpFriendlyName", h.ssdpFriendlyName ?: "")
            put("ssdpManufacturer", h.ssdpManufacturer ?: "")
            put("ssdpModel", h.ssdpModel ?: "")
            put("ssdpServer", h.ssdpServer ?: "")
            put("netbiosName", h.netbiosName ?: "")
            put("httpTitle", h.httpTitle ?: "")
            put("httpServer", h.httpServer ?: "")
            put("tlsCommonName", h.tlsCommonName ?: "")
            put("onvifModel", h.onvifModel ?: "")
            put("snmpSysName", h.snmpSysName ?: "")
            put("snmpSysDescr", h.snmpSysDescr ?: "")
            put("customName", h.customName ?: "")
            put("isTrusted", h.isTrusted)
            put("mac", h.mac ?: "")
            put("vendor", h.vendor ?: "")
            put("isRandomizedMac", h.isRandomizedMac)
            if (h.latencyMs != null) put("latencyMs", h.latencyMs)
            put("openPorts", JSONArray(h.openPorts))
            put("discoverySources", JSONArray(h.discoverySources.toList()))
            put("riskLevel", h.riskLevel.name)
            put("deviceType", h.deviceType.name)
        }
    }

    private fun decodeHost(obj: JSONObject): DiscoveredHost {
        val portsArr = obj.optJSONArray("openPorts") ?: JSONArray()
        val ports = (0 until portsArr.length()).map { portsArr.optInt(it) }
        val srcArr = obj.optJSONArray("discoverySources") ?: JSONArray()
        val sources = (0 until srcArr.length()).mapNotNull { srcArr.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
        val typeName = obj.optString("deviceType", DeviceType.UNKNOWN.name)
        val deviceType = runCatching { DeviceType.valueOf(typeName) }.getOrDefault(DeviceType.UNKNOWN)
        val riskName = obj.optString("riskLevel", RiskLevel.SAFE.name)
        val riskLevel = runCatching { RiskLevel.valueOf(riskName) }.getOrDefault(RiskLevel.SAFE)
        val latency = if (obj.has("latencyMs") && !obj.isNull("latencyMs")) obj.optDouble("latencyMs") else null

        return DiscoveredHost(
            ip = obj.optString("ip"),
            isGateway = obj.optBoolean("isGateway"),
            isSelf = obj.optBoolean("isSelf"),
            isNewInScan = obj.optBoolean("isNewInScan"),
            hostname = obj.optString("hostname").ifBlank { null },
            mdnsName = obj.optString("mdnsName").ifBlank { null },
            ssdpFriendlyName = obj.optString("ssdpFriendlyName").ifBlank { null },
            ssdpManufacturer = obj.optString("ssdpManufacturer").ifBlank { null },
            ssdpModel = obj.optString("ssdpModel").ifBlank { null },
            ssdpServer = obj.optString("ssdpServer").ifBlank { null },
            netbiosName = obj.optString("netbiosName").ifBlank { null },
            httpTitle = obj.optString("httpTitle").ifBlank { null },
            httpServer = obj.optString("httpServer").ifBlank { null },
            tlsCommonName = obj.optString("tlsCommonName").ifBlank { null },
            onvifModel = obj.optString("onvifModel").ifBlank { null },
            snmpSysName = obj.optString("snmpSysName").ifBlank { null },
            snmpSysDescr = obj.optString("snmpSysDescr").ifBlank { null },
            customName = obj.optString("customName").ifBlank { null },
            isTrusted = obj.optBoolean("isTrusted", false),
            mac = obj.optString("mac").ifBlank { null },
            vendor = obj.optString("vendor").ifBlank { null },
            isRandomizedMac = obj.optBoolean("isRandomizedMac"),
            latencyMs = latency,
            openPorts = ports,
            services = ports.mapNotNull { PortScannerEngine.PORT_SERVICES[it] },
            discoverySources = sources,
            riskLevel = riskLevel,
            deviceType = deviceType
        )
    }

    companion object {
        private const val KEY_HISTORY = "saved_scans_v1"
        private const val KEY_DEVICE_OVERRIDES = "device_overrides_v1"
        private const val KEY_TIMEOUT_MS = "probe_timeout_ms"
        private const val KEY_DEFAULT_PRESET = "default_port_preset"
        private const val KEY_AUTO_PUBLIC_IP = "auto_fetch_public_ip"
        private const val KEY_SERVER_URL = "argos_server_url"
        private const val KEY_API_TOKEN = "argos_api_token"
        private const val KEY_CF_CLIENT_ID = "cf_access_client_id"
        private const val KEY_CF_CLIENT_SECRET = "cf_access_client_secret"
        private const val KEY_SENTINEL_ENABLED = "sentinel_enabled"
        private const val KEY_SENTINEL_INTERVAL_MIN = "sentinel_interval_min"
        private const val MAX_HISTORY = 25

        fun formatScanJson(record: SavedScanRecord): String {
            return JSONObject().apply {
                put("id", record.id)
                put("timestampMs", record.timestampMs)
                put("ssid", record.ssid)
                put("subnetCidr", record.subnetCidr)
                put("gatewayIp", record.gatewayIp ?: "")
                put("securityScore", record.securityScore)
                put("hostCount", record.hostCount)
                val arr = JSONArray()
                record.hosts.forEach { h ->
                    arr.put(
                        JSONObject().apply {
                            put("ip", h.ip)
                            put("displayName", h.displayName)
                            put("mac", h.mac ?: "")
                            put("vendor", h.vendor ?: "")
                            put("deviceType", h.deviceType.name)
                            put("riskLevel", h.riskLevel.name)
                            put("openPorts", JSONArray(h.openPorts))
                            put("discoverySources", JSONArray(h.discoverySources.toList()))
                            put("onvifModel", h.onvifModel ?: "")
                            put("snmpSysName", h.snmpSysName ?: "")
                        }
                    )
                }
                put("hosts", arr)
            }.toString(2)
        }

        fun formatScanCsv(record: SavedScanRecord): String {
            return buildString {
                appendLine("ip,display_name,mac,vendor,device_type,risk_level,open_ports,sources")
                record.hosts.forEach { h ->
                    val name = h.displayName.replace("\"", "'")
                    val vendor = (h.vendor ?: "").replace("\"", "'")
                    val ports = h.openPorts.joinToString(";")
                    val sources = h.discoverySources.joinToString(";")
                    appendLine("\"${h.ip}\",\"$name\",\"${h.mac ?: ""}\",\"$vendor\",\"${h.deviceType.name}\",\"${h.riskLevel.name}\",\"$ports\",\"$sources\"")
                }
            }
        }

        fun formatScanReportText(
            ssid: String,
            subnetCidr: String,
            gatewayIp: String?,
            hosts: List<DiscoveredHost>,
            securityScore: Int,
            timestampMs: Long = System.currentTimeMillis()
        ): String {
            val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
            return buildString {
                appendLine("=== ARGOS — Relatório de Varredura de Rede ===")
                appendLine("Data: ${fmt.format(Date(timestampMs))}")
                appendLine("Rede Wi-Fi: $ssid")
                if (subnetCidr.isNotBlank()) appendLine("Sub-rede: $subnetCidr")
                if (!gatewayIp.isNullOrBlank()) appendLine("Gateway: $gatewayIp")
                appendLine("Score de Segurança LAN: $securityScore/100")
                appendLine("Dispositivos Encontrados: ${hosts.size}")
                appendLine()
                hosts.forEachIndexed { idx, h ->
                    val flags = buildList {
                        if (h.isGateway) add("GATEWAY")
                        if (h.isSelf) add("ESTE APARELHO")
                        if (h.isTrusted) add("CONFIÁVEL")
                        if (h.isNewInScan) add("NOVO")
                        if (h.riskLevel != RiskLevel.SAFE) add("RISCO:${h.riskLevel.label.uppercase()}")
                    }.joinToString(", ")
                    appendLine("${idx + 1}. ${h.displayName} (${h.ip})${if (flags.isNotEmpty()) " [$flags]" else ""}")
                    h.mac?.let { append("   MAC: $it") }
                    h.vendor?.let { append(" • $it") }
                    if (h.mac != null || h.vendor != null) appendLine()
                    if (h.openPorts.isNotEmpty()) {
                        appendLine("   Portas: ${h.openPorts.joinToString(", ")}")
                    }
                    h.securityFindings.forEach { f ->
                        appendLine("   [!] ${f.risk.label}: ${f.title} (porta ${f.port})")
                    }
                }
            }
        }
    }
}
