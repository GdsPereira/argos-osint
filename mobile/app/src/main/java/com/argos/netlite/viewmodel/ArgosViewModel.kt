package com.argos.netlite.viewmodel

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Looper
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.argos.netlite.data.ScanHistoryStore
import com.argos.netlite.data.WifiGeoStore
import com.argos.netlite.model.AiChatMessage
import com.argos.netlite.model.ArgosBackendStatus
import com.argos.netlite.model.ConsolidatedAiReport
import com.argos.netlite.model.DeviceProfileOverride
import com.argos.netlite.model.DeviceType
import com.argos.netlite.model.DiscoveredHost
import com.argos.netlite.model.DnsLookupResult
import com.argos.netlite.model.ForensicsArtifactState
import com.argos.netlite.model.HttpTlsAuditResult
import com.argos.netlite.model.InstagramReportSummary
import com.argos.netlite.model.InstagramScanState
import com.argos.netlite.model.IpIntelResult
import com.argos.netlite.model.LanScanProgress
import com.argos.netlite.model.MacAnalysisResult
import com.argos.netlite.model.MobileCaseDetail
import com.argos.netlite.model.MobileCaseGraph
import com.argos.netlite.model.MobileCaseItem
import com.argos.netlite.model.MultiSearchRunItem
import com.argos.netlite.model.MultiSearchState
import com.argos.netlite.model.OmniHunterState
import com.argos.netlite.model.PingSummary
import com.argos.netlite.model.PortScanPreset
import com.argos.netlite.model.PortScanProgress
import com.argos.netlite.model.QuickOsintResult
import com.argos.netlite.model.QuickOsintTool
import com.argos.netlite.model.SavedScanRecord
import com.argos.netlite.model.ScanDiffReport
import com.argos.netlite.model.ScanSettings
import com.argos.netlite.model.ServerApiKeyStatus
import com.argos.netlite.model.SpeedTestState
import com.argos.netlite.model.SubnetInfo
import com.argos.netlite.model.TracerouteProgress
import com.argos.netlite.model.WifiAnalyzerState
import com.argos.netlite.model.WifiNetworkInfo
import com.argos.netlite.network.ArgosBackendClient
import com.argos.netlite.network.DnsLookupEngine
import com.argos.netlite.network.HttpTlsAuditEngine
import com.argos.netlite.network.IpIntelEngine
import com.argos.netlite.network.LanDiscoveryEngine
import com.argos.netlite.network.NetworkInfoProvider
import com.argos.netlite.network.OpenWifiAuditEngine
import com.argos.netlite.network.PingEngine
import com.argos.netlite.network.PortScannerEngine
import com.argos.netlite.network.SentinelScanWorker
import com.argos.netlite.network.SpeedTestEngine
import com.argos.netlite.network.SubnetAndMacUtils
import com.argos.netlite.network.TracerouteEngine
import com.argos.netlite.network.WakeOnLanEngine
import com.argos.netlite.network.WifiAnalyzerEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

enum class MainTab(val label: String) {
    NETWORK("Rede"),
    INTEL("Intel"),
    TOOLS("Ferramentas"),
    HISTORY("Histórico"),
    SETTINGS("Ajustes")
}

enum class IntelSubTab(val label: String) {
    CASES("Casos"),
    INSTAGRAM("Instagram"),
    MULTI("Multi-Rede"),
    OMNI("Omni-IA"),
    LAB("Lab")
}

enum class ToolTab(val label: String) {
    WIFI("Wi-Fi Geo"),
    HOST_RECON("Recon Host"),
    DIAGNOSTICS("Diagnóstico"),
    LAN_UTILS("Utilidades")
}

enum class HostReconSubTab(val label: String) {
    PORTS("Portas"),
    IP_RECON("IP Recon"),
    DNS("DNS"),
    HTTP_TLS("HTTP/TLS")
}

enum class DiagnosticsSubTab(val label: String) {
    PING("Ping"),
    TRACEROUTE("Traceroute"),
    SPEED("Speed")
}

enum class LanUtilsSubTab(val label: String) {
    WOL("Wake-on-LAN"),
    CIDR_MAC("CIDR / MAC")
}

enum class HostFilter(val label: String) {
    ALL("Todos"),
    ALERTS("Alertas"),
    NEW("Novos"),
    TRUSTED("Confiáveis"),
    OPEN_PORTS("Portas"),
    NET_IOT("Rede / IoT")
}

class ArgosViewModel(application: Application) : AndroidViewModel(application) {

    private val networkProvider = NetworkInfoProvider(application)
    private val historyStore = ScanHistoryStore(application)
    private val wifiGeoStore = WifiGeoStore(application)

    private val _activeTab = MutableStateFlow(MainTab.NETWORK)
    val activeTab: StateFlow<MainTab> = _activeTab.asStateFlow()

    private val _activeToolTab = MutableStateFlow(ToolTab.WIFI)
    val activeToolTab: StateFlow<ToolTab> = _activeToolTab.asStateFlow()

    private val _activeHostReconSubTab = MutableStateFlow(HostReconSubTab.PORTS)
    val activeHostReconSubTab: StateFlow<HostReconSubTab> = _activeHostReconSubTab.asStateFlow()

    private val _activeDiagnosticsSubTab = MutableStateFlow(DiagnosticsSubTab.PING)
    val activeDiagnosticsSubTab: StateFlow<DiagnosticsSubTab> = _activeDiagnosticsSubTab.asStateFlow()

    private val _activeLanUtilsSubTab = MutableStateFlow(LanUtilsSubTab.WOL)
    val activeLanUtilsSubTab: StateFlow<LanUtilsSubTab> = _activeLanUtilsSubTab.asStateFlow()

    private val _settings = MutableStateFlow(historyStore.loadSettings())
    val settings: StateFlow<ScanSettings> = _settings.asStateFlow()

    private val _wifiInfo = MutableStateFlow(networkProvider.getCurrentNetworkInfo())
    val wifiInfo: StateFlow<WifiNetworkInfo> = _wifiInfo.asStateFlow()

    private val _deviceOverrides = MutableStateFlow(historyStore.loadDeviceOverrides())
    val deviceOverrides: StateFlow<Map<String, DeviceProfileOverride>> = _deviceOverrides.asStateFlow()

    private val _lanScanProgress = MutableStateFlow(LanScanProgress())
    val lanScanProgress: StateFlow<LanScanProgress> = _lanScanProgress.asStateFlow()

    private val _hostFilter = MutableStateFlow(HostFilter.ALL)
    val hostFilter: StateFlow<HostFilter> = _hostFilter.asStateFlow()

    private val _hostSearchQuery = MutableStateFlow("")
    val hostSearchQuery: StateFlow<String> = _hostSearchQuery.asStateFlow()

    private val _selectedHost = MutableStateFlow<DiscoveredHost?>(null)
    val selectedHost: StateFlow<DiscoveredHost?> = _selectedHost.asStateFlow()

    private val _scanHistory = MutableStateFlow(historyStore.loadHistory())
    val scanHistory: StateFlow<List<SavedScanRecord>> = _scanHistory.asStateFlow()

    // Port Scanner
    private val _portTarget = MutableStateFlow("")
    val portTarget: StateFlow<String> = _portTarget.asStateFlow()

    private val _portPreset = MutableStateFlow(_settings.value.defaultPortPreset)
    val portPreset: StateFlow<PortScanPreset> = _portPreset.asStateFlow()

    private val _customPorts = MutableStateFlow("22,80,443,3389,8080-8090")
    val customPorts: StateFlow<String> = _customPorts.asStateFlow()

    private val _portScanProgress = MutableStateFlow(PortScanProgress())
    val portScanProgress: StateFlow<PortScanProgress> = _portScanProgress.asStateFlow()

    // Ping & Jitter
    private val _pingTarget = MutableStateFlow("1.1.1.1")
    val pingTarget: StateFlow<String> = _pingTarget.asStateFlow()

