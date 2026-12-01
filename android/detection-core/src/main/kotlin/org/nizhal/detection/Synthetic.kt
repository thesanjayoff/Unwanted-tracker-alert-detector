package org.nizhal.detection

import kotlin.math.cos
import kotlin.random.Random
import org.nizhal.bleparsers.TrackerFamily

/**
 * Synthetic sighting-scenario generator -- a 1:1 port of
 * scanner/nizhal_scanner/synthetic.py, so the same named scenarios from
 * the product spec validate the Kotlin follow-detection port against the
 * identical situations already validated in Python.
 */
private val ORIGIN = Location(lat = 13.0827, lon = 80.2707) // Chennai, arbitrary
private const val M_PER_DEG_LAT = 111_320.0

fun offset(base: Location, northM: Double, eastM: Double): Location {
    val dLat = northM / M_PER_DEG_LAT
    val dLon = eastM / (M_PER_DEG_LAT * cos(Math.toRadians(base.lat)))
    return Location(base.lat + dLat, base.lon + dLon)
}

data class SyntheticScenario(
    val name: String,
    val streams: Map<String, List<Sighting>>,
    val zones: List<Zone>,
    val description: String = "",
)

private fun noisy(loc: Location, rng: Random, jitterM: Double = 8.0): Location =
    offset(loc, rng.nextDouble(-jitterM, jitterM), rng.nextDouble(-jitterM, jitterM))

fun scenarioFollowingOnFoot(seed: Int = 1): SyntheticScenario {
    val rng = Random(seed)
    val home = ORIGIN
    val placeA = offset(home, 350.0, 50.0)
    val placeB = offset(home, 350.0, 500.0)
    val placeC = offset(home, 350.0, 950.0)
    val t0 = 1_700_000_000.0

    val sightings = mutableListOf<Sighting>()
    val waypoints = listOf(home, placeA, placeA, placeB, placeB, placeC, placeC, home)
    for ((i, wp) in waypoints.withIndex()) {
        repeat(4) {
            val ts = t0 + i * 1200 + rng.nextDouble(0.0, 300.0)
            sightings.add(Sighting("", TrackerFamily.APPLE_FINDMY, ts, noisy(wp, rng), rng.nextInt(-58, -49), "walking"))
        }
    }
    sightings.sortBy { it.timestamp }
    val zones = listOf(Zone("home", home, radiusM = 100.0))
    return SyntheticScenario("following_on_foot", mapOf("tracker-1" to sightings), zones,
        "Tracker travels with the user across home -> place A -> place B -> place C -> home.")
}

fun scenarioSharedBusRide(seed: Int = 2): SyntheticScenario {
    val rng = Random(seed)
    val home = ORIGIN
    val t0 = 1_700_100_000.0
    val route = (0 until 6).map { offset(home, 200.0 * it, 30.0 * it) }

    val streams = mutableMapOf<String, List<Sighting>>()
    for (n in 0 until 6) {
        val key = "stranger-$n"
        val sightings = mutableListOf<Sighting>()
        val hops = route.subList(0, rng.nextInt(2, 6))
        for ((i, wp) in hops.withIndex()) {
            val ts = t0 + i * 180 + rng.nextDouble(0.0, 60.0)
            sightings.add(Sighting("", TrackerFamily.APPLE_FINDMY, ts, noisy(wp, rng), rng.nextInt(-75, -59), "vehicle"))
        }
        streams[key] = sightings
    }
    return SyntheticScenario("shared_bus_ride", streams, listOf(Zone("home", home, radiusM = 100.0)),
        "Six strangers' trackers, each briefly co-present on one bus ride, never seen again.")
}

fun scenarioFollowedAfterLeavingBus(seed: Int = 3): SyntheticScenario {
    val bus = scenarioSharedBusRide(seed)
    val rng = Random(seed + 1)
    val home = ORIGIN
    val afterBusPlaces = listOf(offset(home, 900.0, 900.0), offset(home, 1400.0, 1100.0), offset(home, 1900.0, 1300.0))
    val t0 = 1_700_100_000.0 + 1200

    val followerKey = "stranger-0"
    val extra = bus.streams[followerKey]!!.toMutableList()
    for ((i, wp) in afterBusPlaces.withIndex()) {
        repeat(3) {
            val ts = t0 + i * 3000 + rng.nextDouble(0.0, 300.0)
            extra.add(Sighting("", TrackerFamily.APPLE_FINDMY, ts, noisy(wp, rng), rng.nextInt(-58, -51), "walking"))
        }
    }
    val streams = bus.streams.toMutableMap()
    streams[followerKey] = extra.sortedBy { it.timestamp }
    return SyntheticScenario("followed_after_leaving_bus", streams, bus.zones,
        "One bus co-traveller keeps appearing at several more places after the user disembarks.")
}

