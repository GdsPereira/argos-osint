package com.argos.netlite.model

enum class DeviceType(val label: String) {
    ROUTER("Roteador / Gateway"),
    PHONE("Smartphone / Tablet"),
    COMPUTER("Computador / Notebook"),
    TV_MEDIA("Smart TV / Mídia"),
    PRINTER("Impressora / Scanner"),
    CAMERA_IOT("Câmera / Segurança"),
    SERVER_NAS("Servidor / NAS"),
    SMART_HOME("Casa Inteligente / IoT"),
    UNKNOWN("Dispositivo na Rede")
}

enum class RiskLevel(val label: String) {
    SAFE("Seguro"),
    MEDIUM("Atenção"),
    HIGH("Alerta")
}

data class HostSecurityFinding(
    val port: Int,
    val title: String,
    val detail: String,
    val risk: RiskLevel
)

data class DeviceProfileOverride(
    val key: String,
    val customName: String = "",
    val isTrusted: Boolean = false,
    val customType: DeviceType? = null
)

data class WifiNetworkInfo(
    val isConnected: Boolean = false,
    val isWifi: Boolean = false,
    val ssid: String = "Desconectado",
    val bssid: String? = null,
    val hasLocationPermission: Boolean = false,
    val needsLocationForSsid: Boolean = false,
    val localIp: String? = null,
    val prefixLength: Int = 24,
    val subnetMask: String? = null,
    val subnetCidr: String? = null,
    val gatewayIp: String? = null,
    val dnsServers: List<String> = emptyList(),
    val rssiDbm: Int? = null,
    val signalPercent: Int? = null,
    val linkSpeedMbps: Int? = null,
    val frequencyMhz: Int? = null,
    val publicIp: String? = null,
    val publicIsp: String? = null,
    val publicLocation: String? = null,
    val isFetchingPublicIp: Boolean = false
)

data class DiscoveredHost(
    val ip: String,
    val isGateway: Boolean = false,
    val isSelf: Boolean = false,
    val isNewInScan: Boolean = false,
    val hostname: String? = null,
    val mdnsName: String? = null,
    val ssdpFriendlyName: String? = null,
    val ssdpManufacturer: String? = null,
    val ssdpModel: String? = null,
    val ssdpServer: String? = null,
    val netbiosName: String? = null,
    val httpTitle: String? = null,
    val httpServer: String? = null,
    val tlsCommonName: String? = null,
    val onvifModel: String? = null,
    val snmpSysName: String? = null,
    val snmpSysDescr: String? = null,
    val customName: String? = null,
    val isTrusted: Boolean = false,
    val mac: String? = null,
    val vendor: String? = null,
    val isRandomizedMac: Boolean = false,
    val latencyMs: Double? = null,
    val openPorts: List<Int> = emptyList(),
    val services: List<String> = emptyList(),
    val discoverySources: Set<String> = emptySet(),
    val securityFindings: List<HostSecurityFinding> = emptyList(),
    val riskLevel: RiskLevel = RiskLevel.SAFE,
    val deviceType: DeviceType = DeviceType.UNKNOWN
) {
    val overrideKey: String
        get() = mac?.takeIf { it.isNotBlank() }?.uppercase() ?: "ip:$ip"

    val displayName: String
        get() = when {
            !customName.isNullOrBlank() -> customName
            !onvifModel.isNullOrBlank() -> onvifModel
            !snmpSysName.isNullOrBlank() -> snmpSysName
            !ssdpFriendlyName.isNullOrBlank() -> ssdpFriendlyName
            !mdnsName.isNullOrBlank() -> mdnsName.removeSuffix(".local").removeSuffix(".")
            !httpTitle.isNullOrBlank() -> httpTitle
            !netbiosName.isNullOrBlank() -> netbiosName
            !tlsCommonName.isNullOrBlank() -> tlsCommonName
            !hostname.isNullOrBlank() && hostname != ip -> hostname
            isGateway -> "Gateway / Roteador"
            isSelf -> "Este Dispositivo (Android)"
            !vendor.isNullOrBlank() -> vendor
            else -> ip
        }
}

data class LanScanProgress(
    val isScanning: Boolean = false,
    val scannedCount: Int = 0,
    val totalCount: Int = 0,
    val phaseLabel: String = "Pronto",
    val wasSubnetCapped: Boolean = false,
    val hosts: List<DiscoveredHost> = emptyList(),
    val networkSecurityScore: Int = 100,
    val highRiskCount: Int = 0,
    val mediumRiskCount: Int = 0,
    val elapsedMs: Long = 0L,
    val error: String? = null
)

