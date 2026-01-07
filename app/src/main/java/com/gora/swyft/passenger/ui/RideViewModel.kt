package com.gora.swyft.passenger.ui

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gora.swyft.passenger.data.Repository
import com.gora.swyft.passenger.data.RealDirectionsService
import com.gora.swyft.passenger.data.StubDirectionsService
import com.gora.swyft.passenger.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.ceil

class RideViewModel : ViewModel() {

    private var activeRideId: String? = null

    private var statusListener: com.google.firebase.database.ValueEventListener? = null

    // NEW: keep driver location listener handle
    private var driverLocListener: com.google.firebase.database.ValueEventListener? = null

    private val repo = Repository() // keep as is
    private val stubDirections = StubDirectionsService() // fallback

    // 👉 real directions (nullable). If null, we use the stub.
    private var realDirections: RealDirectionsService? = null
    fun useRealDirections(service: RealDirectionsService) {
        realDirections = service
    }

    private val _pickup = MutableLiveData<GeoPoint?>(null)

    private val _pickupLabel = MutableLiveData<String?>(null)
    val pickup: LiveData<GeoPoint?> = _pickup

    private val _destination = MutableLiveData<Destination?>(null)
    val destination: LiveData<Destination?> = _destination

    private val _quote = MutableLiveData<RideQuote?>(null)
    val quote: LiveData<RideQuote?> = _quote

    private val _rideStatus = MutableLiveData<RideStatus?>(null)
    val rideStatus: LiveData<RideStatus?> = _rideStatus

    private val _route = MutableLiveData<List<GeoPoint>>(emptyList())
    val route: LiveData<List<GeoPoint>> = _route

    private val _driverLocation = MutableLiveData<GeoPoint?>(null)
    val driverLocation: LiveData<GeoPoint?> = _driverLocation


    fun setPickupLabel(label: String?) { _pickupLabel.value = label }

    fun setPickup(p: GeoPoint) {
        _pickup.value = p
        _quote.value = null
        _route.value = emptyList()
        maybeAutoQuote()
    }

    fun setDestination(point: GeoPoint, label: String?) {
        _destination.value = Destination(point, label)
        _quote.value = null
        _route.value = emptyList()
        maybeAutoQuote()
    }

    fun getQuote() {
        val p = _pickup.value ?: return
        val d = _destination.value?.point ?: return

        viewModelScope.launch(Dispatchers.Default) {
            // Same simple quote calc
            val dLat = Math.toRadians(d.lat - p.lat)
            val dLng = Math.toRadians(d.lng - p.lng)
            val a = Math.sin(dLat/2)*Math.sin(dLat/2) +
                    Math.cos(Math.toRadians(p.lat))*Math.cos(Math.toRadians(d.lat))*
                    Math.sin(dLng/2)*Math.sin(dLng/2)
            val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1-a))
            val distanceKm = 6371.0 * c

            val base = 45.0
            val perKm = 12.0
            val estFare = base + perKm * distanceKm
            val eta = ceil(distanceKm / 0.5).toInt() + 4

