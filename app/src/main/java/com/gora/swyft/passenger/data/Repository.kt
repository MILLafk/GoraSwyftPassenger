package com.gora.swyft.passenger.data

import android.util.Log
import com.gora.swyft.passenger.model.*
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.tasks.await
import java.util.UUID
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.*
import com.google.firebase.database.ServerValue
import kotlinx.coroutines.tasks.await
class Repository {

    private val db = FirebaseDatabase.getInstance(
        "https://goraswyft-a52f7-default-rtdb.asia-southeast1.firebasedatabase.app/"
    ).getReference("rideRequests")

    suspend fun requestRide(
        req: RideRequest,
        pickupName: String?,
        destinationName: String?,
        fare: Double,                 // 👈 add this
        distanceKm: Double? = null    // 👈 optional (nice to store)
    ): RideStatus {
        val rideId = UUID.randomUUID().toString()
        val rideData = mapOf(
            "pickup" to mapOf("lat" to req.pickup.lat, "lng" to req.pickup.lng),
            "dropoff" to mapOf("lat" to req.destination.lat, "lng" to req.destination.lng),
            "pickupName" to (pickupName ?: "${req.pickup.lat},${req.pickup.lng}"),
            "destinationName" to (destinationName ?: "${req.destination.lat},${req.destination.lng}"),
            "fare" to fare,                       // you already pass this
            "distanceKm" to distanceKm,           // optional
            "passengerName" to "Test Passenger",
            "status" to "pending",
            "driverId" to null,                   // 👈 will be set atomically by driver
            "createdAt" to ServerValue.TIMESTAMP  // 👈 helps indexing / ordering
        )

        return try {
            db.child(rideId).setValue(rideData).await()
            Log.d("Repository", "✅ Successfully wrote ride request: $rideId")
            RideStatus(rideId = rideId, status = "REQUESTED")
        } catch (e: Exception) {
            Log.e("Repository", "❌ Failed to write ride request: ${e.message}", e)
            RideStatus(rideId = "error", status = "FAILED")
        }
    }
    suspend fun updatePassengerLocation(rideId: String, loc: GeoPoint) {
        try {
            val payload = mapOf(
                "lat" to loc.lat,
                "lng" to loc.lng,
                "ts" to ServerValue.TIMESTAMP
            )
            db.child(rideId).child("passengerLocation").setValue(payload).await()
            Log.d("Repository", "👤 passengerLocation -> $rideId (${loc.lat},${loc.lng})")
        } catch (e: Exception) {
            Log.e("Repository", "❌ passengerLocation update failed for $rideId: ${e.message}", e)
        }
    }

    suspend fun cancelRide(rideId: String): RideStatus {
        Log.d("Repository", "🚫 Cancelling ride: $rideId")
        db.child(rideId).child("status").setValue("cancelled").await()
        return RideStatus(rideId, status = "CANCELLED")
    }

    fun addRideStatusListener(
        rideId: String,
        onStatus: (String) -> Unit
    ): ValueEventListener {
        val ref: DatabaseReference = db.child(rideId).child("status")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val s = snapshot.getValue(String::class.java) ?: return
                val mapped = when (s.lowercase()) {
                    // server/driver canonical statuses
                    "pending"       -> "REQUESTED"
                    "assigned"      -> "DRIVER_ASSIGNED"
                    "in_progress"   -> "ONGOING"
                    "completed"     -> "COMPLETED"
                    "cancelled"     -> "CANCELLED"
                    // app/UI-style statuses that might be written by driver code
                    "driver_assigned" -> "DRIVER_ASSIGNED"
                    "ongoing"         -> "ONGOING"
                    "started"         -> "ONGOING"
                    else              -> "REQUESTED"
                }
                onStatus(mapped)
            }
            override fun onCancelled(error: DatabaseError) {
                Log.e("Repository", "ride status listener cancelled: ${error.message}")
            }
        }
        ref.addValueEventListener(listener)
        return listener
    }

    fun removeRideStatusListener(rideId: String, listener: ValueEventListener?) {
        if (listener != null) db.child(rideId).child("status").removeEventListener(listener)
    }

    fun addDriverLocationListener(
        rideId: String,
        onLocation: (GeoPoint?) -> Unit     // 👈 make nullable
    ): ValueEventListener {
        val ref = db.child(rideId).child("driverLocation")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                try {
                    val lat = snapshot.child("lat").getValue(Double::class.java)
                        ?: snapshot.child("lat").getValue(Long::class.java)?.toDouble()
                    val lng = snapshot.child("lng").getValue(Double::class.java)
                        ?: snapshot.child("lng").getValue(Long::class.java)?.toDouble()

                    if (lat != null && lng != null) {
                        onLocation(GeoPoint(lat, lng))
                    } else {
                        onLocation(null)  // 👈 tell UI to clear marker
                    }
                } catch (e: Exception) {
                    Log.e("Repository", "driverLocation parse error: ${e.message}", e)
                    onLocation(null)      // 👈 be safe: clear on parse error
                }
            }
            override fun onCancelled(error: DatabaseError) {
                Log.e("Repository", "driverLocation listener cancelled: ${error.message}")
                onLocation(null)          // 👈 clear on cancel, too
            }
        }
        ref.addValueEventListener(listener)
        return listener
    }

    fun removeDriverLocationListener(rideId: String, listener: ValueEventListener?) {
        if (listener != null) db.child(rideId).child("driverLocation").removeEventListener(listener)
    }
}
