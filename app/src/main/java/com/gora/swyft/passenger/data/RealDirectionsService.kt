package com.gora.swyft.passenger.data

import com.gora.swyft.passenger.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

class RealDirectionsService(private val apiKey: String) {
    private val client = OkHttpClient()

    suspend fun getRoute(pickup: GeoPoint, dest: GeoPoint): List<GeoPoint> = withContext(Dispatchers.IO) {
        val url = "https://maps.googleapis.com/maps/api/directions/json" +
                "?origin=${pickup.lat},${pickup.lng}" +
                "&destination=${dest.lat},${dest.lng}" +
                "&mode=driving&key=$apiKey"

        client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
            val body = resp.body?.string() ?: error("Empty Directions response")
            android.util.Log.d("Directions", "HTTP ${resp.code} • ${body.take(200)}")

            val json = JSONObject(body)
            val status = json.optString("status")
            if (status != "OK") {
                // Common: REQUEST_DENIED if API disabled or key restricted
                val err = "Directions error: $status"
                android.util.Log.e("Directions", err)
                throw IllegalStateException("$err • $body")
            }

            val points = json.getJSONArray("routes")
                .getJSONObject(0)
                .getJSONObject("overview_polyline")
                .getString("points")

            val decoded = decodePolyline(points)
            android.util.Log.d("Directions", "Decoded polyline points: ${decoded.size}")
            return@use decoded
        }
    }

    private fun decodePolyline(encoded: String): List<GeoPoint> {
        val poly = ArrayList<GeoPoint>()
        var index = 0
        val len = encoded.length
        var lat = 0
        var lng = 0

        while (index < len) {
            var b: Int
            var shift = 0
            var result = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlat = if (result and 1 != 0) (result shr 1).inv() else (result shr 1)
            lat += dlat

            shift = 0
            result = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlng = if (result and 1 != 0) (result shr 1).inv() else (result shr 1)
            lng += dlng

            poly.add(GeoPoint(lat / 1E5, lng / 1E5))
        }
        return poly
    }
}
