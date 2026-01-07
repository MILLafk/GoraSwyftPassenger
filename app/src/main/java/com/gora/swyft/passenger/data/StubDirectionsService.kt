package com.gora.swyft.passenger.data

import com.gora.swyft.passenger.model.GeoPoint

/**
 * Stub Directions implementation.
 *
 * Replace with Google Directions API REST call:
 * - Request: https://maps.googleapis.com/maps/api/directions/json?origin=lat,lng&destination=lat,lng&key=API_KEY
 * - Parse polyline from routes[0].overview_polyline.points
 * - Decode encoded polyline to list of GeoPoints.
 */
class StubDirectionsService {

    suspend fun getRoute(pickup: GeoPoint, dest: GeoPoint): List<GeoPoint> {
        // Simple 16-point straight-line interpolation as a placeholder
        val points = mutableListOf<GeoPoint>()
        val steps = 16
        for (i in 0..steps) {
            val t = i.toDouble() / steps
            val lat = pickup.lat + (dest.lat - pickup.lat) * t
            val lng = pickup.lng + (dest.lng - pickup.lng) * t
            points.add(GeoPoint(lat, lng))
        }
        return points
    }

    // Example polyline decoding stub (implement when you switch to real Directions):
    fun decodePolyline(encoded: String): List<GeoPoint> {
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
            val dlat = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            lat += dlat

            shift = 0
            result = 0
            do {
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            val dlng = if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)
            lng += dlng

            val latD = lat / 1E5
            val lngD = lng / 1E5
            poly.add(GeoPoint(latD, lngD))
        }
        return poly
    }
}