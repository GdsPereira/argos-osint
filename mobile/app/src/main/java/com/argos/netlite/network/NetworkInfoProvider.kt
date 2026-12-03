package com.argos.netlite.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.argos.netlite.model.WifiNetworkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.URL

class NetworkInfoProvider(private val context: Context) {

    fun hasWifiLocationPermissions(): Boolean {
        val fineLocation = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val nearbyWifi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return fineLocation || nearbyWifi
    }

    @Suppress("DEPRECATION")
    fun getCurrentNetworkInfo(): WifiNetworkInfo {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return WifiNetworkInfo()
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val hasPerm = hasWifiLocationPermissions()

        val activeNetwork = cm.activeNetwork ?: return WifiNetworkInfo(hasLocationPermission = hasPerm)
        val caps = cm.getNetworkCapabilities(activeNetwork)
            ?: return WifiNetworkInfo(hasLocationPermission = hasPerm)
        val linkProps = cm.getLinkProperties(activeNetwork)

        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isConnected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) || isWifi

        // Extrai IPv4 e prefixLength da interface ativa
        val ipv4Link = linkProps?.linkAddresses?.firstOrNull { addr ->
            addr.address is Inet4Address && !addr.address.isLoopbackAddress
        }
        val localIp = ipv4Link?.address?.hostAddress
        val prefixLength = ipv4Link?.prefixLength ?: 24
        val maskStr = SubnetAndMacUtils.prefixToMaskString(prefixLength)
        val subnetInfo = localIp?.let { SubnetAndMacUtils.calculateSubnet("$it/$prefixLength") }

        // Gateway padrão IPv4
        val gatewayIp = linkProps?.routes
            ?.firstOrNull { route ->
                route.isDefaultRoute && route.gateway is Inet4Address
            }
            ?.gateway
            ?.hostAddress
            ?: linkProps?.routes
                ?.firstOrNull { route ->
                    route.gateway is Inet4Address && !route.gateway!!.isAnyLocalAddress
                }
                ?.gateway
                ?.hostAddress

        val dnsServers = linkProps?.dnsServers
            ?.mapNotNull { it.hostAddress }
            ?.distinct()
            ?: emptyList()

        // Metadados Wi-Fi (API 31+ transportInfo com fallback connectionInfo)
        var rawWifiInfo: WifiInfo? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            rawWifiInfo = caps.transportInfo as? WifiInfo
        }
        if (rawWifiInfo == null && isWifi) {
            rawWifiInfo = wm?.connectionInfo
        }

        var ssid = rawWifiInfo?.ssid?.trim()?.removeSurrounding("\"") ?: ""
        val needsLocationForSsid = isWifi && (ssid.isBlank() || ssid.equals("<unknown ssid>", ignoreCase = true))
        if (needsLocationForSsid) {
            ssid = if (hasPerm) "Wi-Fi Conectado" else "SSID oculto (permitir localização)"
        } else if (!isWifi) {
            ssid = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Dados Móveis (Sem LAN Wi-Fi)"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Rede Ativa"
            }
        }

        val bssid = rawWifiInfo?.bssid?.takeIf {
            it.isNotBlank() && it != "02:00:00:00:00:00"
        }?.uppercase()

        val rssi = rawWifiInfo?.rssi?.takeIf { it > -127 && it < 0 }
        val signalPercent = rssi?.let {
            WifiManager.calculateSignalLevel(it, 101).coerceIn(0, 100)
        }
        val linkSpeed = rawWifiInfo?.linkSpeed?.takeIf { it > 0 }
        val frequency = rawWifiInfo?.frequency?.takeIf { it > 0 }

        return WifiNetworkInfo(
            isConnected = isConnected,
            isWifi = isWifi,
            ssid = ssid,
            bssid = bssid,
            hasLocationPermission = hasPerm,
            needsLocationForSsid = needsLocationForSsid,
            localIp = localIp,
            prefixLength = prefixLength,
            subnetMask = maskStr,
            subnetCidr = subnetInfo?.cidr,
            gatewayIp = gatewayIp,
            dnsServers = dnsServers,
            rssiDbm = rssi,
            signalPercent = signalPercent,
            linkSpeedMbps = linkSpeed,
            frequencyMhz = frequency
        )
    }

    suspend fun fetchPublicIpInfo(): Triple<String?, String?, String?> = withContext(Dispatchers.IO) {
        // Fonte primária: ipwho.is (retorna IP público, ISP/ASN e cidade/país)
        runCatching {
            val jsonStr = httpGetText("https://ipwho.is/", timeoutMs = 3500)
            val json = JSONObject(jsonStr)
            if (json.optBoolean("success", true)) {
                val ip = json.optString("ip").takeIf { it.isNotBlank() }
                val conn = json.optJSONObject("connection")
                val isp = conn?.optString("isp")?.takeIf { it.isNotBlank() }
                    ?: conn?.optString("org")?.takeIf { it.isNotBlank() }
                val asn = conn?.optInt("asn", 0)?.takeIf { it > 0 }
                val ispLabel = when {
                    isp != null && asn != null -> "$isp (AS$asn)"
                    isp != null -> isp
                    asn != null -> "AS$asn"
                    else -> null
                }
                val city = json.optString("city").takeIf { it.isNotBlank() }
                val country = json.optString("country_code").takeIf { it.isNotBlank() }
                    ?: json.optString("country").takeIf { it.isNotBlank() }
                val loc = listOfNotNull(city, country).joinToString(", ").ifBlank { null }
                if (ip != null) {
                    return@withContext Triple(ip, ispLabel, loc)
                }
            }
        }

        // Fallback leve: ipify
        runCatching {
            val jsonStr = httpGetText("https://api.ipify.org?format=json", timeoutMs = 3000)
            val ip = JSONObject(jsonStr).optString("ip").takeIf { it.isNotBlank() }
            if (ip != null) {
                return@withContext Triple(ip, null, null)
            }
        }

        Triple(null, null, null)
    }

    private fun httpGetText(urlStr: String, timeoutMs: Int): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "Argos/2.0")
            setRequestProperty("Accept", "application/json")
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
