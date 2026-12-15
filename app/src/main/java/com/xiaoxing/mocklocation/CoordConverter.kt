package com.xiaoxing.mocklocation

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object CoordConverter {
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    fun gcj02ToWgs84(gcjLat: Double, gcjLon: Double): Pair<Double, Double> {
        if (outOfChina(gcjLat, gcjLon)) {
            return Pair(gcjLat, gcjLon)
        }
        // Iterative refinement for sub-meter accuracy
        var wgsLat = gcjLat
        var wgsLon = gcjLon
        repeat(3) {
            val (mLat, mLon) = wgs84ToGcj02(wgsLat, wgsLon)
            wgsLat += gcjLat - mLat
            wgsLon += gcjLon - mLon
        }
        return Pair(wgsLat, wgsLon)
    }

    fun wgs84ToGcj02(lat: Double, lon: Double): Pair<Double, Double> {
        if (outOfChina(lat, lon)) {
            return Pair(lat, lon)
        }
        var dLat = transformLat(lon - 105.0, lat - 35.0)
        var dLon = transformLon(lon - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1.0 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((A * (1.0 - EE)) / (magic * sqrtMagic) * PI)
        dLon = (dLon * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return Pair(lat + dLat, lon + dLon)
    }

    /**
     * Parses a coordinate string like "116.397499,39.908722" (AMap lon,lat)
     * or "39.908722, 116.397499" (lat,lon).
     * Automatically detects Chinese lon/lat ordering when first value > 60 and second <= 60.
     */
    fun parseLatLon(raw: String): Pair<Double, Double>? {
        val cleaned = raw.trim()
            .replace("，", ",")
            .replace(";", ",")
            .replace(Regex("\\s+"), ",")
        val parts = cleaned.split(",").filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val first = parts[0].toDoubleOrNull() ?: return null
        val second = parts[1].toDoubleOrNull() ?: return null

        // In China, longitude is ~73..135 and latitude is ~3..54.
        // AMap picker outputs "lon,lat", so swap when first > 60 and second in -60..60.
        val (lat, lon) = if (abs(first) > 60.0 && abs(second) <= 60.0) {
            Pair(second, first)
        } else {
            Pair(first, second)
        }
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return Pair(lat, lon)
    }

    private fun outOfChina(lat: Double, lon: Double): Boolean {
        return lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLon(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