enum class PortScanPreset(val label: String, val description: String) {
    TOP_25("Top 25", "Portas essenciais (SSH, HTTP/S, SMB, RDP, DNS...)"),
    TOP_100("Top 100", "Varredura abrangente de serviços e IoT"),
    WEB_REMOTE("Web / Remoto", "SSH, RDP, VNC, HTTP/S e portas dev"),
    CUSTOM("Personalizado", "Lista ou intervalo ex: 22,80,8000-8090")
}

data class PortResult(
    val port: Int,
    val serviceName: String,
    val banner: String? = null,
    val latencyMs: Long = 0L
)

data class PortScanProgress(
    val isScanning: Boolean = false,
    val target: String = "",
    val resolvedIp: String? = null,
    val scannedCount: Int = 0,
    val totalCount: Int = 0,
    val openPorts: List<PortResult> = emptyList(),
    val elapsedMs: Long = 0L,
    val error: String? = null
)

data class PingSample(
    val sequence: Int,
    val success: Boolean,
    val latencyMs: Double? = null,
    val method: String = "ICMP",
    val message: String = ""
)

data class PingSummary(
    val target: String = "",
    val resolvedIp: String? = null,
    val sent: Int = 0,
    val received: Int = 0,
    val lossPercent: Double = 0.0,
    val minMs: Double? = null,
    val avgMs: Double? = null,
    val maxMs: Double? = null,
    val jitterMs: Double? = null,
    val samples: List<PingSample> = emptyList(),
    val error: String? = null
)

data class TracerouteHop(
    val ttl: Int,
    val ip: String?,
    val hostname: String?,
    val latencyMs: Double?,
    val reachedTarget: Boolean,
    val timedOut: Boolean
)

data class TracerouteProgress(
    val isRunning: Boolean = false,
    val target: String = "",
    val resolvedIp: String? = null,
    val hops: List<TracerouteHop> = emptyList(),
    val completed: Boolean = false,
    val error: String? = null
)

data class WifiAccessPoint(
    val ssid: String,
    val bssid: String,
    val rssiDbm: Int,
    val signalPercent: Int,
    val frequencyMhz: Int,
    val channel: Int,
    val band: String,
    val channelWidthMhz: Int,
    val securityType: String,
    val isOpen: Boolean,
    val vendor: String?,
    val isCurrentAp: Boolean
)

data class WifiChannelStat(
    val channel: Int,
    val band: String,
    val apCount: Int,
    val strongestDbm: Int
)

data class WifiAnalyzerState(
    val isLoading: Boolean = false,
    val hasPermission: Boolean = false,
    val accessPoints: List<WifiAccessPoint> = emptyList(),
    val channelStats24: List<WifiChannelStat> = emptyList(),
    val channelStats5: List<WifiChannelStat> = emptyList(),
    val recommendedChannel24: Int? = null,
    val recommendedChannel5: Int? = null,
    val openNetworksCount: Int = 0,
    val lastUpdatedMs: Long = 0L,
    val note: String? = null,
    val currentLatitude: Double? = null,
    val currentLongitude: Double? = null,
    val locationAccuracyMeters: Float? = null,
    val evilTwinSsids: Set<String> = emptySet(),
    val mappedPoints: List<GeoWifiPoint> = emptyList(),
    val routeTrack: List<GeoRoutePoint> = emptyList(),
    val isContinuousMapping: Boolean = false,
    val isAuditingOpenWifi: Boolean = false,
    val auditingBssid: String? = null,
    val lastOpenAudit: OpenWifiAuditResult? = null
)

data class SpeedTestState(
    val isRunning: Boolean = false,
    val phase: String = "Pronto",
    val progress: Float = 0f,
    val pingMs: Double? = null,
    val jitterMs: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
    val qualityLabel: String? = null,
    val error: String? = null
)

data class IpIntelResult(
    val query: String,
    val resolvedIp: String? = null,
    val country: String? = null,
    val city: String? = null,
    val isp: String? = null,
    val org: String? = null,
    val asn: String? = null,
    val timezone: String? = null,
    val shodanPorts: List<Int> = emptyList(),
    val shodanCves: List<String> = emptyList(),
    val shodanHostnames: List<String> = emptyList(),
    val shodanTags: List<String> = emptyList(),
    val shodanCpes: List<String> = emptyList(),
    val rdapName: String? = null,
    val rdapRange: String? = null,
    val rdapCountry: String? = null,
    val elapsedMs: Long = 0L,
    val error: String? = null
)

