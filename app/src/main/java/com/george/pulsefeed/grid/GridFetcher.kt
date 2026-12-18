package com.george.pulsefeed.grid

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

data class HourlyPrice(
    val hourLocal: Int,
    val priceEur: Double,
    val isoTimestamp: String
)

data class GridSnapshot(
    val prices: List<HourlyPrice>,
    val currentHour: Int,
    val currentPrice: Double,
    val minPrice: Double,
    val maxPrice: Double,
    val avgPrice: Double,
    val bestWindowStart: Int,
    val bestWindowEnd: Int,
    val bestWindowAvg: Double,
    val tempC: Double,
    val windKmh: Double,
    val solarWm2: Double,
    val cloudCoverPct: Int,
    val greenScorePct: Int,
    val updatedLabel: String
)

object GridFetcher {

    fun fetch(): GridSnapshot {
        val nowCal = Calendar.getInstance()
        val currentHour = nowCal.get(Calendar.HOUR_OF_DAY)

        val prices = fetchEnergyZeroPrices()
        val weather = fetchNlRenewablesWeather()

        val currentPrice = prices.firstOrNull { it.hourLocal == currentHour }?.priceEur
            ?: prices.firstOrNull()?.priceEur
            ?: 0.0

        val minPrice = prices.minOfOrNull { it.priceEur } ?: 0.0
        val maxPrice = prices.maxOfOrNull { it.priceEur } ?: 0.0
        val avgPrice = if (prices.isNotEmpty()) prices.map { it.priceEur }.average() else 0.0

        // Find cheapest contiguous 3-hour window
        var bestStart = 0
        var bestAvg = Double.MAX_VALUE
        if (prices.size >= 3) {
            for (i in 0..prices.size - 3) {
                val avg3 = (prices[i].priceEur + prices[i + 1].priceEur + prices[i + 2].priceEur) / 3.0
                if (avg3 < bestAvg) {
                    bestAvg = avg3
                    bestStart = prices[i].hourLocal
                }
            }
        } else {
            bestAvg = currentPrice
        }

        // Composite renewable index from wind, solar, and spot-price signal
        val windFactor = (weather.windKmh / 35.0).coerceIn(0.0, 1.0)
        val solarFactor = (weather.solarWm2 / 550.0).coerceIn(0.0, 1.0)
        val priceFactor = if (maxPrice > minPrice) {
            1.0 - ((currentPrice - minPrice) / (maxPrice - minPrice)).coerceIn(0.0, 1.0)
        } else 0.5
        val greenScore = ((windFactor * 0.45 + solarFactor * 0.25 + priceFactor * 0.30) * 100.0)
            .roundToInt()
            .coerceIn(5, 99)

        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        return GridSnapshot(
            prices = prices,
            currentHour = currentHour,
            currentPrice = currentPrice,
            minPrice = minPrice,
            maxPrice = maxPrice,
            avgPrice = avgPrice,
            bestWindowStart = bestStart,
            bestWindowEnd = (bestStart + 3) % 24,
            bestWindowAvg = bestAvg,
            tempC = weather.tempC,
            windKmh = weather.windKmh,
            solarWm2 = weather.solarWm2,
            cloudCoverPct = weather.cloudPct,
            greenScorePct = greenScore,
            updatedLabel = timeFmt.format(Date())
        )
    }

    private fun fetchEnergyZeroPrices(): List<HourlyPrice> {
        val localCal = Calendar.getInstance()
        val y = localCal.get(Calendar.YEAR)
        val m = localCal.get(Calendar.MONTH) + 1
        val d = localCal.get(Calendar.DAY_OF_MONTH)
        val dateStr = String.format(Locale.US, "%04d-%02d-%02d", y, m, d)

        val url = "https://api.energyzero.nl/v1/energyprices?" +
            "fromDate=${dateStr}T00:00:00.000Z&tillDate=${dateStr}T23:59:59.999Z&interval=4&usageType=1&inclBtw=true"

        val body = httpGet(url)
        val json = JSONObject(body)
        val arr = json.optJSONArray("Prices") ?: return emptyList()

        val utcParser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val localCalTmp = Calendar.getInstance()

        val result = mutableListOf<HourlyPrice>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val readingDate = obj.optString("readingDate", "")
            val price = obj.optDouble("price", Double.NaN)
            if (price.isNaN()) continue
            val parsed = try { utcParser.parse(readingDate) } catch (_: Exception) { null }
            val hour = if (parsed != null) {
                localCalTmp.time = parsed
                localCalTmp.get(Calendar.HOUR_OF_DAY)
            } else {
                i % 24
            }
            result.add(HourlyPrice(hour, price, readingDate))
        }
        return result.sortedBy { it.hourLocal }.distinctBy { it.hourLocal }
    }

    private data class NlWeather(
        val tempC: Double,
        val windKmh: Double,
        val solarWm2: Double,
        val cloudPct: Int
    )

    private fun fetchNlRenewablesWeather(): NlWeather {
        return try {
            val url = "https://api.open-meteo.com/v1/forecast?" +
                "latitude=52.0705&longitude=4.3007" +
                "&current=temperature_2m,wind_speed_10m,shortwave_radiation,cloud_cover"
            val json = JSONObject(httpGet(url))
            val cur = json.getJSONObject("current")
            NlWeather(
                tempC = cur.optDouble("temperature_2m", 0.0),
                windKmh = cur.optDouble("wind_speed_10m", 0.0),
                solarWm2 = cur.optDouble("shortwave_radiation", 0.0),
                cloudPct = cur.optInt("cloud_cover", 0)
            )
        } catch (_: Exception) {
            NlWeather(0.0, 0.0, 0.0, 0)
        }
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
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