    private val _pingSummary = MutableStateFlow(PingSummary())
    val pingSummary: StateFlow<PingSummary> = _pingSummary.asStateFlow()

    private val _isPinging = MutableStateFlow(false)
    val isPinging: StateFlow<Boolean> = _isPinging.asStateFlow()

    // Traceroute Visual
    private val _tracerouteTarget = MutableStateFlow("1.1.1.1")
    val tracerouteTarget: StateFlow<String> = _tracerouteTarget.asStateFlow()

    private val _tracerouteProgress = MutableStateFlow(TracerouteProgress())
    val tracerouteProgress: StateFlow<TracerouteProgress> = _tracerouteProgress.asStateFlow()

    // Wi-Fi Analyzer
    private val _wifiAnalyzerState = MutableStateFlow(
        WifiAnalyzerState(hasPermission = networkProvider.hasWifiLocationPermissions())
    )
    val wifiAnalyzerState: StateFlow<WifiAnalyzerState> = _wifiAnalyzerState.asStateFlow()

    // Speed Test
    private val _speedTestState = MutableStateFlow(SpeedTestState())
    val speedTestState: StateFlow<SpeedTestState> = _speedTestState.asStateFlow()

    // IP Recon (Shodan InternetDB + GeoIP + RDAP)
    private val _ipIntelTarget = MutableStateFlow("1.1.1.1")
    val ipIntelTarget: StateFlow<String> = _ipIntelTarget.asStateFlow()

    private val _ipIntelResult = MutableStateFlow<IpIntelResult?>(null)
    val ipIntelResult: StateFlow<IpIntelResult?> = _ipIntelResult.asStateFlow()

    private val _isIpIntelLoading = MutableStateFlow(false)
    val isIpIntelLoading: StateFlow<Boolean> = _isIpIntelLoading.asStateFlow()

    // DNS Lookup
    private val _dnsTarget = MutableStateFlow("cloudflare.com")
    val dnsTarget: StateFlow<String> = _dnsTarget.asStateFlow()

    private val _dnsResult = MutableStateFlow<DnsLookupResult?>(null)
    val dnsResult: StateFlow<DnsLookupResult?> = _dnsResult.asStateFlow()

    private val _isDnsLoading = MutableStateFlow(false)
    val isDnsLoading: StateFlow<Boolean> = _isDnsLoading.asStateFlow()

    // HTTP & TLS Audit
    private val _httpTarget = MutableStateFlow("https://cloudflare.com")
    val httpTarget: StateFlow<String> = _httpTarget.asStateFlow()

    private val _httpResult = MutableStateFlow<HttpTlsAuditResult?>(null)
    val httpResult: StateFlow<HttpTlsAuditResult?> = _httpResult.asStateFlow()

    private val _isHttpLoading = MutableStateFlow(false)
    val isHttpLoading: StateFlow<Boolean> = _isHttpLoading.asStateFlow()

    // Wake-on-LAN
    private val _wolMac = MutableStateFlow("")
    val wolMac: StateFlow<String> = _wolMac.asStateFlow()

    private val _wolBroadcast = MutableStateFlow("")
    val wolBroadcast: StateFlow<String> = _wolBroadcast.asStateFlow()

    private val _wolStatus = MutableStateFlow<Pair<Boolean, String>?>(null)
    val wolStatus: StateFlow<Pair<Boolean, String>?> = _wolStatus.asStateFlow()

    // Calculadoras CIDR / MAC
    private val _cidrInput = MutableStateFlow("192.168.1.10/24")
    val cidrInput: StateFlow<String> = _cidrInput.asStateFlow()

    private val _subnetResult = MutableStateFlow<SubnetInfo?>(SubnetAndMacUtils.calculateSubnet("192.168.1.10/24"))
    val subnetResult: StateFlow<SubnetInfo?> = _subnetResult.asStateFlow()

    private val _macInput = MutableStateFlow("B8:27:EB:AA:BB:CC")
    val macInput: StateFlow<String> = _macInput.asStateFlow()

    private val _macResult = MutableStateFlow(SubnetAndMacUtils.analyzeMac("B8:27:EB:AA:BB:CC"))
    val macResult: StateFlow<MacAnalysisResult> = _macResult.asStateFlow()

    // Fase 2: Ponte Servidor Argos OSINT + Cloudflare Access + Omni-Hunter + Forense + Diff
    private val _backendStatus = MutableStateFlow(ArgosBackendStatus())
    val backendStatus: StateFlow<ArgosBackendStatus> = _backendStatus.asStateFlow()

    private val _omniQuery = MutableStateFlow("")
    val omniQuery: StateFlow<String> = _omniQuery.asStateFlow()

    private val _omniState = MutableStateFlow(OmniHunterState())
    val omniState: StateFlow<OmniHunterState> = _omniState.asStateFlow()

    private val _forensicsState = MutableStateFlow(ForensicsArtifactState())
    val forensicsState: StateFlow<ForensicsArtifactState> = _forensicsState.asStateFlow()

    private val _syncCaseStatus = MutableStateFlow<String?>(null)
    val syncCaseStatus: StateFlow<String?> = _syncCaseStatus.asStateFlow()

    private val _diffReport = MutableStateFlow<ScanDiffReport?>(null)
    val diffReport: StateFlow<ScanDiffReport?> = _diffReport.asStateFlow()

    // BFF Thin-Client: Intel (Casos, Instagram, Consolidação IA)
    private val _activeIntelSubTab = MutableStateFlow(IntelSubTab.CASES)
    val activeIntelSubTab: StateFlow<IntelSubTab> = _activeIntelSubTab.asStateFlow()

    private val _caseSearchQuery = MutableStateFlow("")
    val caseSearchQuery: StateFlow<String> = _caseSearchQuery.asStateFlow()

    private val _cases = MutableStateFlow<List<MobileCaseItem>>(emptyList())
    val cases: StateFlow<List<MobileCaseItem>> = _cases.asStateFlow()

    private val _isLoadingCases = MutableStateFlow(false)
    val isLoadingCases: StateFlow<Boolean> = _isLoadingCases.asStateFlow()

    private val _selectedCase = MutableStateFlow<MobileCaseDetail?>(null)
    val selectedCase: StateFlow<MobileCaseDetail?> = _selectedCase.asStateFlow()

    private val _isLoadingCaseDetail = MutableStateFlow(false)
    val isLoadingCaseDetail: StateFlow<Boolean> = _isLoadingCaseDetail.asStateFlow()

    private val _isConsolidatingCase = MutableStateFlow(false)
    val isConsolidatingCase: StateFlow<Boolean> = _isConsolidatingCase.asStateFlow()

    private val _caseActionMessage = MutableStateFlow<String?>(null)
    val caseActionMessage: StateFlow<String?> = _caseActionMessage.asStateFlow()

    private val _instagramUsername = MutableStateFlow("")
    val instagramUsername: StateFlow<String> = _instagramUsername.asStateFlow()

    private val _igWithStories = MutableStateFlow(true)
    val igWithStories: StateFlow<Boolean> = _igWithStories.asStateFlow()

    private val _igWithHighlights = MutableStateFlow(true)
    val igWithHighlights: StateFlow<Boolean> = _igWithHighlights.asStateFlow()

    private val _igWithTagged = MutableStateFlow(true)
    val igWithTagged: StateFlow<Boolean> = _igWithTagged.asStateFlow()

    private val _igWithComments = MutableStateFlow(false)
    val igWithComments: StateFlow<Boolean> = _igWithComments.asStateFlow()

    private val _instagramScan = MutableStateFlow(InstagramScanState())
    val instagramScan: StateFlow<InstagramScanState> = _instagramScan.asStateFlow()

    private val _instagramReports = MutableStateFlow<List<InstagramReportSummary>>(emptyList())
    val instagramReports: StateFlow<List<InstagramReportSummary>> = _instagramReports.asStateFlow()