data class DnsRecordEntry(
    val type: String,
    val name: String,
    val value: String,
    val ttl: Int? = null
)

data class DnsLookupResult(
    val query: String,
    val isReverseLookup: Boolean = false,
    val recordsByType: Map<String, List<DnsRecordEntry>> = emptyMap(),
    val spfRecord: String? = null,
    val dmarcRecord: String? = null,
    val resolverUsed: String = "Cloudflare DoH",
    val elapsedMs: Long = 0L,
    val error: String? = null
)

data class HttpTlsAuditResult(
    val requestedTarget: String,
    val finalUrl: String? = null,
    val statusCode: Int? = null,
    val responseTimeMs: Long? = null,
    val pageTitle: String? = null,
    val serverHeader: String? = null,
    val poweredByHeader: String? = null,
    val securityScore: Int = 0,
    val securityGrade: String = "F",
    val securityHeaders: Map<String, String?> = emptyMap(),
    val missingHeaders: List<String> = emptyList(),
    val technologies: List<String> = emptyList(),
    val tlsAvailable: Boolean = false,
    val tlsProtocol: String? = null,
    val tlsCipherSuite: String? = null,
    val certSubject: String? = null,
    val certIssuer: String? = null,
    val certValidFrom: String? = null,
    val certValidUntil: String? = null,
    val certDaysRemaining: Long? = null,
    val certSans: List<String> = emptyList(),
    val error: String? = null
)

data class SubnetInfo(
    val cidr: String,
    val inputIp: String,
    val prefixLength: Int,
    val networkAddress: String,
    val broadcastAddress: String,
    val subnetMask: String,
    val wildcardMask: String,
    val firstUsableHost: String,
    val lastUsableHost: String,
    val totalAddresses: Long,
    val usableHosts: Long,
    val ipClass: String,
    val isPrivate: Boolean
)

data class MacAnalysisResult(
    val rawInput: String,
    val isValid: Boolean,
    val normalizedMac: String = "",
    val ouiPrefix: String = "",
    val vendor: String = "",
    val isLocallyAdministered: Boolean = false,
    val isMulticast: Boolean = false,
    val administrationLabel: String = "",
    val castLabel: String = "",
    val error: String? = null
)

data class SavedScanRecord(
    val id: String,
    val timestampMs: Long,
    val ssid: String,
    val subnetCidr: String,
    val gatewayIp: String?,
    val hostCount: Int,
    val newDevicesCount: Int,
    val securityScore: Int = 100,
    val hosts: List<DiscoveredHost>
)

data class ScanSettings(
    val probeTimeoutMs: Int = 260,
    val defaultPortPreset: PortScanPreset = PortScanPreset.TOP_25,
    val autoFetchPublicIp: Boolean = true,
    val serverUrl: String = "https://argos-api.gabesp.com.br",
    val apiToken: String = "",
    val cfAccessClientId: String = "",
    val cfAccessClientSecret: String = "",
    val sentinelEnabled: Boolean = false,
    val sentinelIntervalMinutes: Int = 30
)

data class ArgosBackendStatus(
    val isChecking: Boolean = false,
    val isConnected: Boolean = false,
    val dbEngine: String = "—",
    val dbConnected: Boolean = false,
    val aiProvider: String = "—",
    val aiModel: String = "—",
    val authEnabled: Boolean = false,
    val version: String = "—",
    val message: String? = null,
    val error: String? = null
)

data class ConsolidatedAiReport(
    val riskLevel: String = "MEDIUM",
    val riskScore: Int = 0,
    val executiveSummary: String = "",
    val keyFindings: List<String> = emptyList(),
    val iocs: List<String> = emptyList(),
    val recommendedPivots: List<String> = emptyList(),
    val confidence: String = "MEDIUM",
    val generatedAt: String? = null
)

data class MobileCaseItem(
    val id: String,
    val title: String,
    val entityType: String,
    val riskLevel: String = "UNKNOWN",
    val nodesCount: Int = 0,
    val edgesCount: Int = 0,
    val hasAiReport: Boolean = false,
    val updatedAt: String? = null
)

data class MobileCaseDetail(
    val id: String,
    val title: String,
    val entityType: String,
    val sha256Hash: String? = null,
    val nodesCount: Int = 0,
    val edgesCount: Int = 0,
    val summaryLines: List<String> = emptyList(),
    val topFindings: List<String> = emptyList(),
    val iocsSummary: List<String> = emptyList(),
    val analystNotes: String = "",
    val pivotsTrail: List<String> = emptyList(),
    val aiReport: ConsolidatedAiReport? = null,
    val updatedAt: String? = null
)

