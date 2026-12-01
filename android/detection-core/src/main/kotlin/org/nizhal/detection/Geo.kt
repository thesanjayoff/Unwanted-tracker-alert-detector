package org.nizhal.detection

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Minimal geo helpers: just enough for place-clustering and zone checks.
 *
 * No mapping/geocoding dependency on purpose -- this module never leaves
 * the device and never calls any network service.
 */
private const val EARTH_RADIUS_M = 6_371_000.0

data class Location(
    val lat: Double,
    val lon: Double,
    val accuracyM: Double = 50.0,
    val source: String = "unknown", // "gps" | "fused" | "coarse_cell_wifi" | "unknown"
)

fun haversineM(a: Location, b: Location): Double {
    // Hostile/degenerate-input defense: a corrupted GPS fix can hand us a
    // NaN or +/-Infinity coordinate (caught by fuzz testing, see
    // FuzzAssessTest.kt; the Python port has the same guard, found the
    // same way). Treat it as "arbitrarily far away" instead of letting a
    // non-finite result poison every downstream distance comparison --
    // a safe, conservative answer for both place clustering (never
    // merges with it) and zone containment (never treated as inside a
    // zone).
    if (!(a.lat.isFinite() && a.lon.isFinite() && b.lat.isFinite() && b.lon.isFinite())) {
        return Double.POSITIVE_INFINITY
    }

    val lat1 = Math.toRadians(a.lat)
    val lat2 = Math.toRadians(b.lat)
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2).let { it * it } + cos(lat1) * cos(lat2) * sin(dLon / 2).let { it * it }
    return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(maxOf(0.0, h))))
}

/** A user-marked place (home/work) the detector should discount. */
data class Zone(
    val name: String,
    val center: Location,
    val radiusM: Double = 120.0,
) {
    fun contains(loc: Location): Boolean = haversineM(center, loc) <= radiusM
}
