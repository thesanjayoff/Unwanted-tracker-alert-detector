package org.nizhal.app.demo

import kotlin.math.cos
import org.nizhal.app.data.TrackerRepository
import org.nizhal.bleparsers.TrackerFamily
import org.nizhal.detection.Location

/**
 * Seeds realistic-looking demo data so the UI (alert history, sighting
 * map, the "why" explanation) has something to show without any real
 * BLE tracker hardware -- product rule: "seed demo data for first-run
 * UI with no hardware". This is NEVER run automatically; it's reachable
 * only from a settings action the user explicitly taps, and it labels
 * what it created so it's obviously not a real alert about a real
 * tracker.
 *
 * Deliberately NOT a port of scanner/nizhal_scanner/synthetic.py's exact
 * scenarios (those exist to validate detection thresholds in tests) --
 * this is a much simpler, self-contained generator whose only job is to
 * make the screens look populated, timed to end "now" so it reads as a
 * live demo rather than stale fixture data.
 */
object DemoDataSeeder {
    private val ORIGIN = Location(lat = 13.0827, lon = 80.2707) // Chennai, arbitrary
    private const val M_PER_DEG_LAT = 111_320.0

    private fun offset(base: Location, northM: Double, eastM: Double): Location {
        val dLat = northM / M_PER_DEG_LAT
        val dLon = eastM / (M_PER_DEG_LAT * cos(Math.toRadians(base.lat)))
        return Location(base.lat + dLat, base.lon + dLon)
    }

    suspend fun seed(repository: TrackerRepository) {
        val now = System.currentTimeMillis() / 1000.0
        seedFollowingTracker(repository, now)
        seedBenignHomeTracker(repository, now)
    }

    /** A tracker that rode along across three places over several hours --
     * should read as a WARNING or URGENT alert once assessed. */
    private suspend fun seedFollowingTracker(repository: TrackerRepository, now: Double) {
        val identityKey = "${TrackerFamily.APPLE_FINDMY.id}:demo0001followingf"
        val home = ORIGIN
        val placeA = offset(home, 350.0, 50.0)
        val placeB = offset(home, 350.0, 500.0)
        val placeC = offset(home, 350.0, 950.0)
        val start = now - 5 * 3600.0

        val waypoints = listOf(home, placeA, placeA, placeB, placeB, placeC, placeC, home)
        var t = start
        for (wp in waypoints) {
            repeat(4) {
                repository.seedSighting(
                    identityKey = identityKey,
                    family = TrackerFamily.APPLE_FINDMY.id,
                    timestamp = t,
                    location = offset(wp, (-8..8).random().toDouble(), (-8..8).random().toDouble()),
                    rssi = (-65..-45).random(),
                    motionState = if (wp == home) "stationary" else "walking",
                )
                t += 180.0
            }
        }
    }

    /** A tracker only ever seen at home -- should read as "no concern" /
     * a low-confidence note at most, to show the UI doesn't cry wolf. */
    private suspend fun seedBenignHomeTracker(repository: TrackerRepository, now: Double) {
        val identityKey = "${TrackerFamily.SAMSUNG_SMARTTAG.id}:demo0002benignhome"
        val start = now - 30 * 3600.0
        var t = start
        while (t < now) {
            repository.seedSighting(
                identityKey = identityKey,
                family = TrackerFamily.SAMSUNG_SMARTTAG.id,
                timestamp = t,
                location = offset(ORIGIN, (-5..5).random().toDouble(), (-5..5).random().toDouble()),
                rssi = (-70..-50).random(),
                motionState = "stationary",
            )
            t += 1800.0
        }
    }
}
