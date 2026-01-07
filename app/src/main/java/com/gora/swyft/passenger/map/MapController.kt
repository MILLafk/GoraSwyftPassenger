package com.gora.swyft.passenger.map

import android.annotation.SuppressLint
import android.content.Context
import com.gora.swyft.passenger.model.Destination
import com.gora.swyft.passenger.model.GeoPoint
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.*

class MapController(
    private val context: Context,
    private val onLongPressPickup: (LatLng) -> Unit
) {
    private var map: GoogleMap? = null
    private var pickupMarker: Marker? = null
    private var destMarker: Marker? = null
    private var routePolyline: Polyline? = null

    private var driverMarker: Marker? = null


    private var destinationMarker: Marker? = null

    fun onMapReady(googleMap: GoogleMap) {
        map = googleMap
        map?.uiSettings?.isZoomControlsEnabled = true
        map?.setOnMapLongClickListener { latLng ->
            onLongPressPickup(latLng)
        }

        val gensan = LatLng(6.1164, 125.1716)
        map?.moveCamera(CameraUpdateFactory.newLatLngZoom(gensan, 13f))
    }

    @SuppressLint("MissingPermission")
    fun enableMyLocation() {
        map?.isMyLocationEnabled = true
    }

    fun updatePickupMarker(pickup: GeoPoint?) {
        pickupMarker?.remove()
        if (pickup != null) {
            val pos = LatLng(pickup.lat, pickup.lng)
            pickupMarker = map?.addMarker(
                MarkerOptions()
                    .position(pos)
                    .title("Pickup")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN))
            )
            map?.animateCamera(CameraUpdateFactory.newLatLngZoom(pos, 15f))
        }
    }

    fun updateDestinationMarker(dest: Destination?) {
        destMarker?.remove()
        if (dest != null) {
            val pos = LatLng(dest.point.lat, dest.point.lng)
            destMarker = map?.addMarker(
                MarkerOptions()
                    .position(pos)
                    .title(dest.label ?: "Destination")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED))
            )
        }
    }

    fun drawRoute(points: List<com.gora.swyft.passenger.model.GeoPoint>) {
        routePolyline?.remove()
        if (points.isEmpty()) return
        val options = PolylineOptions().width(10f).geodesic(true)
        points.forEach { gp -> options.add(LatLng(gp.lat, gp.lng)) }
        routePolyline = map?.addPolyline(options)

        // Fit to bounds
        val b = LatLngBounds.builder()
        points.forEach { gp -> b.include(LatLng(gp.lat, gp.lng)) }
        map?.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 120))
    }


    fun updateDriverMarker(loc: GeoPoint?) {
        if (loc == null) return
        val target = LatLng(loc.lat, loc.lng)
        val marker = driverMarker
        if (marker == null) {
            driverMarker = map?.addMarker(
                MarkerOptions()
                    .position(target)
                    .title("Driver")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE))
            )
            return
        }
        animateMarker(marker, target)
    }

    private fun animateMarker(marker: Marker, to: LatLng) {
        val start = marker.position
        val startTime = System.currentTimeMillis()
        val duration = 300L
        val handler = android.os.Handler(android.os.Looper.getMainLooper())

        handler.post(object : Runnable {
            override fun run() {
                val t = ((System.currentTimeMillis() - startTime).coerceAtMost(duration)).toFloat() / duration
                val lat = start.latitude + (to.latitude - start.latitude) * t
                val lng = start.longitude + (to.longitude - start.longitude) * t
                marker.position = LatLng(lat, lng)
                if (t < 1f) handler.postDelayed(this, 16)
            }
        })
    }

    fun clearDriverMarker() {
        driverMarker?.remove()
        driverMarker = null
    }

    fun clearRoute() {
        routePolyline?.remove()
        routePolyline = null
    }
}