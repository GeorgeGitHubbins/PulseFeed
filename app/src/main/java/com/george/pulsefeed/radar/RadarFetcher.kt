package com.george.pulsefeed.radar

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class AircraftBlip(
    val callsign: String,
    val typeCode: String,
    val altitudeFt: Int,
    val speedKt: Int,
    val trackDeg: Float,
    val distanceKm: Double,
    val bearingDeg: Double
)

data class MarineStatus(
    val waveHeightM: Double,
    val wavePeriodS: Double,
    val seaTempC: Double
)

data class QuakeInfo(
    val magnitude: Double,
    val place: String
)

data class RadarSnapshot(
    val aircraft: List<AircraftBlip>,
    val marine: MarineStatus?,
    val topQuake: QuakeInfo?,
    val centerLat: Double,
    val centerLon: Double
)

object RadarFetcher {

    fun fetch(lat: Double, lon: Double): RadarSnapshot {
        val aircraft = fetchAircraft(lat, lon)
        val marine = fetchMarine()
        val quake = fetchLatestQuake()
        return RadarSnapshot(aircraft, marine, quake, lat, lon)
    }

    private fun fetchAircraft(centerLat: Double, centerLon: Double): List<AircraftBlip> {
        return try {
            val url = String.format(
                Locale.US,
                "https://opendata.adsb.fi/api/v2/lat/%.4f/lon/%.4f/dist/50",
                centerLat,
                centerLon
            )
            val json = JSONObject(httpGet(url))
            val arr = json.optJSONArray("aircraft") ?: return emptyList()
            val list = mutableListOf<AircraftBlip>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val aLat = obj.optDouble("lat", Double.NaN)
                val aLon = obj.optDouble("lon", Double.NaN)
                if (aLat.isNaN() || aLon.isNaN()) continue

                val callsign = obj.optString("flight", "").trim()
                    .ifBlank { obj.optString("r", "").trim() }
                    .ifBlank { obj.optString("hex", "UNK").uppercase(Locale.US) }
                val typeCode = obj.optString("t", "—").trim().ifBlank { "—" }
                val alt = obj.optInt("alt_baro", obj.optInt("alt_geom", 0))
                val gs = obj.optDouble("gs", 0.0).toInt()
                val track = obj.optDouble("track", 0.0).toFloat()

                val dist = haversineKm(centerLat, centerLon, aLat, aLon)
                val bearing = bearingDeg(centerLat, centerLon, aLat, aLon)
                if (dist <= 55.0) {
                    list.add(AircraftBlip(callsign, typeCode, alt, gs, track, dist, bearing))
                }
            }
            list.sortedBy { it.distanceKm }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun fetchMarine(): MarineStatus? {
        return try {
            val url = "https://marine-api.open-meteo.com/v1/marine?" +
                "latitude=52.104&longitude=4.267&current=wave_height,wave_period,sea_surface_temperature"
            val json = JSONObject(httpGet(url))
            val cur = json.getJSONObject("current")
            MarineStatus(
                waveHeightM = cur.optDouble("wave_height", 0.0),
                wavePeriodS = cur.optDouble("wave_period", 0.0),
                seaTempC = cur.optDouble("sea_surface_temperature", 0.0)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchLatestQuake(): QuakeInfo? {
        return try {
            val url = "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/2.5_day.geojson"
            val json = JSONObject(httpGet(url))
            val features = json.optJSONArray("features") ?: return null
            if (features.length() == 0) return null
            val props = features.getJSONObject(0).getJSONObject("properties")
            QuakeInfo(
                magnitude = props.optDouble("mag", 0.0),
                place = props.optString("place", "Unknown region")
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    private fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 9_000
            readTimeout = 9_000
            setRequestProperty("User-Agent", "PulseOS/2.0 (Android)")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