fun scenarioOfficeDayWithColleagues(seed: Int = 4): SyntheticScenario {
    val rng = Random(seed)
    val home = ORIGIN
    val office = offset(home, 2500.0, 1500.0)
    val t0 = 1_700_200_000.0

    val streams = mutableMapOf<String, List<Sighting>>()
    for (n in 0 until 3) {
        val key = "colleague-$n"
        val sightings = (0 until 10).map { i ->
            val ts = t0 + i * 1800 + rng.nextDouble(0.0, 200.0)
            Sighting("", TrackerFamily.GOOGLE_FINDHUB, ts, noisy(office, rng, jitterM = 20.0), rng.nextInt(-70, -54), "stationary")
        }
        streams[key] = sightings
    }
    return SyntheticScenario(
        "office_day_with_colleagues", streams,
        listOf(Zone("home", home, radiusM = 100.0), Zone("work", office, radiusM = 150.0)),
        "Colleagues' trackers seen all day, but only ever inside the marked work zone.",
    )
}

fun scenarioHomeWithFamilyTrackers(seed: Int = 5): SyntheticScenario {
    val rng = Random(seed)
    val home = ORIGIN
    val t0 = 1_700_300_000.0

    val familyTracker = (0 until 20).map { i ->
        Sighting("", TrackerFamily.SAMSUNG_SMARTTAG, t0 + i * 3600, noisy(home, rng), rng.nextInt(-60, -49), "stationary", isKnown = true)
    }
    val unknownHomeTracker = (0 until 20).map { i ->
        Sighting("", TrackerFamily.DULT_GENERIC, t0 + i * 3600, noisy(home, rng), rng.nextInt(-65, -54), "stationary")
    }
    return SyntheticScenario(
        "home_with_family_trackers",
        mapOf("family-tag" to familyTracker, "unknown-home-tag" to unknownHomeTracker),
        listOf(Zone("home", home, radiusM = 100.0)),
        "A registered family tracker and one unregistered tracker, both only ever seen at home.",
    )
}

fun scenarioVehicleAttachedTracker(seed: Int = 6): SyntheticScenario {
    val rng = Random(seed)
    val home = ORIGIN
    val stops = listOf(offset(home, 600.0, 200.0), offset(home, 1200.0, -300.0), offset(home, 1800.0, 400.0))
    val t0 = 1_700_400_000.0

    val sightings = mutableListOf<Sighting>()
    for ((i, wp) in (listOf(home) + stops + listOf(home)).withIndex()) {
        repeat(3) {
            val ts = t0 + i * 2400 + rng.nextDouble(0.0, 200.0)
            sightings.add(Sighting("", TrackerFamily.TILE, ts, noisy(wp, rng), rng.nextInt(-62, -49), "vehicle"))
        }
    }
    return SyntheticScenario("vehicle_attached_tracker", mapOf("car-tracker" to sightings.sortedBy { it.timestamp }),
        listOf(Zone("home", home, radiusM = 100.0)), "A tracker planted on a car, present at every stop on a multi-stop drive.")
}

fun scenarioIntermittentShieldedTracker(seed: Int = 7): SyntheticScenario {
    val rng = Random(seed)
    val home = ORIGIN
    val places = listOf(offset(home, 400.0, 100.0), offset(home, 900.0, 600.0), offset(home, 1500.0, 1200.0))
    val t0 = 1_700_500_000.0

    val sightings = mutableListOf<Sighting>()
    for ((i, wp) in places.withIndex()) {
        repeat(3) {
            // A big (10h) gap between each group simulates the tracker
            // being shielded (e.g. in a bag) or losing power intermittently.
            val ts = t0 + i * 10 * 3600 + rng.nextDouble(0.0, 300.0)
            sightings.add(Sighting("", TrackerFamily.APPLE_FINDMY, ts, noisy(wp, rng), rng.nextInt(-60, -51), "walking"))
        }
    }
    return SyntheticScenario("intermittent_shielded_tracker", mapOf("shielded-tracker" to sightings.sortedBy { it.timestamp }),
        listOf(Zone("home", home, radiusM = 100.0)), "A tracker that goes quiet for ~10h stretches between appearances.")
}

fun scenarioStationaryOnlyTracker(seed: Int = 8): SyntheticScenario {
    val rng = Random(seed)
    val home = ORIGIN
    val places = listOf(offset(home, 500.0, 0.0), offset(home, 1000.0, 500.0), offset(home, 1500.0, 1000.0))
    val t0 = 1_700_600_000.0

    val sightings = mutableListOf<Sighting>()
    for ((i, wp) in places.withIndex()) {
        repeat(4) {
            val ts = t0 + i * 3600 + rng.nextDouble(0.0, 200.0)
            sightings.add(Sighting("", TrackerFamily.GOOGLE_FINDHUB, ts, noisy(wp, rng), rng.nextInt(-65, -54), "stationary"))
        }
    }
    return SyntheticScenario("stationary_only_tracker", mapOf("stationary-tracker" to sightings.sortedBy { it.timestamp }),
        listOf(Zone("home", home, radiusM = 100.0)), "Tracker seen at several distinct places, but never while the phone was moving.")
}

val ALL_SCENARIOS: List<(Int) -> SyntheticScenario> = listOf(
    ::scenarioFollowingOnFoot,
    ::scenarioSharedBusRide,
    ::scenarioFollowedAfterLeavingBus,
    ::scenarioOfficeDayWithColleagues,
    ::scenarioHomeWithFamilyTrackers,
    ::scenarioVehicleAttachedTracker,
    ::scenarioIntermittentShieldedTracker,
    ::scenarioStationaryOnlyTracker,
)