data class InstagramStoryItem(
    val url: String = "",
    val imageUrl: String? = null,
    val videoUrl: String? = null,
    val isVideo: Boolean = false,
    val timestamp: String? = null,
    val caption: String? = null,
    val linkSticker: String? = null
)

data class InstagramHighlightItem(
    val title: String = "Destaque",
    val url: String = "",
    val coverUrl: String? = null,
    val itemsCount: Int = 0,
    val items: List<InstagramStoryItem> = emptyList()
)

data class InstagramMediaSlide(
    val imageUrl: String? = null,
    val videoUrl: String? = null,
    val isVideo: Boolean = false
)

data class InstagramTopPost(
    val shortcode: String = "",
    val url: String = "",
    val imageUrl: String? = null,
    val videoUrl: String? = null,
    val mediaItems: List<InstagramMediaSlide> = emptyList(),
    val caption: String = "",
    val likes: Int = 0,
    val comments: Int = 0,
    val mediaType: String = "post",
    val isVideo: Boolean = false,
    val timestamp: String? = null,
    val location: String? = null
)

data class InstagramReportSummary(
    val id: String = "",
    val username: String = "",
    val fullName: String = "",
    val biography: String = "",
    val isVerified: Boolean = false,
    val isPrivate: Boolean = false,
    val isBusiness: Boolean = false,
    val category: String? = null,
    val externalUrl: String? = null,
    val profilePicUrl: String? = null,
    val followers: Int = 0,
    val following: Int = 0,
    val postsCount: Int = 0,
    val engagementRate: Double = 0.0,
    val avgLikes: Double = 0.0,
    val avgComments: Double = 0.0,
    val postsPerWeek: Double? = null,
    val bestDay: String? = null,
    val bestHour: Int? = null,
    val totalInteractions: Int = 0,
    val topPosts: List<InstagramTopPost> = emptyList(),
    val stories: List<InstagramStoryItem> = emptyList(),
    val highlights: List<InstagramHighlightItem> = emptyList(),
    val taggedPosts: List<InstagramTopPost> = emptyList(),
    val topHashtags: List<String> = emptyList(),
    val topMentions: List<String> = emptyList(),
    val topLocations: List<String> = emptyList(),
    val commentsTotal: Int = 0,
    val commentsPositive: Int = 0,
    val commentsNeutral: Int = 0,
    val commentsNegative: Int = 0,
    val aiSummary: String? = null,
    val createdAt: String? = null
)

data class InstagramScanState(
    val isRunning: Boolean = false,
    val username: String = "",
    val jobId: String? = null,
    val statusLabel: String = "Pronto",
    val reportId: String? = null,
    val summary: InstagramReportSummary? = null,
    val aiDiagnosis: String? = null,
    val isGeneratingAi: Boolean = false,
    val error: String? = null
)

data class AiChatMessage(
    val role: String,
    val content: String
)

data class OmniHunterState(
    val isRunning: Boolean = false,
    val query: String = "",
    val entityType: String = "",
    val jobId: String? = null,
    val statusLabel: String = "Pronto",
    val caseId: String? = null,
    val sha256Hash: String? = null,
    val summaryLines: List<String> = emptyList(),
    val graphNodesCount: Int = 0,
    val graphEdgesCount: Int = 0,
    val rawDossierJson: String? = null,
    val consolidatedReport: ConsolidatedAiReport? = null,
    val aiBriefing: String? = null,
    val aiRiskLevel: String? = null,
    val isGeneratingAi: Boolean = false,
    val error: String? = null
)

data class ForensicsArtifactState(
    val isRunning: Boolean = false,
    val filename: String = "",
    val fileCategory: String = "",
    val sha256: String = "",
    val riskScore: Int = 0,
    val findings: List<String> = emptyList(),
    val exifGpsSummary: String? = null,
    val iocsSummary: List<String> = emptyList(),
    val caseId: String? = null,
    val error: String? = null
)

data class ScanDiffReport(
    val baseRecord: SavedScanRecord,
    val targetRecord: SavedScanRecord,
    val addedHosts: List<DiscoveredHost>,
    val removedHosts: List<DiscoveredHost>,
    val portChangedHosts: List<Triple<DiscoveredHost, List<Int>, List<Int>>>
)

// ==========================================
// Grafo de Entidades (BFF /api/mobile/cases/{id}/graph)
// ==========================================

data class GraphNode(
    val id: String,
    val label: String,
    val type: String,
    val risk: String,
    val value: String
)