    private val _isLoadingInstagramReports = MutableStateFlow(false)
    val isLoadingInstagramReports: StateFlow<Boolean> = _isLoadingInstagramReports.asStateFlow()

    private val _instagramChatMessages = MutableStateFlow<List<AiChatMessage>>(emptyList())
    val instagramChatMessages: StateFlow<List<AiChatMessage>> = _instagramChatMessages.asStateFlow()

    private val _isSendingInstagramChat = MutableStateFlow(false)
    val isSendingInstagramChat: StateFlow<Boolean> = _isSendingInstagramChat.asStateFlow()

    // BFF Thin-Client: Grafo de Caso, Multi-Rede 360° & OSINT Lab
    private val _caseGraph = MutableStateFlow<MobileCaseGraph?>(null)
    val caseGraph: StateFlow<MobileCaseGraph?> = _caseGraph.asStateFlow()

    private val _isLoadingCaseGraph = MutableStateFlow(false)
    val isLoadingCaseGraph: StateFlow<Boolean> = _isLoadingCaseGraph.asStateFlow()

    private val _multiSearchState = MutableStateFlow(MultiSearchState())
    val multiSearchState: StateFlow<MultiSearchState> = _multiSearchState.asStateFlow()

    private val _multiSearchRuns = MutableStateFlow<List<MultiSearchRunItem>>(emptyList())
    val multiSearchRuns: StateFlow<List<MultiSearchRunItem>> = _multiSearchRuns.asStateFlow()

    private val _isLoadingMultiRuns = MutableStateFlow(false)
    val isLoadingMultiRuns: StateFlow<Boolean> = _isLoadingMultiRuns.asStateFlow()

    private val _selectedLabTool = MutableStateFlow(QuickOsintTool.BREACH)
    val selectedLabTool: StateFlow<QuickOsintTool> = _selectedLabTool.asStateFlow()

    private val _labInput = MutableStateFlow("")
    val labInput: StateFlow<String> = _labInput.asStateFlow()

    private val _labResult = MutableStateFlow<QuickOsintResult?>(null)
    val labResult: StateFlow<QuickOsintResult?> = _labResult.asStateFlow()

    private val _isRunningLab = MutableStateFlow(false)
    val isRunningLab: StateFlow<Boolean> = _isRunningLab.asStateFlow()

    private val _serverKeys = MutableStateFlow<List<ServerApiKeyStatus>>(emptyList())
    val serverKeys: StateFlow<List<ServerApiKeyStatus>> = _serverKeys.asStateFlow()

    private val _isLoadingServerKeys = MutableStateFlow(false)
    val isLoadingServerKeys: StateFlow<Boolean> = _isLoadingServerKeys.asStateFlow()

    private var lanScanJob: Job? = null
    private var portScanJob: Job? = null
    private var pingJob: Job? = null
    private var tracerouteJob: Job? = null
    private var speedTestJob: Job? = null
    private var wifiContinuousJob: Job? = null
    private var activeLocationListener: LocationListener? = null

    init {
        refreshNetworkInfo(fetchPublicIp = _settings.value.autoFetchPublicIp)
        val cachedGeo = wifiGeoStore.loadPoints()
        val cachedRoute = wifiGeoStore.loadRouteTrack()
        if (cachedGeo.isNotEmpty() || cachedRoute.isNotEmpty()) {
            _wifiAnalyzerState.value = _wifiAnalyzerState.value.copy(
                mappedPoints = cachedGeo,
                routeTrack = cachedRoute
            )
        }
    }

    override fun onCleared() {
        stopLiveLocationUpdates()
        super.onCleared()
    }

    fun selectTab(tab: MainTab) {
        _activeTab.value = tab
        if (tab == MainTab.INTEL) {
            when (_activeIntelSubTab.value) {
                IntelSubTab.CASES -> if (_cases.value.isEmpty() && !_isLoadingCases.value) loadCases()
                IntelSubTab.INSTAGRAM -> if (_instagramReports.value.isEmpty() && !_isLoadingInstagramReports.value) loadInstagramReports()
                IntelSubTab.MULTI -> if (_multiSearchRuns.value.isEmpty() && !_isLoadingMultiRuns.value) loadMultiSearchRuns()
                else -> {}
            }
        } else if (tab == MainTab.TOOLS && _activeToolTab.value == ToolTab.WIFI && _wifiAnalyzerState.value.accessPoints.isEmpty()) {
            scanWifiAnalyzer()
        } else if (tab == MainTab.SETTINGS && _serverKeys.value.isEmpty() && !_isLoadingServerKeys.value) {
            loadServerKeys()
        }
    }

    fun selectIntelSubTab(subTab: IntelSubTab) {
        _activeIntelSubTab.value = subTab
        when (subTab) {
            IntelSubTab.CASES -> if (_cases.value.isEmpty() && !_isLoadingCases.value) loadCases()
            IntelSubTab.INSTAGRAM -> if (_instagramReports.value.isEmpty() && !_isLoadingInstagramReports.value) loadInstagramReports()
            IntelSubTab.MULTI -> if (_multiSearchRuns.value.isEmpty() && !_isLoadingMultiRuns.value) loadMultiSearchRuns()
            else -> {}
        }
    }

    fun selectToolTab(tool: ToolTab) {
        _activeToolTab.value = tool
        if (tool == ToolTab.WIFI && _wifiAnalyzerState.value.accessPoints.isEmpty()) {
            scanWifiAnalyzer()
        }
    }

    fun selectHostReconSubTab(subTab: HostReconSubTab) {
        _activeHostReconSubTab.value = subTab
    }

    fun selectDiagnosticsSubTab(subTab: DiagnosticsSubTab) {
        _activeDiagnosticsSubTab.value = subTab
    }

    fun selectLanUtilsSubTab(subTab: LanUtilsSubTab) {
        _activeLanUtilsSubTab.value = subTab
    }

    fun setHostFilter(filter: HostFilter) {
        _hostFilter.value = filter
    }

    fun onHostSearchChange(query: String) {
        _hostSearchQuery.value = query
    }

    fun selectHost(host: DiscoveredHost?) {
        _selectedHost.value = host
    }

    fun refreshNetworkInfo(fetchPublicIp: Boolean = _settings.value.autoFetchPublicIp) {
        val current = networkProvider.getCurrentNetworkInfo()
        val prevPublic = _wifiInfo.value
        _wifiInfo.value = current.copy(
            publicIp = prevPublic.publicIp,
            publicIsp = prevPublic.publicIsp,
            publicLocation = prevPublic.publicLocation,
            isFetchingPublicIp = fetchPublicIp && current.isConnected
        )

        if (_portTarget.value.isBlank() && !current.gatewayIp.isNullOrBlank()) {
            _portTarget.value = current.gatewayIp
        }
        if (!current.subnetCidr.isNullOrBlank()) {
            val subnet = SubnetAndMacUtils.calculateSubnet(current.subnetCidr)
            if (subnet != null) {
                _wolBroadcast.value = subnet.broadcastAddress
                if (_cidrInput.value == "192.168.1.10/24" && !current.localIp.isNullOrBlank()) {
                    onCidrInputChange("${current.localIp}/${current.prefixLength}")
                }
            }
        }

        if (fetchPublicIp && current.isConnected) {
            viewModelScope.launch {
                val (pubIp, pubIsp, pubLoc) = networkProvider.fetchPublicIpInfo()
                _wifiInfo.value = _wifiInfo.value.copy(
                    publicIp = pubIp ?: _wifiInfo.value.publicIp,
                    publicIsp = pubIsp ?: _wifiInfo.value.publicIsp,
                    publicLocation = pubLoc ?: _wifiInfo.value.publicLocation,
                    isFetchingPublicIp = false
                )
                if (!pubIp.isNullOrBlank() && _ipIntelTarget.value == "1.1.1.1") {
                    _ipIntelTarget.value = pubIp
                }
            }
        }
    }

