package com.argos.netlite.network

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import com.argos.netlite.model.WifiAccessPoint
import com.argos.netlite.model.WifiAnalyzerState
import com.argos.netlite.model.WifiChannelStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object WifiAnalyzerEngine {

    fun frequencyToChannelAndBand(freqMhz: Int): Pair<Int, String> {
        return when {
            freqMhz == 2484 -> 14 to "2.4 GHz"
            freqMhz in 2412..2472 -> ((freqMhz - 2407) / 5) to "2.4 GHz"
            freqMhz in 5160..5885 -> ((freqMhz - 5000) / 5) to "5 GHz"
            freqMhz in 5955..7115 -> ((freqMhz - 5950) / 5) to "6 GHz"
            else -> 0 to "Outro"
        }
    }

    fun parseSecurityCapabilities(capabilities: String): Pair<String, Boolean> {
        val caps = capabilities.uppercase(Locale.ROOT)
        val hasSae = "SAE" in caps || "WPA3" in caps
        val hasPsk = "PSK" in caps || "WPA2" in caps || "RSN" in caps
        return when {
            hasSae && hasPsk -> "WPA2/WPA3" to false
            hasSae -> "WPA3" to false
            "WPA2" in caps || "RSN" in caps -> "WPA2" to false
            "WPA" in caps -> "WPA" to false
            "WEP" in caps -> "WEP (Fraco)" to false
            "EAP" in caps -> "Enterprise (802.1X)" to false
            else -> "ABERTA (Sem Senha)" to true
        }
    }

    fun computeChannelRecommendations(aps: List<WifiAccessPoint>): Pair<Int?, Int?> {
        val aps24 = aps.filter { it.band == "2.4 GHz" }
        val candidates24 = listOf(1, 6, 11)
        val best24 = candidates24.minByOrNull { ch ->
            aps24.sumOf { ap ->
                val dist = abs(ap.channel - ch)
                if (dist <= 2) {
                    val weight = (ap.rssiDbm + 100).coerceIn(5, 80)
                    weight * (3 - dist)
                } else {
                    0
                }
            }
        }

        val aps5 = aps.filter { it.band == "5 GHz" }
        val candidates5 = listOf(36, 40, 44, 48, 149, 153, 157, 161)
        val best5 = candidates5.minByOrNull { ch ->
            aps5.sumOf { ap ->
                if (ap.channel == ch) (ap.rssiDbm + 100).coerceIn(5, 80) * 2
                else if (abs(ap.channel - ch) <= 4) 15
                else 0
            }
        }

        return best24 to best5
    }

    @Suppress("DEPRECATION")
    suspend fun scanNearbyNetworks(
        context: Context,
        hasPermission: Boolean,
        currentBssid: String?
    ): WifiAnalyzerState = withContext(Dispatchers.IO) {
        if (!hasPermission) {
            return@withContext WifiAnalyzerState(
                isLoading = false,
                hasPermission = false,
                note = "Conceda permissão de Localização / Dispositivos Próximos para ler os roteadores Wi-Fi ao redor."
            )
        }

        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return@withContext WifiAnalyzerState(
                isLoading = false,
                hasPermission = true,
                note = "Serviço Wi-Fi indisponível neste dispositivo."
            )

        // Android 9+ limita startScan() em segundo plano/foreground; sempre lemos scanResults mesmo se throttled.
        val scanStarted = runCatching { wm.startScan() }.getOrDefault(false)
        val results = runCatching { wm.scanResults }.getOrDefault(emptyList())

        val normalizedCurrentBssid = currentBssid?.uppercase(Locale.ROOT)
        val aps = results.map { sr ->
            val ssid = extractSsid(sr)
            val bssid = (sr.BSSID ?: "").uppercase(Locale.ROOT)
            val (channel, band) = frequencyToChannelAndBand(sr.frequency)
            val (secLabel, isOpen) = parseSecurityCapabilities(sr.capabilities ?: "")
            val widthMhz = when (sr.channelWidth) {
                ScanResult.CHANNEL_WIDTH_20MHZ -> 20
                ScanResult.CHANNEL_WIDTH_40MHZ -> 40
                ScanResult.CHANNEL_WIDTH_80MHZ -> 80
                ScanResult.CHANNEL_WIDTH_160MHZ -> 160
                else -> 20
            }
            WifiAccessPoint(
                ssid = ssid,
                bssid = bssid,
                rssiDbm = sr.level,
                signalPercent = WifiManager.calculateSignalLevel(sr.level, 101).coerceIn(0, 100),
                frequencyMhz = sr.frequency,
                channel = channel,
                band = band,
                channelWidthMhz = widthMhz,
                securityType = secLabel,
                isOpen = isOpen,
                vendor = OuiDatabase.lookupVendor(bssid),
                isCurrentAp = normalizedCurrentBssid != null && bssid == normalizedCurrentBssid
            )
        }.sortedByDescending { it.rssiDbm }

        val stats24 = (1..13).map { ch ->
            val onCh = aps.filter { it.band == "2.4 GHz" && it.channel == ch }
            WifiChannelStat(
                channel = ch,
                band = "2.4 GHz",
                apCount = onCh.size,
                strongestDbm = onCh.maxOfOrNull { it.rssiDbm } ?: -100
            )
        }

        val stats5 = listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 149, 153, 157, 161, 165).map { ch ->
            val onCh = aps.filter { it.band == "5 GHz" && it.channel == ch }
            WifiChannelStat(
                channel = ch,
                band = "5 GHz",
                apCount = onCh.size,
                strongestDbm = onCh.maxOfOrNull { it.rssiDbm } ?: -100
            )
        }.filter { it.apCount > 0 || it.channel in listOf(36, 40, 44, 48, 149, 153, 157, 161) }

        val (best24, best5) = computeChannelRecommendations(aps)
        val evilTwinSsids = detectEvilTwinSsids(aps)
        val location = readBestLocation(context)

        WifiAnalyzerState(
            isLoading = false,
            hasPermission = true,
            accessPoints = aps,
            channelStats24 = stats24,
            channelStats5 = stats5,
            recommendedChannel24 = best24,
            recommendedChannel5 = best5,
            openNetworksCount = aps.count { it.isOpen },
            lastUpdatedMs = System.currentTimeMillis(),
            currentLatitude = location?.latitude,
            currentLongitude = location?.longitude,
            locationAccuracyMeters = location?.accuracy,
            evilTwinSsids = evilTwinSsids,
            note = when {
                aps.isEmpty() -> "Nenhuma rede Wi-Fi retornada pelo sistema. Verifique se o GPS/Localização do aparelho está ligado."
                location == null -> "Wi-Fi escaneado, mas GPS sem fix recente. Ative a Localização para plotar coordenadas no mapa."
                !scanStarted -> "Exibindo último cache Wi-Fi do Android (limite de throttle do sistema)."
                else -> null
            }
        )
    }

    /**
     * Detecta possíveis ataques Evil Twin: mesmo SSID visível transmitido com rede Aberta/WEP
     * em paralelo a um BSSID seguro (WPA2/WPA3) ou com perfis conflitantes de segurança.
     */
    fun detectEvilTwinSsids(aps: List<WifiAccessPoint>): Set<String> {
        val grouped = aps
            .filter { it.ssid != "<SSID Oculto>" && it.ssid.isNotBlank() }
            .groupBy { it.ssid }

        val suspicious = mutableSetOf<String>()
        for ((ssid, list) in grouped) {
            if (list.size < 2) continue
            val hasOpenOrWep = list.any { it.isOpen || it.securityType.contains("WEP", ignoreCase = true) }
            val hasStrongCrypto = list.any { !it.isOpen && (it.securityType.contains("WPA2") || it.securityType.contains("WPA3") || it.securityType.contains("Enterprise")) }
            if (hasOpenOrWep && hasStrongCrypto) {
                suspicious.add(ssid)
            }
        }
        return suspicious
    }

    /** Distância em metros entre duas coordenadas (fórmula de Haversine). */
    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    /** Distância estimada via Free-Space Path Loss (FSPL), limitada a 1..120m para o radar. */
    fun estimateDistanceMeters(rssiDbm: Int, frequencyMhz: Int): Double {
        val freq = frequencyMhz.coerceAtLeast(2400).toDouble()
        val exp = (27.55 - (20.0 * log10(freq)) + abs(rssiDbm.toDouble())) / 20.0
        return 10.0.pow(exp).coerceIn(1.0, 120.0)
    }

    @SuppressLint("MissingPermission")
    private fun readBestLocation(context: Context): Location? {
        val lm = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        val now = System.currentTimeMillis()
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            val isBest = when {
                best == null -> true
                (now - loc.time) < 120_000L && (now - best!!.time) > 120_000L -> true
                loc.accuracy < best!!.accuracy && abs(loc.time - best!!.time) < 60_000L -> true
                loc.time > best!!.time + 30_000L -> true
                else -> false
            }
            if (isBest) best = loc
        }
        return best
    }

    @Suppress("DEPRECATION")
    private fun extractSsid(sr: ScanResult): String {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sr.wifiSsid?.toString()?.removeSurrounding("\"") ?: sr.SSID
        } else {
            sr.SSID
        }
        return raw?.trim()?.ifBlank { "<SSID Oculto>" } ?: "<SSID Oculto>"
    }
}
