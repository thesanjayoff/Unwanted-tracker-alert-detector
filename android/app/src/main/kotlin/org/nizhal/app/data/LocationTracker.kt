package org.nizhal.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location as AndroidLocation
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import org.nizhal.detection.Location

/**
 * Low-power location tracking using the platform's [LocationManager]
 * directly -- deliberately NOT Google Play Services' Fused Location
 * Provider, to avoid adding that dependency to an app whose whole point
 * is minimizing what can observe the user (see README's dependency
 * notes). This trades away some battery efficiency for a smaller, more
 * auditable dependency footprint.
 *
 * Only used to attach an approximate place to a sighting, at low
 * frequency; see ScanningForegroundService for how often it's asked to
 * update.
 */
class LocationTracker(private val context: Context) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Volatile private var lastLocation: AndroidLocation? = null
    @Volatile private var lastTwo: Pair<AndroidLocation, AndroidLocation>? = null

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: AndroidLocation) {
            lastLocation?.let { previous -> lastTwo = previous to location }
            lastLocation = location
        }

        @Deprecated("Deprecated in API 29+, but still called on older platforms")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    /** Caller must have already checked ACCESS_FINE_LOCATION /
     * ACCESS_COARSE_LOCATION before calling this. */
    @SuppressLint("MissingPermission")
    fun start(minIntervalMs: Long, minDistanceM: Float) {
        val providers = listOfNotNull(
            LocationManager.PASSIVE_PROVIDER.takeIf { locationManager.isProviderEnabled(it) },
            LocationManager.NETWORK_PROVIDER.takeIf { locationManager.isProviderEnabled(it) },
            LocationManager.GPS_PROVIDER.takeIf { locationManager.isProviderEnabled(it) },
        )
        for (provider in providers) {
            runCatching {
                locationManager.requestLocationUpdates(provider, minIntervalMs, minDistanceM, listener, Looper.getMainLooper())
            }
        }
        if (lastLocation == null) {
            lastLocation = providers.firstNotNullOfOrNull { runCatching { locationManager.getLastKnownLocation(it) }.getOrNull() }
        }
    }

    fun stop() {
        runCatching { locationManager.removeUpdates(listener) }
    }

    /** Returns null (degrade gracefully) when no fix is available yet,
     * e.g. indoors or underground -- callers must still record the
     * sighting, just without a place attached (see product rule: work
     * when GPS is unavailable). */
    fun currentLocation(): Location? = lastLocation?.let {
        Location(lat = it.latitude, lon = it.longitude, accuracyM = it.accuracy.toDouble(), source = sourceFor(it))
    }

    /** A coarse, honest motion-state heuristic from GPS/network speed --
     * not a real activity-recognition model (see README limitations):
     * under ~0.5 m/s is "stationary", under ~2.5 m/s is "walking", faster
     * is "vehicle". Falls back to position-delta-over-time when the
     * platform doesn't report a speed value. */
    fun currentMotionState(): String {
        val current = lastLocation ?: return "unknown"
        val speedMps = if (current.hasSpeed() && current.speed > 0f) {
            current.speed.toDouble()
        } else {
            lastTwo?.let { (prev, cur) ->
                val dt = (cur.time - prev.time) / 1000.0
                if (dt > 0) prev.distanceTo(cur) / dt else null
            } ?: return "unknown"
        }
        return when {
            speedMps < 0.5 -> "stationary"
            speedMps < 2.5 -> "walking"
            else -> "vehicle"
        }
    }

    private fun sourceFor(location: AndroidLocation): String = when (location.provider) {
        LocationManager.GPS_PROVIDER -> "gps"
        LocationManager.NETWORK_PROVIDER -> "coarse_cell_wifi"
        LocationManager.PASSIVE_PROVIDER -> "fused"
        else -> "unknown"
    }
}
