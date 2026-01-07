package com.gora.swyft.passenger

import android.Manifest
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import android.view.View // ✅ NEW IMPORT
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.gora.swyft.passenger.databinding.ActivityMainBinding
import com.gora.swyft.passenger.map.MapController
import com.gora.swyft.passenger.model.GeoPoint
import com.gora.swyft.passenger.ui.RideViewModel
import com.gora.swyft.passenger.util.toast
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.SupportMapFragment
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import com.gora.swyft.passenger.adapter.PlaceAdapter
import com.gora.swyft.passenger.model.PlaceResult
import com.google.firebase.FirebaseApp
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.Priority

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var viewModel: RideViewModel
    private lateinit var mapController: MapController
    private lateinit var okHttpClient: OkHttpClient

    private lateinit var fused: com.google.android.gms.location.FusedLocationProviderClient
    private var locCallback: LocationCallback? = null
    private var apiKey: String? = null

    private val searchResults = mutableListOf<PlaceResult>()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) enableMyLocation()
        else toast("Location permission is required to use pickup at current location.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FirebaseApp.initializeApp(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        fused = LocationServices.getFusedLocationProviderClient(this)

        // ✅ Initialize RecyclerView
        binding.searchResultsRecycler.layoutManager = LinearLayoutManager(this)
        binding.searchResultsRecycler.adapter = PlaceAdapter(searchResults) { selected ->
            viewModel.setDestination(GeoPoint(selected.lat, selected.lng), selected.name)
            viewModel.loadRoute()
            binding.searchResultsRecycler.visibility = View.GONE
            binding.destinationSearch.setText(selected.name)
            toast("Destination set: ${selected.name}")
        }

        setSupportActionBar(binding.toolbar)

        apiKey = readMapsKeyFromMeta()
        okHttpClient = OkHttpClient()

        viewModel = ViewModelProvider(this)[RideViewModel::class.java]

        val mapsKey = apiKey
        if (mapsKey.isNullOrBlank()) {
            toast("Missing Google Maps API key (Directions won’t work).")
        } else {
            // inject the real Directions service so routes follow actual roads
            viewModel.useRealDirections(
                com.gora.swyft.passenger.data.RealDirectionsService(mapsKey)
            )
        }

        val mapFragment = supportFragmentManager.findFragmentById(R.id.map) as SupportMapFragment
        mapController = MapController(this) { latLng ->
            viewModel.setPickup(GeoPoint(latLng.latitude, latLng.longitude))
        }
        mapFragment.getMapAsync { googleMap ->
            mapController.onMapReady(googleMap)
            enableMyLocation()
        }

        setupSearchBar()
        bindUi()
        wireButtons()
    }

    private fun readMapsKeyFromMeta(): String? {
        return try {
            val ai: ApplicationInfo = packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
            ai.metaData?.getString("com.google.android.geo.API_KEY")
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun setupSearchBar() {
        binding.destinationSearch.setOnEditorActionListener { v, _, _ ->
            val query = v.text.toString().trim()
            if (query.isNotEmpty()) searchPlaces(query)
            true
        }
    }

    // ✅ UPDATED to parse multiple results
    private fun searchPlaces(query: String) {
        val key = apiKey ?: return toast("API key missing")
        val url = "https://places.googleapis.com/v1/places:searchText?key=$key"

        val json = """
            {
              "textQuery": "$query"
            }
        """.trimIndent()

        val request = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .addHeader(
                "X-Goog-FieldMask",
                "places.displayName,places.id,places.formattedAddress,places.location"
            )
            .post(json.toRequestBody("application/json".toMediaType()))
            .build()

        okHttpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { toast("Places error: ${e.message}") }
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                if (response.isSuccessful && body != null) {
                    val jsonResponse = JSONObject(body)
                    val placesArray = jsonResponse.optJSONArray("places")

                    runOnUiThread {
                        searchResults.clear()
                        if (placesArray != null && placesArray.length() > 0) {
                            for (i in 0 until placesArray.length()) {
                                val placeObj = placesArray.getJSONObject(i)
                                val displayName = placeObj.getJSONObject("displayName").getString("text")
                                val address = placeObj.optString("formattedAddress", "")
                                val location = placeObj.getJSONObject("location")
                                val lat = location.getDouble("latitude")
                                val lng = location.getDouble("longitude")

                                searchResults.add(PlaceResult(displayName, address, lat, lng))
                            }
                            binding.searchResultsRecycler.adapter?.notifyDataSetChanged()
                            binding.searchResultsRecycler.visibility = View.VISIBLE
                        } else {
                            toast("No results found.")
                            binding.searchResultsRecycler.visibility = View.GONE
                        }
                    }
                } else {
                    runOnUiThread { toast("Places API error: $body") }
                }
            }
        })
    }

    private fun reverseGeocode(lat: Double, lng: Double): String {
        return try {
            val gc = android.location.Geocoder(this, java.util.Locale.getDefault())
            val list = gc.getFromLocation(lat, lng, 1)
            if (!list.isNullOrEmpty()) {
                val a = list[0]
                listOfNotNull(a.featureName, a.subLocality, a.locality).joinToString(", ")
                    .ifBlank { "%.5f, %.5f".format(lat, lng) }
            } else "%.5f, %.5f".format(lat, lng)
        } catch (e: Exception) {
            "%.5f, %.5f".format(lat, lng)
        }
    }

    private fun bindUi() {
        viewModel.pickup.observe(this) { p ->
            binding.bottomSheet.pickupText.text = "Pickup: ${p?.summary() ?: "(unset) long-press map or use current)"}"
            mapController.updatePickupMarker(p)

            // 👇 NEW: compute a friendly pickup name and send to VM
            p?.let {
                val name = reverseGeocode(it.lat, it.lng)
                viewModel.setPickupLabel(name)
            }
        }
        viewModel.destination.observe(this) { d ->
            binding.bottomSheet.destinationText.text = "Destination: ${d?.label ?: "(unset)"}"
            mapController.updateDestinationMarker(d)
        }
        viewModel.quote.observe(this) { q ->
            if (q != null) {
                binding.bottomSheet.etaFareText.text =
                    "ETA: ${q.etaMinutes} min • Fare: ₱${"%.2f".format(q.estimatedFare)}"
                binding.bottomSheet.btnRequestRide.isEnabled = true
            } else {
                binding.bottomSheet.etaFareText.text = "ETA / Fare: —"
                binding.bottomSheet.btnRequestRide.isEnabled = false
            }
        }
        viewModel.rideStatus.observe(this) { s ->
            when (s?.status) {
                "REQUESTED" -> {
                    binding.bottomSheet.btnCancelRide.isEnabled = true
                    toast("Ride requested. Searching for a driver…")
                }
                "DRIVER_ASSIGNED" -> {
                    binding.bottomSheet.btnCancelRide.isEnabled = true
                    toast("Driver assigned.")
                }
                "ONGOING" -> {
                    binding.bottomSheet.btnCancelRide.isEnabled = false
                    toast("Trip started.")
                }
                "CANCELLED" -> {
                    binding.bottomSheet.btnCancelRide.isEnabled = false
                    mapController.clearRoute()          // 👈 reset route
                    mapController.clearDriverMarker()   // 👈 remove driver marker
                    toast("Ride cancelled.")
                }
                "COMPLETED" -> {
                    binding.bottomSheet.btnCancelRide.isEnabled = false
                    mapController.clearRoute()          // 👈 reset route
                    mapController.clearDriverMarker()   // 👈 remove driver marker
                    toast("Trip completed. Thank you!")
                }
            }
        }
        viewModel.route.observe(this) { points ->
            mapController.drawRoute(points)
        }
        viewModel.driverLocation.observe(this) { gp ->
            mapController.updateDriverMarker(gp)
        }
    }

    private fun wireButtons() {
//        binding.bottomSheet.btnQuote.setOnClickListener {
//            viewModel.getQuote()
//        }
        binding.bottomSheet.btnRequestRide.setOnClickListener {
            viewModel.requestRide()
        }
        binding.bottomSheet.btnCancelRide.setOnClickListener {
            viewModel.cancelRide()
        }
    }

    private fun enableMyLocation() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)

        if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ))
            return
        }

        mapController.enableMyLocation()

        val client = LocationServices.getFusedLocationProviderClient(this)
        client.lastLocation.addOnSuccessListener { loc: Location? ->
            if (loc != null && viewModel.pickup.value == null) {
                viewModel.setPickup(GeoPoint(loc.latitude, loc.longitude))
                viewModel.loadRoute()
            }
        }

        startPassengerLocationStream()
    }

    @Suppress("MissingPermission")
    private fun startPassengerLocationStream() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) return

        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .setMinUpdateDistanceMeters(2f)
            .build()

        if (locCallback == null) {
            locCallback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    val loc = result.lastLocation ?: return
                    // forward to VM; VM decides when to publish
                    viewModel.onPassengerLocationTick(loc.latitude, loc.longitude)
                }
            }
        }
        fused.requestLocationUpdates(req, locCallback!!, mainLooper)
    }

    private fun stopPassengerLocationStream() {
        locCallback?.let { fused.removeLocationUpdates(it) }
    }

}
