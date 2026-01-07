package com.gora.swyft.passenger.model

data class GeoPoint(val lat: Double, val lng: Double) {
    fun summary(): String = "%.5f, %.5f".format(lat, lng)
}
data class Destination(val point: GeoPoint, val label: String? = null)

data class RideQuote(
    val etaMinutes: Int,
    val distanceKm: Double,
    val estimatedFare: Double
)

data class RideRequest(
    val passengerId: String,
    val pickup: GeoPoint,
    val destination: GeoPoint,
    val paymentMethod: String = "CASH" // or "WALLET"
)

data class RideStatus(
    val rideId: String,
    val status: String, // REQUESTED, DRIVER_ASSIGNED, ONGOING, COMPLETED, CANCELLED
    val driverName: String? = null,
    val driverLatLng: GeoPoint? = null
)