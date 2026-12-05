package com.argos.netlite.data

import android.content.Context
import com.argos.netlite.model.GeoRoutePoint
import com.argos.netlite.model.GeoWifiPoint
import com.argos.netlite.model.OpenWifiAuditResult
import com.argos.netlite.model.WifiAccessPoint
import com.argos.netlite.network.WifiAnalyzerEngine
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class WifiGeoStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadPoints(): List<GeoWifiPoint> {
        val raw = prefs.getString(KEY_POINTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<GeoWifiPoint>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val bssid = obj.optString("bssid").trim().uppercase(Locale.ROOT)
                if (bssid.isBlank()) continue
                list.add(
                    GeoWifiPoint(
                        bssid = bssid,
                        ssid = obj.optString("ssid", "<SSID Oculto>"),
                        rssiDbm = obj.optInt("rssi_dbm", -90),
                        channel = obj.optInt("channel", 0),
                        band = obj.optString("band", "2.4 GHz"),
                        securityType = obj.optString("security_type", ""),
                        isOpen = obj.optBoolean("is_open", false),
                        vendor = obj.optString("vendor").ifBlank { null },
                        latitude = if (obj.has("latitude") && !obj.isNull("latitude")) obj.optDouble("latitude") else null,
                        longitude = if (obj.has("longitude") && !obj.isNull("longitude")) obj.optDouble("longitude") else null,
                        accuracyMeters = if (obj.has("accuracy_m") && !obj.isNull("accuracy_m")) obj.optDouble("accuracy_m").toFloat() else null,
                        firstSeenMs = obj.optLong("first_seen_ms", System.currentTimeMillis()),
                        lastSeenMs = obj.optLong("last_seen_ms", System.currentTimeMillis()),
                        seenCount = obj.optInt("seen_count", 1).coerceAtLeast(1),
                        isEvilTwinSuspect = obj.optBoolean("evil_twin", false),
                        auditBadge = obj.optString("audit_badge").ifBlank { null },
                        auditRiskScore = if (obj.has("audit_score") && !obj.isNull("audit_score")) obj.optInt("audit_score") else null,
                        auditSummary = obj.optString("audit_summary").ifBlank { null }
                    )
                )
            }
            list.sortedByDescending { it.lastSeenMs }
        }.getOrDefault(emptyList())
    }

    fun loadRouteTrack(): List<GeoRoutePoint> {
        val raw = prefs.getString(KEY_ROUTE, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        GeoRoutePoint(
                            latitude = o.optDouble("lat"),
                            longitude = o.optDouble("lon"),
                            timestampMs = o.optLong("ts")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun appendRoutePoint(lat: Double, lon: Double): List<GeoRoutePoint> {
        val current = loadRouteTrack().toMutableList()
        val last = current.lastOrNull()
        if (last != null && WifiAnalyzerEngine.haversineMeters(last.latitude, last.longitude, lat, lon) < 4.0) {
            return current
        }
        current.add(GeoRoutePoint(lat, lon, System.currentTimeMillis()))
        val trimmed = if (current.size > MAX_ROUTE_POINTS) current.takeLast(MAX_ROUTE_POINTS) else current
        val arr = JSONArray()
        trimmed.forEach { pt ->
            arr.put(JSONObject().apply {
                put("lat", pt.latitude)
                put("lon", pt.longitude)
                put("ts", pt.timestampMs)
            })
        }
        prefs.edit().putString(KEY_ROUTE, arr.toString()).apply()
        return trimmed
    }

    fun mergeScan(
        aps: List<WifiAccessPoint>,
        lat: Double?,
        lon: Double?,
        accuracy: Float?,
        evilTwinSsids: Set<String>
    ): List<GeoWifiPoint> {
        val now = System.currentTimeMillis()
        val byBssid = LinkedHashMap<String, GeoWifiPoint>()
        loadPoints().forEach { pt -> byBssid[pt.bssid.uppercase(Locale.ROOT)] = pt }

        aps.forEach { ap ->
            val key = ap.bssid.trim().uppercase(Locale.ROOT)
            if (key.isBlank()) return@forEach
            val existing = byBssid[key]
            val isSuspect = evilTwinSsids.contains(ap.ssid)
            if (existing == null) {
                byBssid[key] = GeoWifiPoint(
                    bssid = key,
                    ssid = ap.ssid,
                    rssiDbm = ap.rssiDbm,
                    channel = ap.channel,
                    band = ap.band,
                    securityType = ap.securityType,
                    isOpen = ap.isOpen,
                    vendor = ap.vendor,
                    latitude = lat,
                    longitude = lon,
                    accuracyMeters = accuracy,
                    firstSeenMs = now,
                    lastSeenMs = now,
                    seenCount = 1,
                    isEvilTwinSuspect = isSuspect
                )
            } else {
                val shouldUpdateCoords = lat != null && lon != null && (
                    existing.latitude == null ||
                        existing.longitude == null ||
                        ap.rssiDbm >= existing.rssiDbm ||
                        ((accuracy ?: 999f) < (existing.accuracyMeters ?: 999f))
                    )
                byBssid[key] = existing.copy(
                    ssid = if (ap.ssid != "<SSID Oculto>") ap.ssid else existing.ssid,
                    rssiDbm = maxOf(existing.rssiDbm, ap.rssiDbm),
                    channel = if (ap.channel > 0) ap.channel else existing.channel,
                    band = ap.band,
                    securityType = ap.securityType,
                    isOpen = ap.isOpen,
                    vendor = ap.vendor ?: existing.vendor,
                    latitude = if (shouldUpdateCoords) lat else existing.latitude,
                    longitude = if (shouldUpdateCoords) lon else existing.longitude,
                    accuracyMeters = if (shouldUpdateCoords) accuracy else existing.accuracyMeters,
                    lastSeenMs = now,
                    seenCount = existing.seenCount + 1,
                    isEvilTwinSuspect = existing.isEvilTwinSuspect || isSuspect
                )
            }
        }

        val sorted = byBssid.values
            .sortedByDescending { it.lastSeenMs }
            .take(MAX_STORED_POINTS)
        persist(sorted)
        return sorted
    }

    fun saveAuditResult(audit: OpenWifiAuditResult): List<GeoWifiPoint> {
        val key = audit.bssid.trim().uppercase(Locale.ROOT)
        val current = loadPoints().toMutableList()
        val idx = current.indexOfFirst { it.bssid.equals(key, ignoreCase = true) }
        val summary = audit.findings.take(2).joinToString(" | ").ifBlank { audit.error ?: audit.verdictBadge }
        if (idx >= 0) {
            current[idx] = current[idx].copy(
                auditBadge = audit.verdictBadge,
                auditRiskScore = audit.riskScore,
                auditSummary = summary
            )
            persist(current)
        }
        return current
    }

    fun clear() {
        prefs.edit().remove(KEY_POINTS).remove(KEY_ROUTE).apply()
    }

    fun exportGeoJson(points: List<GeoWifiPoint>, route: List<GeoRoutePoint> = emptyList()): String {
        val features = JSONArray()
        points.filter { it.latitude != null && it.longitude != null }.forEach { pt ->
            val feature = JSONObject()
            feature.put("type", "Feature")
            val geom = JSONObject().apply {
                put("type", "Point")
                put("coordinates", JSONArray().apply {
                    put(pt.longitude!!)
                    put(pt.latitude!!)
                })
            }
            val props = JSONObject().apply {
                put("ssid", pt.ssid)
                put("bssid", pt.bssid)
                put("rssi_dbm", pt.rssiDbm)
                put("channel", pt.channel)
                put("band", pt.band)
                put("security", pt.securityType)
                put("is_open", pt.isOpen)
                put("vendor", pt.vendor ?: "Desconhecido")
                put("accuracy_m", pt.accuracyMeters?.toDouble() ?: JSONObject.NULL)
                put("seen_count", pt.seenCount)
                put("evil_twin_suspect", pt.isEvilTwinSuspect)
                put("audit_badge", pt.auditBadge ?: JSONObject.NULL)
                put("audit_risk_score", pt.auditRiskScore ?: JSONObject.NULL)
                put("audit_summary", pt.auditSummary ?: JSONObject.NULL)
                put("last_seen_ms", pt.lastSeenMs)
            }
            feature.put("geometry", geom)
            feature.put("properties", props)
            features.put(feature)
        }

        if (route.size >= 2) {
            val coords = JSONArray()
            route.forEach { rp ->
                coords.put(JSONArray().apply {
                    put(rp.longitude)
                    put(rp.latitude)
                })
            }
            features.put(JSONObject().apply {
                put("type", "Feature")
                put("geometry", JSONObject().apply {
                    put("type", "LineString")
                    put("coordinates", coords)
                })
                put("properties", JSONObject().apply {
                    put("name", "Trajeto Argos Wi-Fi")
                    put("points_count", route.size)
                })
            })
        }

        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString(2)
    }

    fun exportKml(points: List<GeoWifiPoint>, route: List<GeoRoutePoint> = emptyList()): String {
        fun esc(s: String) = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<kml xmlns="http://www.opengis.net/kml/2.2">""")
            appendLine("<Document>")
            appendLine("<name>Argos Wi-Fi Geo-Map</name>")
            points.filter { it.latitude != null && it.longitude != null }.forEach { pt ->
                val desc = buildString {
                    append("BSSID: ${pt.bssid} | ${pt.band} CH ${pt.channel} | ${pt.rssiDbm} dBm | ${pt.securityType}")
                    pt.vendor?.let { append(" | $it") }
                    pt.auditBadge?.let { append(" | Auditoria: $it (${pt.auditRiskScore ?: 0}/100)") }
                }
                appendLine("<Placemark>")
                appendLine("  <name>${esc(pt.ssid)}</name>")
                appendLine("  <description>${esc(desc)}</description>")
                appendLine("  <Point><coordinates>${pt.longitude},${pt.latitude},0</coordinates></Point>")
                appendLine("</Placemark>")
            }
            if (route.size >= 2) {
                appendLine("<Placemark>")
                appendLine("  <name>Trajeto de Varredura</name>")
                appendLine("  <LineString><tessellate>1</tessellate><coordinates>")
                route.forEach { rp ->
                    appendLine("    ${rp.longitude},${rp.latitude},0")
                }
                appendLine("  </coordinates></LineString>")
                appendLine("</Placemark>")
            }
            appendLine("</Document>")
            appendLine("</kml>")
        }
    }

    private fun persist(points: List<GeoWifiPoint>) {
        val arr = JSONArray()
        points.forEach { pt ->
            arr.put(
                JSONObject().apply {
                    put("bssid", pt.bssid)
                    put("ssid", pt.ssid)
                    put("rssi_dbm", pt.rssiDbm)
                    put("channel", pt.channel)
                    put("band", pt.band)
                    put("security_type", pt.securityType)
                    put("is_open", pt.isOpen)
                    put("vendor", pt.vendor ?: "")
                    put("latitude", pt.latitude ?: JSONObject.NULL)
                    put("longitude", pt.longitude ?: JSONObject.NULL)
                    put("accuracy_m", pt.accuracyMeters?.toDouble() ?: JSONObject.NULL)
                    put("first_seen_ms", pt.firstSeenMs)
                    put("last_seen_ms", pt.lastSeenMs)
                    put("seen_count", pt.seenCount)
                    put("evil_twin", pt.isEvilTwinSuspect)
                    put("audit_badge", pt.auditBadge ?: "")
                    put("audit_score", pt.auditRiskScore ?: JSONObject.NULL)
                    put("audit_summary", pt.auditSummary ?: "")
                }
            )
        }
        prefs.edit().putString(KEY_POINTS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "argos_wifi_geo_map"
        private const val KEY_POINTS = "geo_points_v1"
        private const val KEY_ROUTE = "geo_route_v1"
        private const val MAX_STORED_POINTS = 500
        private const val MAX_ROUTE_POINTS = 600
    }
}
