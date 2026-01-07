# GoraSwyftPassenger (Passenger App - Stubbed Directions)

Minimal, runnable Android app (Kotlin) for the GORA/SWYFT Passenger client:
- Google Maps SDK, Places Autocomplete
- Location permission + My Location
- Pick pickup (long-press) and destination (search)
- Draws stubbed route polyline (straight interpolation)
- Fare estimate + request/cancel ride scaffolding

## Setup
1. In Google Cloud Console, enable:
   - Maps SDK for Android, Places API (and later Directions API)
2. In your project `local.properties`, add:
   ```
   MAPS_API_KEY=AIza...your_key...
   ```
3. Open this project in Android Studio (Ladybug/Koala).
4. Run on a device with Google Play Services.

## Replace Stub Directions
- Implement a real call in `StubDirectionsService` using the Directions API.
- Decode the `overview_polyline` and feed points to `RideViewModel._route`.

## Backend Hooks
- `Repository` contains Retrofit stubs that you can switch to your API Gateway.