    fun toggleLanScan() {
        if (_lanScanProgress.value.isScanning) {
            stopLanScan()
        } else {
            startLanScan()
        }
    }

    fun startLanScan() {
        lanScanJob?.cancel()
        refreshNetworkInfo(fetchPublicIp = false)
        val info = _wifiInfo.value
        val previousIps = historyStore.getPreviousHostIpsForSsid(info.ssid)
        val overrides = _deviceOverrides.value

        lanScanJob = viewModelScope.launch {
            LanDiscoveryEngine.scanNetwork(
                context = getApplication(),
                wifiInfo = info,
                previousHostIps = previousIps,
                probeTimeoutMs = _settings.value.probeTimeoutMs,
                deviceOverrides = overrides
            ).collect { progress ->
                _lanScanProgress.value = progress
                if (!progress.isScanning && progress.error == null && progress.hosts.isNotEmpty()) {
                    val newCount = progress.hosts.count { it.isNewInScan }
                    val record = SavedScanRecord(
                        id = UUID.randomUUID().toString(),
                        timestampMs = System.currentTimeMillis(),
                        ssid = info.ssid,
                        subnetCidr = info.subnetCidr ?: (info.localIp ?: ""),
                        gatewayIp = info.gatewayIp,
                        hostCount = progress.hosts.size,
                        newDevicesCount = newCount,
                        securityScore = progress.networkSecurityScore,
                        hosts = progress.hosts
                    )
                    _scanHistory.value = historyStore.saveScan(record)
                }
            }
        }
    }

    fun stopLanScan() {
        lanScanJob?.cancel()
        _lanScanProgress.value = _lanScanProgress.value.copy(
            isScanning = false,
            phaseLabel = "Varredura interrompida"
        )
    }

    fun saveDeviceOverride(
        host: DiscoveredHost,
        customName: String,
        isTrusted: Boolean,
        customType: DeviceType? = null
    ) {
        val override = DeviceProfileOverride(
            key = host.overrideKey,
            customName = customName.trim(),
            isTrusted = isTrusted,
            customType = customType
        )
        val updatedMap = historyStore.saveDeviceOverride(override)
        _deviceOverrides.value = updatedMap

        val updatedHosts = _lanScanProgress.value.hosts.map { item ->
            if (item.ip == host.ip) {
                item.copy(
                    customName = override.customName.takeIf { it.isNotBlank() },
                    isTrusted = override.isTrusted,
                    deviceType = override.customType ?: item.deviceType
                )
            } else {
                item
            }
        }
        _lanScanProgress.value = _lanScanProgress.value.copy(hosts = updatedHosts)
        _selectedHost.value = updatedHosts.firstOrNull { it.ip == host.ip }
    }

    fun buildShareReportText(): String {
        val info = _wifiInfo.value
        val scan = _lanScanProgress.value
        return ScanHistoryStore.formatScanReportText(
            ssid = info.ssid,
            subnetCidr = info.subnetCidr ?: (info.localIp ?: ""),
            gatewayIp = info.gatewayIp,
            hosts = scan.hosts,
            securityScore = scan.networkSecurityScore
        )
    }

    fun buildShareReportForRecord(record: SavedScanRecord): String {
        return ScanHistoryStore.formatScanReportText(
            ssid = record.ssid,
            subnetCidr = record.subnetCidr,
            gatewayIp = record.gatewayIp,
            hosts = record.hosts,
            securityScore = record.securityScore,
            timestampMs = record.timestampMs
        )
    }

    // --- Port Scanner ---
    fun onPortTargetChange(value: String) { _portTarget.value = value }
    fun onPortPresetChange(preset: PortScanPreset) { _portPreset.value = preset }
    fun onCustomPortsChange(value: String) { _customPorts.value = value }

    fun togglePortScan() {
        if (_portScanProgress.value.isScanning) {
            portScanJob?.cancel()
            _portScanProgress.value = _portScanProgress.value.copy(isScanning = false)
            return
        }
        val ports = PortScannerEngine.portsForPreset(_portPreset.value, _customPorts.value)
        portScanJob = viewModelScope.launch {
            PortScannerEngine.scanPorts(
                target = _portTarget.value,
                ports = ports,
                timeoutMs = (_settings.value.probeTimeoutMs + 120).coerceAtLeast(320)
            ).collect { progress ->
                _portScanProgress.value = progress
            }
        }
    }

    // --- Ping ---
    fun onPingTargetChange(value: String) { _pingTarget.value = value }

    fun togglePing() {
        if (_isPinging.value) {
            pingJob?.cancel()
            _isPinging.value = false
            return
        }
        pingJob = viewModelScope.launch {
            _isPinging.value = true
            try {
                PingEngine.pingFlow(_pingTarget.value, count = 15, intervalMs = 650L).collect { summary ->
                    _pingSummary.value = summary
                }
            } finally {
                _isPinging.value = false
            }
        }
    }

    // --- Traceroute ---
    fun onTracerouteTargetChange(value: String) { _tracerouteTarget.value = value }

    fun toggleTraceroute() {
        if (_tracerouteProgress.value.isRunning) {
            tracerouteJob?.cancel()
            _tracerouteProgress.value = _tracerouteProgress.value.copy(isRunning = false)
            return
        }
        tracerouteJob = viewModelScope.launch {
            TracerouteEngine.traceFlow(_tracerouteTarget.value, maxHops = 22).collect { progress ->
                _tracerouteProgress.value = progress
            }
        }
    }

    // --- Wi-Fi Analyzer & Mapa Geolocalizado ---
    fun scanWifiAnalyzer() {
        viewModelScope.launch {
            runSingleWifiScan()
        }
    }

    private suspend fun runSingleWifiScan() {
        val hasPerm = networkProvider.hasWifiLocationPermissions()
        val prev = _wifiAnalyzerState.value
        _wifiAnalyzerState.value = prev.copy(isLoading = true, hasPermission = hasPerm)
        val scanned = WifiAnalyzerEngine.scanNearbyNetworks(
            context = getApplication(),
            hasPermission = hasPerm,
            currentBssid = _wifiInfo.value.bssid
        )
        val effectiveLat = scanned.currentLatitude ?: prev.currentLatitude
        val effectiveLon = scanned.currentLongitude ?: prev.currentLongitude
        val effectiveAcc = scanned.locationAccuracyMeters ?: prev.locationAccuracyMeters

        val updatedRoute = if (effectiveLat != null && effectiveLon != null) {
            wifiGeoStore.appendRoutePoint(effectiveLat, effectiveLon)
        } else {
            wifiGeoStore.loadRouteTrack()
        }

        val updatedPoints = if (scanned.hasPermission && scanned.accessPoints.isNotEmpty()) {
            wifiGeoStore.mergeScan(
                aps = scanned.accessPoints,
                lat = effectiveLat,
                lon = effectiveLon,
                accuracy = effectiveAcc,
                evilTwinSsids = scanned.evilTwinSsids
            )
        } else {
            wifiGeoStore.loadPoints()
        }
        val latestState = _wifiAnalyzerState.value
        _wifiAnalyzerState.value = scanned.copy(
            currentLatitude = effectiveLat,
            currentLongitude = effectiveLon,
            locationAccuracyMeters = effectiveAcc,
            mappedPoints = updatedPoints,
            routeTrack = updatedRoute,
            isContinuousMapping = latestState.isContinuousMapping,
            isAuditingOpenWifi = latestState.isAuditingOpenWifi,
            auditingBssid = latestState.auditingBssid,
            lastOpenAudit = latestState.lastOpenAudit
        )
    }