            _quote.postValue(RideQuote(eta, distanceKm, estFare))
        }
    }

    private fun maybeAutoQuote() {
        val p = _pickup.value
        val d = _destination.value?.point
        if (p != null && d != null) {
            getQuote()   // uses your existing implementation
        }
    }

    /** ✅ SINGLE source of truth — keep ONLY this loadRoute() in the file */
    fun loadRoute() {
        val p = _pickup.value ?: return
        val d = _destination.value?.point ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val usingReal = realDirections != null
            android.util.Log.d("RideVM", "loadRoute: using ${if (usingReal) "REAL" else "STUB"} directions")
            val pts = realDirections?.getRoute(p, d) ?: stubDirections.getRoute(p, d)
            android.util.Log.d("RideVM", "loadRoute: received ${pts.size} points")
            _route.postValue(pts)
        }
    }

    fun requestRide() {
        val p = _pickup.value ?: return
        val d = _destination.value?.point ?: return

        val destLabel = _destination.value?.label
        val pickLabel = _pickupLabel.value

        // compute fare as you already do...
        val currentQuote = _quote.value
        val fare = currentQuote?.estimatedFare ?: /* fallback calc */  (45.0 + 12.0 * 0.0)
        val distanceKm = currentQuote?.distanceKm

        viewModelScope.launch {
            val status = repo.requestRide(
                RideRequest(
                    passengerId = "passenger-123",
                    pickup = p,
                    destination = d
                ),
                pickupName = pickLabel,
                destinationName = destLabel,
                fare = fare,
                distanceKm = distanceKm
            )
            _rideStatus.postValue(status)

            if (status.status == "REQUESTED") {
                activeRideId = status.rideId
                // (keep your existing status/driverLocation listeners here)
            }

            if (status.rideId != "error") {
                // remember ride id & start listening
                activeRideId = status.rideId
                // 👇 Start listening to driver location immediately (robust to status mismatches)
                if (driverLocListener == null) {
                    driverLocListener = repo.addDriverLocationListener(status.rideId) { gp ->
                        _driverLocation.postValue(gp)
                    }
                }
                statusListener = repo.addRideStatusListener(status.rideId) { raw ->
                    val mapped = when (raw.lowercase()) {
                        "assigned" -> "DRIVER_ASSIGNED"
                        "in_progress", "started" -> "ONGOING"
                        "completed" -> "COMPLETED"
                        "cancelled" -> "CANCELLED"
                        "driver_assigned" -> "DRIVER_ASSIGNED"  // 👈 add
                        "ongoing" -> "ONGOING"
                        else -> "REQUESTED"
                    }
                    _rideStatus.postValue(RideStatus(status.rideId, mapped))

                    when (mapped) {
                        "DRIVER_ASSIGNED", "ONGOING" -> {
                            if (driverLocListener == null) {
                                driverLocListener = repo.addDriverLocationListener(status.rideId) { gp ->
                                    _driverLocation.postValue(gp)
                                }
                            }
                        }
                        "COMPLETED", "CANCELLED" -> {
                            endRideCleanup()
                        }
                    }
                }
            }
        }
    }

    fun onPassengerLocationTick(lat: Double, lng: Double) {
        val id = activeRideId ?: return
        // Only publish when a driver is assigned or during the trip
        val s = _rideStatus.value?.status
        if (s == "DRIVER_ASSIGNED" || s == "ONGOING") {
            viewModelScope.launch(Dispatchers.IO) {
                repo.updatePassengerLocation(id, GeoPoint(lat, lng))
            }
        }
    }

    fun cancelRide() {
        viewModelScope.launch {
            val id = _rideStatus.value?.rideId ?: activeRideId ?: return@launch
            val status = repo.cancelRide(id)
            _rideStatus.postValue(status)
            repo.removeRideStatusListener(id, statusListener)
            repo.removeDriverLocationListener(id, driverLocListener)
            statusListener = null
            driverLocListener = null
            activeRideId = null
            _driverLocation.postValue(null)
        }
    }

    override fun onCleared() {
        super.onCleared()
        activeRideId?.let {
            repo.removeRideStatusListener(it, statusListener)
            repo.removeDriverLocationListener(it, driverLocListener)
        }
        statusListener = null
        driverLocListener = null
        activeRideId = null
    }

    private fun endRideCleanup() {
        // stop listeners
        activeRideId?.let {
            repo.removeRideStatusListener(it, statusListener)
            repo.removeDriverLocationListener(it, driverLocListener)
        }
        statusListener = null
        driverLocListener = null
        activeRideId = null

        // clear transient UI state
        _driverLocation.postValue(null)
        _route.postValue(emptyList())
        _rideStatus.postValue(RideStatus("", "COMPLETED")) // or just leave as-is
    }

}
