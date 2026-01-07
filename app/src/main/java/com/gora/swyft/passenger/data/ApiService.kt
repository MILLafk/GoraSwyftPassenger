package com.gora.swyft.passenger.data

import com.gora.swyft.passenger.model.*
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

interface ApiService {
    @POST("rides/quote")
    suspend fun getQuote(@Body body: RideRequest): RideQuote

    @POST("rides/request")
    suspend fun requestRide(@Body body: RideRequest): RideStatus

    @POST("rides/{id}/cancel")
    suspend fun cancelRide(@Path("id") rideId: String): RideStatus

    @GET("rides/{id}/status")
    suspend fun rideStatus(@Path("id") rideId: String): RideStatus
}