    @SuppressLint("MissingPermission")
    private fun startLiveLocationUpdates() {
        if (!networkProvider.hasWifiLocationPermissions() || activeLocationListener != null) return
        val lm = getApplication<Application>().getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val updatedRoute = wifiGeoStore.appendRoutePoint(location.latitude, location.longitude)
                _wifiAnalyzerState.value = _wifiAnalyzerState.value.copy(
                    currentLatitude = location.latitude,
                    currentLongitude = location.longitude,
                    locationAccuracyMeters = location.accuracy,
                    routeTrack = updatedRoute
                )
            }
        }
        activeLocationListener = listener
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
            runCatching {
                if (lm.isProviderEnabled(provider)) {
                    lm.requestLocationUpdates(provider, 3_000L, 4f, listener, Looper.getMainLooper())
                }
            }
        }
    }

    private fun stopLiveLocationUpdates() {
        val listener = activeLocationListener ?: return
        activeLocationListener = null
        val lm = getApplication<Application>().getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        runCatching { lm.removeUpdates(listener) }
    }

    fun toggleContinuousWifiMapping() {
        if (_wifiAnalyzerState.value.isContinuousMapping) {
            wifiContinuousJob?.cancel()
            wifiContinuousJob = null
            stopLiveLocationUpdates()
            _wifiAnalyzerState.value = _wifiAnalyzerState.value.copy(isContinuousMapping = false)
            return
        }
        _wifiAnalyzerState.value = _wifiAnalyzerState.value.copy(isContinuousMapping = true)
        startLiveLocationUpdates()
        wifiContinuousJob = viewModelScope.launch {
            while (isActive) {
                runSingleWifiScan()
                delay(12_000L)
            }
        }
    }

    fun auditOpenWifiNetwork(ssid: String, bssid: String) {
        if (_wifiAnalyzerState.value.isAuditingOpenWifi) return
        viewModelScope.launch {
            _wifiAnalyzerState.value = _wifiAnalyzerState.value.copy(
                isAuditingOpenWifi = true,
                auditingBssid = bssid
            )
            val result = OpenWifiAuditEngine.auditOpenNetwork(
                context = getApplication(),
                ssid = ssid,
                bssid = bssid,
                currentConnectedBssid = _wifiInfo.value.bssid
            )
            val updatedPoints = wifiGeoStore.saveAuditResult(result)
            _wifiAnalyzerState.value = _wifiAnalyzerState.value.copy(
                isAuditingOpenWifi = false,
                auditingBssid = null,
                lastOpenAudit = result,
                mappedPoints = updatedPoints
            )
        }
    }

    fun clearWifiGeoMap() {
        wifiGeoStore.clear()
        _wifiAnalyzerState.value = _wifiAnalyzerState.value.copy(
            mappedPoints = emptyList(),
            routeTrack = emptyList(),
            lastOpenAudit = null
        )
    }

    fun exportWifiGeoJson(): String {
        val st = _wifiAnalyzerState.value
        return wifiGeoStore.exportGeoJson(st.mappedPoints, st.routeTrack)
    }

    fun exportWifiKml(): String {
        val st = _wifiAnalyzerState.value
        return wifiGeoStore.exportKml(st.mappedPoints, st.routeTrack)
    }

    fun syncWifiMapToArgos() {
        val state = _wifiAnalyzerState.value
        val pts = state.mappedPoints
        if (pts.isEmpty()) {
            _syncCaseStatus.value = "Nenhum ponto Wi-Fi mapeado ainda para enviar ao servidor."
            return
        }
        viewModelScope.launch {
            _syncCaseStatus.value = "Enviando Mapa Wi-Fi (${pts.size} APs) para o servidor Argos..."
            val res = ArgosBackendClient.saveWifiMapCase(
                settings = _settings.value,
                points = pts,
                currentLat = state.currentLatitude,
                currentLon = state.currentLongitude
            )
            _syncCaseStatus.value = res.fold(
                onSuccess = { it },
                onFailure = { "Erro ao salvar mapa Wi-Fi: ${it.message}" }
            )
        }
    }

    // --- Speed Test ---
    fun toggleSpeedTest() {
        if (_speedTestState.value.isRunning) {
            speedTestJob?.cancel()
            _speedTestState.value = _speedTestState.value.copy(
                isRunning = false,
                phase = "Teste interrompido"
            )
            return
        }
        speedTestJob = viewModelScope.launch {
            SpeedTestEngine.runSpeedTest().collect { state ->
                _speedTestState.value = state
            }
        }
    }

    // --- IP Recon (OSINT Público) ---
    fun onIpIntelTargetChange(value: String) { _ipIntelTarget.value = value }

    fun runIpIntel() {
        viewModelScope.launch {
            _isIpIntelLoading.value = true
            _ipIntelResult.value = IpIntelEngine.investigate(_ipIntelTarget.value)
            _isIpIntelLoading.value = false
        }
    }

    // --- DNS ---
    fun onDnsTargetChange(value: String) { _dnsTarget.value = value }

    fun runDnsLookup() {
        viewModelScope.launch {
            _isDnsLoading.value = true
            _dnsResult.value = DnsLookupEngine.lookup(_dnsTarget.value)
            _isDnsLoading.value = false
        }
    }

    // --- HTTP / TLS Audit ---
    fun onHttpTargetChange(value: String) { _httpTarget.value = value }

    fun runHttpAudit() {
        viewModelScope.launch {
            _isHttpLoading.value = true
            _httpResult.value = HttpTlsAuditEngine.audit(_httpTarget.value)
            _isHttpLoading.value = false
        }
    }

    // --- Wake-on-LAN ---
    fun onWolMacChange(value: String) { _wolMac.value = value }
    fun onWolBroadcastChange(value: String) { _wolBroadcast.value = value }

    fun sendWolPacket() {
        viewModelScope.launch {
            val result = WakeOnLanEngine.sendMagicPacket(_wolMac.value, _wolBroadcast.value)
            _wolStatus.value = result.fold(
                onSuccess = { true to it },
                onFailure = { false to (it.message ?: "Falha ao enviar Magic Packet") }
            )
        }
    }

    // --- Calculadoras CIDR / MAC ---
    fun onCidrInputChange(value: String) {
        _cidrInput.value = value
        _subnetResult.value = SubnetAndMacUtils.calculateSubnet(value)
    }

    fun onMacInputChange(value: String) {
        _macInput.value = value
        _macResult.value = SubnetAndMacUtils.analyzeMac(value)
    }

    // --- Deep-links ---
    fun openPortScanFor(ip: String) {
        _selectedHost.value = null
        _portTarget.value = ip
        _activeTab.value = MainTab.TOOLS
        _activeToolTab.value = ToolTab.HOST_RECON
        _activeHostReconSubTab.value = HostReconSubTab.PORTS
        if (_portScanProgress.value.isScanning) portScanJob?.cancel()
        _portScanProgress.value = PortScanProgress(isScanning = false)
        togglePortScan()
    }

    fun openPingFor(ip: String) {
        _selectedHost.value = null
        _pingTarget.value = ip
        _activeTab.value = MainTab.TOOLS
        _activeToolTab.value = ToolTab.DIAGNOSTICS
        _activeDiagnosticsSubTab.value = DiagnosticsSubTab.PING
        if (_isPinging.value) pingJob?.cancel()
        _isPinging.value = false
        togglePing()
    }

    fun openTracerouteFor(target: String) {
        _selectedHost.value = null
        _tracerouteTarget.value = target
        _activeTab.value = MainTab.TOOLS
        _activeToolTab.value = ToolTab.DIAGNOSTICS
        _activeDiagnosticsSubTab.value = DiagnosticsSubTab.TRACEROUTE
        if (_tracerouteProgress.value.isRunning) tracerouteJob?.cancel()
        _tracerouteProgress.value = TracerouteProgress(isRunning = false)
        toggleTraceroute()
    }

    fun openIpReconFor(ipOrDomain: String) {
        _selectedHost.value = null
        _ipIntelTarget.value = ipOrDomain
        _activeTab.value = MainTab.TOOLS
        _activeToolTab.value = ToolTab.HOST_RECON
        _activeHostReconSubTab.value = HostReconSubTab.IP_RECON
        runIpIntel()
    }

    fun openHttpAuditFor(target: String) {
        val openPorts = _selectedHost.value?.openPorts ?: emptyList()
        _selectedHost.value = null
        val url = if (443 in openPorts) "https://$target" else "http://$target"
        _httpTarget.value = url
        _activeTab.value = MainTab.TOOLS
        _activeToolTab.value = ToolTab.HOST_RECON
        _activeHostReconSubTab.value = HostReconSubTab.HTTP_TLS
        runHttpAudit()
    }

    fun openWolFor(mac: String) {
        _selectedHost.value = null
        _wolMac.value = mac
        _activeTab.value = MainTab.TOOLS
        _activeToolTab.value = ToolTab.LAN_UTILS
        _activeLanUtilsSubTab.value = LanUtilsSubTab.WOL
    }

    fun openMacLookupFor(mac: String) {
        _selectedHost.value = null
        onMacInputChange(mac)
        _activeTab.value = MainTab.TOOLS
        _activeToolTab.value = ToolTab.LAN_UTILS
        _activeLanUtilsSubTab.value = LanUtilsSubTab.CIDR_MAC
    }

    // --- Histórico e Ajustes ---
    fun deleteHistoryRecord(id: String) {
        _scanHistory.value = historyStore.deleteRecord(id)
    }

    fun clearHistory() {
        _scanHistory.value = historyStore.clearHistory()
    }

    fun updateProbeTimeout(timeoutMs: Int) {
        val updated = _settings.value.copy(probeTimeoutMs = timeoutMs)
        _settings.value = updated
        historyStore.saveSettings(updated)
    }

    fun updateAutoPublicIp(enabled: Boolean) {
        val updated = _settings.value.copy(autoFetchPublicIp = enabled)
        _settings.value = updated
        historyStore.saveSettings(updated)
        if (enabled) refreshNetworkInfo(fetchPublicIp = true)
    }

    fun updateDefaultPreset(preset: PortScanPreset) {
        val updated = _settings.value.copy(defaultPortPreset = preset)
        _settings.value = updated
        _portPreset.value = preset
        historyStore.saveSettings(updated)
    }

    // --- Fase 2: Conector Backend Argos + Cloudflare Access ---
    fun updateBackendConnectionSettings(
        serverUrl: String,
        apiToken: String,
        cfClientId: String,
        cfClientSecret: String
    ) {
        val updated = _settings.value.copy(
            serverUrl = serverUrl.trim().trimEnd('/'),
            apiToken = apiToken.trim(),
            cfAccessClientId = cfClientId.trim(),
            cfAccessClientSecret = cfClientSecret.trim()
        )
        _settings.value = updated
        historyStore.saveSettings(updated)
    }

    fun testBackendConnection() {
        viewModelScope.launch {
            _backendStatus.value = ArgosBackendStatus(isChecking = true)
            _backendStatus.value = ArgosBackendClient.testConnection(_settings.value)
        }
    }

    // --- Fase 2: Omni-Hunter & Dossiê IA ---
    fun onOmniQueryChange(query: String) {
        _omniQuery.value = query
    }

    fun runOmniHunter(queryOverride: String? = null) {
        val q = (queryOverride ?: _omniQuery.value).trim()
        if (queryOverride != null) _omniQuery.value = q
        viewModelScope.launch {
            val finalState = ArgosBackendClient.runOmniSearchWithPolling(
                settings = _settings.value,
                query = q,
                onStatusUpdate = { progress -> _omniState.value = progress }
            )
            _omniState.value = finalState
        }
    }

    fun requestOmniAiDossier() {
        val current = _omniState.value
        val cid = current.caseId
        val raw = current.rawDossierJson
        if (cid.isNullOrBlank() && raw == null) return

        viewModelScope.launch {
            _omniState.value = current.copy(isGeneratingAi = true, error = null)
            if (!cid.isNullOrBlank()) {
                val res = ArgosBackendClient.consolidateCaseReport(_settings.value, cid)
                res.fold(
                    onSuccess = { consolidated ->
                        _omniState.value = _omniState.value.copy(
                            isGeneratingAi = false,
                            consolidatedReport = consolidated,
                            aiBriefing = consolidated.executiveSummary,
                            aiRiskLevel = "${consolidated.riskLevel} (${consolidated.riskScore}/100)"
                        )
                    },
                    onFailure = { err ->
                        _omniState.value = _omniState.value.copy(
                            isGeneratingAi = false,
                            error = "Falha na consolidação IA: ${err.message}"
                        )
                    }
                )
            } else if (raw != null) {
                val (briefing, risk) = ArgosBackendClient.requestAiAssessment(_settings.value, raw)
                _omniState.value = _omniState.value.copy(
                    isGeneratingAi = false,
                    aiBriefing = briefing,
                    aiRiskLevel = risk
                )
            }
        }
    }

    fun openOmniHunterFor(entity: String) {
        _selectedHost.value = null
        _omniQuery.value = entity
        _activeTab.value = MainTab.INTEL
        _activeIntelSubTab.value = IntelSubTab.OMNI
        runOmniHunter(entity)
    }

    // --- BFF Thin-Client: Casos OSINT ---
    fun onCaseSearchQueryChange(query: String) {
        _caseSearchQuery.value = query
    }

    fun loadCases(queryOverride: String? = null) {
        val q = (queryOverride ?: _caseSearchQuery.value).trim()
        viewModelScope.launch {
            _isLoadingCases.value = true
            _caseActionMessage.value = null
            val res = ArgosBackendClient.fetchCases(_settings.value, query = q)
            _isLoadingCases.value = false
            res.fold(
                onSuccess = { _cases.value = it },
                onFailure = { _caseActionMessage.value = "Erro ao carregar casos: ${it.message}" }
            )
        }
    }

    fun openCase(caseId: String) {
        viewModelScope.launch {
            _isLoadingCaseDetail.value = true
            _caseActionMessage.value = null
            _caseGraph.value = null
            val res = ArgosBackendClient.fetchCaseDetail(_settings.value, caseId)
            _isLoadingCaseDetail.value = false
            res.fold(
                onSuccess = {
                    _selectedCase.value = it
                    loadCaseGraph(caseId)
                },
                onFailure = { _caseActionMessage.value = "Erro ao abrir caso: ${it.message}" }
            )
        }
    }

    fun closeCaseDetail() {
        _selectedCase.value = null
        _caseGraph.value = null
    }

    fun loadCaseGraph(caseId: String) {
        viewModelScope.launch {
            _isLoadingCaseGraph.value = true
            val res = ArgosBackendClient.fetchCaseGraph(_settings.value, caseId)
            _isLoadingCaseGraph.value = false
            res.onSuccess { _caseGraph.value = it }
        }
    }

    fun saveCaseNotes(caseId: String, notes: String, addPivot: String? = null) {
        viewModelScope.launch {
            _caseActionMessage.value = "Salvando notas no servidor..."
            val res = ArgosBackendClient.updateCaseNotes(_settings.value, caseId, notes, addPivot)
            res.fold(
                onSuccess = { updated ->
                    _selectedCase.value = updated
                    _caseActionMessage.value = "Notas atualizadas no PostgreSQL."
                },
                onFailure = { _caseActionMessage.value = "Falha ao salvar notas: ${it.message}" }
            )
        }
    }

    fun consolidateSelectedCase() {
        val current = _selectedCase.value ?: return
        viewModelScope.launch {
            _isConsolidatingCase.value = true
            _caseActionMessage.value = "Consolidando dossiê com IA no servidor..."
            val res = ArgosBackendClient.consolidateCaseReport(_settings.value, current.id)
            _isConsolidatingCase.value = false
            res.fold(
                onSuccess = { report ->
                    _selectedCase.value = current.copy(aiReport = report)
                    _cases.value = _cases.value.map {
                        if (it.id == current.id) it.copy(hasAiReport = true, riskLevel = report.riskLevel) else it
                    }
                    _caseActionMessage.value = "Relatório consolidado (${report.riskLevel} • ${report.riskScore}/100)."
                },
                onFailure = { _caseActionMessage.value = "Erro na consolidação IA: ${it.message}" }
            )
        }
    }

    fun deleteSelectedCase(caseId: String) {
        viewModelScope.launch {
            val res = ArgosBackendClient.deleteCase(_settings.value, caseId)
            res.fold(
                onSuccess = {
                    _cases.value = _cases.value.filterNot { it.id == caseId }
                    if (_selectedCase.value?.id == caseId) _selectedCase.value = null
                    _caseActionMessage.value = "Caso removido do servidor."
                },
                onFailure = { _caseActionMessage.value = "Erro ao excluir caso: ${it.message}" }
            )
        }
    }

    fun exportSelectedCaseReport(caseId: String, onReady: (String) -> Unit) {
        viewModelScope.launch {
            _caseActionMessage.value = "Gerando relatório Markdown no servidor..."
            val res = ArgosBackendClient.exportCaseReport(_settings.value, caseId, format = "md")
            res.fold(
                onSuccess = { md ->
                    _caseActionMessage.value = null
                    onReady(md)
                },
                onFailure = { _caseActionMessage.value = "Erro ao exportar: ${it.message}" }
            )
        }
    }

    // --- BFF Thin-Client: Instagram Scan & Chat IA ---
    fun onInstagramUsernameChange(username: String) {
        _instagramUsername.value = username
    }

    fun toggleIgStories() { _igWithStories.value = !_igWithStories.value }
    fun toggleIgHighlights() { _igWithHighlights.value = !_igWithHighlights.value }
    fun toggleIgTagged() { _igWithTagged.value = !_igWithTagged.value }
    fun toggleIgComments() { _igWithComments.value = !_igWithComments.value }

    fun startInstagramScan(maxPosts: Int = 15) {
        val target = _instagramUsername.value.trim()
        viewModelScope.launch {
            _instagramChatMessages.value = emptyList()
            val finalState = ArgosBackendClient.runInstagramScanWithPolling(
                settings = _settings.value,
                username = target,
                maxPosts = maxPosts,
                withStories = _igWithStories.value,
                withHighlights = _igWithHighlights.value,
                withTagged = _igWithTagged.value,
                withComments = _igWithComments.value,
                onStatusUpdate = { progress -> _instagramScan.value = progress }
            )
            _instagramScan.value = finalState
            if (finalState.reportId != null) {
                loadInstagramReports()
            }
        }
    }

    fun loadInstagramReports() {
        viewModelScope.launch {
            _isLoadingInstagramReports.value = true
            val res = ArgosBackendClient.fetchInstagramReports(_settings.value)
            _isLoadingInstagramReports.value = false
            res.onSuccess { _instagramReports.value = it }
        }
    }

    fun selectInstagramReport(reportId: String) {
        viewModelScope.launch {
            _instagramChatMessages.value = emptyList()
            _instagramScan.value = InstagramScanState(isRunning = true, statusLabel = "Carregando resumo #$reportId...")
            val res = ArgosBackendClient.fetchInstagramReportDetail(_settings.value, reportId)
            res.fold(
                onSuccess = { sum ->
                    _instagramUsername.value = sum.username
                    _instagramScan.value = InstagramScanState(
                        isRunning = false,
                        username = sum.username,
                        statusLabel = "Relatório carregado",
                        reportId = sum.id.ifBlank { reportId },
                        summary = sum,
                        aiDiagnosis = sum.aiSummary
                    )
                },
                onFailure = { err ->
                    _instagramScan.value = InstagramScanState(error = "Erro ao carregar relatório: ${err.message}")
                }
            )
        }
    }

    fun runInstagramAiDiagnose() {
        val current = _instagramScan.value
        val rid = current.reportId ?: current.summary?.id?.ifBlank { null } ?: return
        viewModelScope.launch {
            _instagramScan.value = current.copy(isGeneratingAi = true, error = null)
            val res = ArgosBackendClient.requestInstagramAiDiagnose(_settings.value, rid)
            res.fold(
                onSuccess = { diag ->
                    _instagramScan.value = _instagramScan.value.copy(isGeneratingAi = false, aiDiagnosis = diag)
                },
                onFailure = { err ->
                    _instagramScan.value = _instagramScan.value.copy(
                        isGeneratingAi = false,
                        error = "Erro no diagnóstico IA: ${err.message}"
                    )
                }
            )
        }
    }

    fun sendInstagramChatMessage(message: String) {
        val clean = message.trim()
        val current = _instagramScan.value
        val rid = current.reportId ?: current.summary?.id?.ifBlank { null } ?: return
        if (clean.isBlank() || _isSendingInstagramChat.value) return

        val prevHistory = _instagramChatMessages.value
        val updatedHistory = prevHistory + AiChatMessage(role = "user", content = clean)
        _instagramChatMessages.value = updatedHistory

        viewModelScope.launch {
            _isSendingInstagramChat.value = true
            val res = ArgosBackendClient.sendInstagramAiChat(
                settings = _settings.value,
                reportId = rid,
                message = clean,
                history = prevHistory
            )
            _isSendingInstagramChat.value = false
            res.fold(
                onSuccess = { reply ->
                    _instagramChatMessages.value = _instagramChatMessages.value + AiChatMessage(role = "assistant", content = reply)
                },
                onFailure = { err ->
                    _instagramChatMessages.value = _instagramChatMessages.value + AiChatMessage(
                        role = "assistant",
                        content = "Erro ao consultar IA: ${err.message}"
                    )
                }
            )
        }
    }

    // --- Fase 2: Enriquecimento 1-toque & Persistência de Casos ---
    fun syncCurrentLanScanToBackend() {
        val info = _wifiInfo.value
        val hosts = _lanScanProgress.value.hosts
        if (hosts.isEmpty()) return
        viewModelScope.launch {
            _syncCaseStatus.value = "Enviando captura LAN para o PostgreSQL do Argos..."
            val res = ArgosBackendClient.saveLanScanOrHostCase(
                settings = _settings.value,
                title = "LAN Scan: ${info.ssid} (${hosts.size} hosts)",
                ssid = info.ssid,
                subnetCidr = info.subnetCidr ?: (info.localIp ?: ""),
                hosts = hosts
            )
            _syncCaseStatus.value = res.fold(
                onSuccess = { it },
                onFailure = { "Erro ao sincronizar: ${it.message}" }
            )
        }
    }

    fun syncSingleHostToBackend(host: DiscoveredHost) {
        val info = _wifiInfo.value
        viewModelScope.launch {
            _syncCaseStatus.value = "Salvando host ${host.ip} no servidor Argos..."
            val res = ArgosBackendClient.saveLanScanOrHostCase(
                settings = _settings.value,
                title = "Host Recon: ${host.displayName} (${host.ip})",
                ssid = info.ssid,
                subnetCidr = info.subnetCidr ?: host.ip,
                hosts = listOf(host),
                notes = "Host exportado via 1-toque do Argos Android"
            )
            _syncCaseStatus.value = res.fold(
                onSuccess = { it },
                onFailure = { "Erro ao salvar host: ${it.message}" }
            )
        }
    }

    // --- Fase 2: Share-to-Forensics (Android ACTION_SEND e Seletor de Arquivo) ---
    fun handleSharedFileUri(uri: Uri) {
        _activeTab.value = MainTab.INTEL
        _activeIntelSubTab.value = IntelSubTab.LAB
        _selectedLabTool.value = QuickOsintTool.FILE_FORENSICS
        viewModelScope.launch {
            val app = getApplication<Application>()
            val filename = resolveFileName(app, uri) ?: "artefato_compartilhado.bin"
            _forensicsState.value = ForensicsArtifactState(
                isRunning = true,
                filename = filename
            )
            val bytes = runCatching {
                app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()

            if (bytes == null || bytes.isEmpty()) {
                _forensicsState.value = ForensicsArtifactState(
                    filename = filename,
                    error = "Não foi possível ler os bytes do arquivo selecionado."
                )
                return@launch
            }
            _forensicsState.value = ArgosBackendClient.uploadFileForForensics(
                settings = _settings.value,
                filename = filename,
                fileBytes = bytes
            )
        }
    }

    fun handleSharedTextForOmni(sharedText: String) {
        val clean = sharedText.trim()
        if (clean.isBlank()) return
        _activeTab.value = MainTab.INTEL
        _activeIntelSubTab.value = IntelSubTab.OMNI
        runOmniHunter(clean)
    }

    private fun resolveFileName(app: Application, uri: Uri): String? {
        return runCatching {
            app.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) {
                    cursor.getString(nameIndex)
                } else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    // --- Fase 2 (Pilar 3): Modo Sentinela em Background (WorkManager) ---
    fun updateSentinelMode(enabled: Boolean, intervalMinutes: Int = _settings.value.sentinelIntervalMinutes) {
        val updated = _settings.value.copy(
            sentinelEnabled = enabled,
            sentinelIntervalMinutes = intervalMinutes.coerceIn(15, 360)
        )
        _settings.value = updated
        historyStore.saveSettings(updated)
        SentinelScanWorker.scheduleOrCancel(
            context = getApplication(),
            enabled = updated.sentinelEnabled,
            intervalMinutes = updated.sentinelIntervalMinutes
        )
    }

    // --- Fase 2 (Pilar 3): Comparativo (Diff) no Histórico ---
    fun computeHistoryDiff(older: SavedScanRecord, newer: SavedScanRecord) {
        val oldByKey = older.hosts.associateBy { it.overrideKey }
        val newByKey = newer.hosts.associateBy { it.overrideKey }

        val added = newer.hosts.filter { it.overrideKey !in oldByKey }
        val removed = older.hosts.filter { it.overrideKey !in newByKey }
        val portChanged = mutableListOf<Triple<DiscoveredHost, List<Int>, List<Int>>>()

        newer.hosts.forEach { nh ->
            val oh = oldByKey[nh.overrideKey]
            if (oh != null && oh.openPorts.toSet() != nh.openPorts.toSet()) {
                portChanged.add(Triple(nh, oh.openPorts, nh.openPorts))
            }
        }

        _diffReport.value = ScanDiffReport(
            baseRecord = older,
            targetRecord = newer,
            addedHosts = added,
            removedHosts = removed,
            portChangedHosts = portChanged
        )
    }

    fun clearHistoryDiff() {
        _diffReport.value = null
    }

    // --- BFF Thin-Client: Multi-Rede 360° ---
    fun onMultiSearchQueryChange(query: String) {
        _multiSearchState.value = _multiSearchState.value.copy(query = query)
    }

    fun setMultiSearchMode(mode: String) {
        _multiSearchState.value = _multiSearchState.value.copy(searchMode = mode)
    }

    fun toggleMultiSearchPlatform(platform: String) {
        val current = _multiSearchState.value.selectedPlatforms.toMutableSet()
        if (platform in current) {
            if (current.size > 1) current.remove(platform)
        } else {
            current.add(platform)
        }
        _multiSearchState.value = _multiSearchState.value.copy(selectedPlatforms = current)
    }

    fun runMultiSearch() {
        val state = _multiSearchState.value
        val q = state.query.trim()
        if (q.isBlank() || state.isRunning) return
        viewModelScope.launch {
            _multiSearchState.value = state.copy(
                isRunning = true,
                statusLabel = "Iniciando coleta Multi-Rede...",
                error = null,
                aiAudit = null
            )
            val res = ArgosBackendClient.runMultiSearchWithPolling(
                settings = _settings.value,
                query = q,
                searchMode = state.searchMode,
                platforms = state.selectedPlatforms.toList(),
                onProgress = { msg ->
                    _multiSearchState.value = _multiSearchState.value.copy(statusLabel = msg)
                }
            )
            res.fold(
                onSuccess = { summary ->
                    _multiSearchState.value = _multiSearchState.value.copy(
                        isRunning = false,
                        statusLabel = "Busca concluída (${summary.totalItems} itens)",
                        summary = summary
                    )
                    loadMultiSearchRuns()
                },
                onFailure = { err ->
                    _multiSearchState.value = _multiSearchState.value.copy(
                        isRunning = false,
                        statusLabel = "Erro",
                        error = err.message ?: "Falha na busca Multi-Rede"
                    )
                }
            )
        }
    }

    fun loadMultiSearchRuns() {
        viewModelScope.launch {
            _isLoadingMultiRuns.value = true
            val res = ArgosBackendClient.fetchMultiSearchRuns(_settings.value, limit = 15)
            _isLoadingMultiRuns.value = false
            res.onSuccess { _multiSearchRuns.value = it }
        }
    }

    fun openMultiSearchRun(searchId: String) {
        viewModelScope.launch {
            _multiSearchState.value = _multiSearchState.value.copy(
                isRunning = true,
                statusLabel = "Carregando busca $searchId...",
                error = null,
                aiAudit = null
            )
            val res = ArgosBackendClient.fetchMultiSearchRunDetail(_settings.value, searchId)
            res.fold(
                onSuccess = { summary ->
                    _multiSearchState.value = _multiSearchState.value.copy(
                        isRunning = false,
                        query = summary.query,
                        searchMode = summary.searchMode,
                        statusLabel = "${summary.totalItems} itens carregados",
                        summary = summary
                    )
                },
                onFailure = { err ->
                    _multiSearchState.value = _multiSearchState.value.copy(
                        isRunning = false,
                        error = err.message ?: "Erro ao abrir busca"
                    )
                }
            )
        }
    }

    fun runMultiSearchAiAudit() {
        val searchId = _multiSearchState.value.summary?.searchId?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            _multiSearchState.value = _multiSearchState.value.copy(isAuditing = true, error = null)
            val res = ArgosBackendClient.requestMultiSearchAiAudit(_settings.value, searchId)
            res.fold(
                onSuccess = { audit ->
                    _multiSearchState.value = _multiSearchState.value.copy(isAuditing = false, aiAudit = audit)
                },
                onFailure = { err ->
                    _multiSearchState.value = _multiSearchState.value.copy(
                        isAuditing = false,
                        error = "Erro na Auditoria IA 360°: ${err.message}"
                    )
                }
            )
        }
    }

    // --- BFF Thin-Client: OSINT Lab & Chaves BYOK ---
    fun selectLabTool(tool: QuickOsintTool) {
        _selectedLabTool.value = tool
        _labResult.value = null
    }

    fun onLabInputChange(value: String) {
        _labInput.value = value
    }

    fun runLabTool() {
        val tool = _selectedLabTool.value
        val input = _labInput.value.trim()
        if (tool == QuickOsintTool.FILE_FORENSICS) return
        if (input.isBlank() || _isRunningLab.value) return
        viewModelScope.launch {
            _isRunningLab.value = true
            val res = ArgosBackendClient.runQuickOsintTool(_settings.value, tool, input)
            _isRunningLab.value = false
            _labResult.value = res.fold(
                onSuccess = { it },
                onFailure = { err ->
                    QuickOsintResult(
                        tool = tool,
                        target = input,
                        title = "Erro na consulta",
                        riskLevel = "HIGH",
                        error = err.message ?: "Falha de comunicação com servidor"
                    )
                }
            )
        }
    }

    fun loadServerKeys() {
        viewModelScope.launch {
            _isLoadingServerKeys.value = true
            val res = ArgosBackendClient.fetchServerKeys(_settings.value)
            _isLoadingServerKeys.value = false
            res.onSuccess { _serverKeys.value = it }
        }
    }

    fun saveServerKey(keyName: String, value: String) {
        viewModelScope.launch {
            _isLoadingServerKeys.value = true
            val res = ArgosBackendClient.saveServerKey(_settings.value, keyName, value)
            _isLoadingServerKeys.value = false
            res.onSuccess { _serverKeys.value = it }
        }
    }
}
