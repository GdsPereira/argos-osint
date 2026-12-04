package com.argos.netlite.data

import android.content.Context
import com.argos.netlite.model.GeoWifiPoint
import com.argos.netlite.model.WifiAccessPoint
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
                        isEvilTwinSuspect = obj.optBoolean("evil_twin", false)
                    )
                )
            }
            list.sortedByDescending { it.lastSeenMs }
        }.getOrDefault(emptyList())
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

    fun clear() {
        prefs.edit().remove(KEY_POINTS).apply()
    }

    fun exportGeoJson(points: List<GeoWifiPoint>): String {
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
                put("last_seen_ms", pt.lastSeenMs)
            }
            feature.put("geometry", geom)
            feature.put("properties", props)
            features.put(feature)
        }
        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString(2)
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
                }
            )
        }
        prefs.edit().putString(KEY_POINTS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "argos_wifi_geo_map"
        private const val KEY_POINTS = "geo_points_v1"
        private const val MAX_STORED_POINTS = 500
    }
}