data class GraphEdge(
    val source: String,
    val target: String,
    val label: String
)

data class MobileCaseGraph(
    val caseId: String,
    val target: String,
    val totalNodes: Int,
    val totalEdges: Int,
    val nodes: List<GraphNode>,
    val edges: List<GraphEdge>
)

// ==========================================
// Multi-Rede 360° (Social Listening BFF)
// ==========================================

data class MultiSearchItem(
    val platform: String,
    val title: String,
    val author: String,
    val url: String,
    val engagement: Int,
    val publishedAt: String
)

data class MultiSearchSummary(
    val searchId: String,
    val query: String,
    val searchMode: String,
    val platforms: List<String>,
    val totalItems: Int,
    val platformCounts: Map<String, Int>,
    val topItems: List<MultiSearchItem>
)

data class MultiSearchRunItem(
    val id: String,
    val query: String,
    val searchMode: String,
    val platforms: List<String>,
    val totalItems: Int,
    val createdAt: String?
)

data class MultiSearchAiAudit(
    val searchId: String,
    val executiveSummary: String,
    val keyInsights: List<String>,
    val contentIdeas: List<String>,
    val provider: String,
    val model: String
)

data class MultiSearchState(
    val isRunning: Boolean = false,
    val query: String = "",
    val searchMode: String = "topic",
    val selectedPlatforms: Set<String> = setOf("youtube", "reddit", "tiktok", "twitter", "instagram", "web"),
    val statusLabel: String = "Pronto",
    val summary: MultiSearchSummary? = null,
    val aiAudit: MultiSearchAiAudit? = null,
    val isAuditing: Boolean = false,
    val error: String? = null
)

// ==========================================
// OSINT Lab / Ferramentas Rápidas (Server-Offload)
// ==========================================

enum class QuickOsintTool(val label: String, val placeholder: String) {
    BREACH("Breach", "email@alvo.com ou domínio"),
    PWNED_PASSWORD("Senha Vazada", "Senha ou hash SHA-1 para checar k-Anonymity"),
    CNPJ("CNPJ / QSA", "00.000.000/0001-91"),
    GOOGLE_MAPS("Maps / Empresas", "Nome da empresa, loja ou endereço + cidade"),
    FACEBOOK("Facebook", "@pagina ou https://facebook.com/pagina"),
    DORK("Dorks", "domínio.com.br ou @alvo"),
    WAYBACK("Wayback", "https://exemplo.com.br"),
    BULK_IOC("Extrair IOCs", "Cole logs, e-mails, IPs ou hashes..."),
    FILE_FORENSICS("Forense", "Selecione foto, PDF, APK, .eml ou log para perícia")
}

data class QuickOsintResult(
    val tool: QuickOsintTool,
    val target: String,
    val title: String,
    val riskLevel: String = "LOW",
    val summaryLines: List<String> = emptyList(),
    val highlights: List<String> = emptyList(),
    val rawJsonPreview: String? = null,
    val error: String? = null
)

data class ServerApiKeyStatus(
    val keyName: String,
    val configured: Boolean,
    val maskedValue: String
)

// ==========================================
// Wi-Fi Geolocalizado (Wardriving / Geo-Map)
// ==========================================

data class GeoRoutePoint(
    val latitude: Double,
    val longitude: Double,
    val timestampMs: Long
)

data class OpenWifiAuditResult(
    val ssid: String,
    val bssid: String,
    val testedAtMs: Long,
    val connectedSuccessfully: Boolean,
    val hasCaptivePortal: Boolean,
    val captivePortalUrl: String? = null,
    val hasInternetAccess: Boolean = false,
    val dnsHijackSuspected: Boolean = false,
    val dnsDetails: String = "",
    val tlsMitmSuspected: Boolean = false,
    val tlsDetails: String = "",
    val gatewayIp: String? = null,
    val gatewayOpenPorts: List<Int> = emptyList(),
    val clientIsolationWeak: Boolean = false,
    val riskScore: Int = 0,
    val verdictBadge: String = "N/A",
    val findings: List<String> = emptyList(),
    val error: String? = null
)

data class GeoWifiPoint(
    val bssid: String,
    val ssid: String,
    val rssiDbm: Int,
    val channel: Int,
    val band: String,
    val securityType: String,
    val isOpen: Boolean,
    val vendor: String?,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyMeters: Float?,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val seenCount: Int,
    val isEvilTwinSuspect: Boolean,
    val auditBadge: String? = null,
    val auditRiskScore: Int? = null,
    val auditSummary: String? = null
)
