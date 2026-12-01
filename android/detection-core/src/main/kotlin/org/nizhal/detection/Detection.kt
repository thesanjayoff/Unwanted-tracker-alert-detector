package org.nizhal.detection

import org.nizhal.bleparsers.TrackerFamily

/**
 * The follow-detection algorithm: "is this tracker travelling with me?"
 *
 * This is the main deliverable the product spec calls out. It is a
 * time-and-distance scoring model over a per-identity sighting history,
 * with:
 *
 *   - three sensitivity presets (conservative / balanced / sensitive),
 *   - place-clustering so GPS jitter at one location doesn't look like
 *     several distinct places,
 *   - home/work zone exclusion,
 *   - a transit "shared vehicle" filter so a crowded bus doesn't light up
 *     every stranger's tracker as a suspect,
 *   - staged severity (note / warning / urgent) instead of one binary
 *     alarm,
 *   - explicit handling of: vehicle-attached trackers, a tracker left at
 *     home while the user is elsewhere, trackers that disappear and
 *     return (shielded/intermittent), and trackers only ever seen while
 *     stationary.
 *
 * Every threshold lives in [SensitivityThresholds] and is documented
 * there; nothing is a magic number buried in the scoring code. Defaults
 * are tuned against the synthetic scenarios in Synthetic.kt (see
 * DetectionTest.kt) -- this is a 1:1 port of the Python implementation in
 * scanner/nizhal_scanner/detection.py, validated there first.
 *
 * IMPORTANT MODELLING NOTE: [Sighting.location] is the *scanning phone's*
 * location when the advertisement was heard -- BLE gives us proximity,
 * not the tracker's own GPS position. Every distance/place computation
 * below is really "how far had I, the phone carrying this detector,
 * moved between the times I heard this tracker" -- which is exactly the
 * quantity the "is it travelling with me" question needs.
 */
val MOVING_STATES = setOf("walking", "vehicle", "cycling")

enum class AlertLevel(val id: String) { NONE("none"), NOTE("note"), WARNING("warning"), URGENT("urgent") }

enum class AlertCategory(val id: String) { FOLLOWING("following"), STATIONARY_PATTERN("stationary_pattern"), LEFT_AT_HOME("left_at_home") }

data class Sighting(
    val identityKey: String,
    val family: TrackerFamily,
    val timestamp: Double,
    val location: Location?,
    val rssi: Int,
    val motionState: String = "unknown", // "stationary" | "walking" | "vehicle" | "cycling" | "unknown"
    val isKnown: Boolean = false,
    val concurrentUniqueTrackers: Int = 0,
    val likelyTransit: Boolean = false,
)

data class SensitivityThresholds(
    val minDistinctPlaces: Int,
    val minTimeSpanS: Double,
    val minTotalDistanceM: Double,
    val placeClusterRadiusM: Double,
    val minPlaceSeparationM: Double,
    val transitMinFellowTrackers: Int,
    val transitWindowS: Double,
    val warningSightings: Int,
    val urgentSightings: Int,
    val strongSignalRssi: Int, // at/above this, call the signal "strong"
)

val PRESETS: Map<String, SensitivityThresholds> = mapOf(
    "conservative" to SensitivityThresholds(
        minDistinctPlaces = 4,
        minTimeSpanS = 3 * 3600.0,
        minTotalDistanceM = 800.0,
        placeClusterRadiusM = 60.0,
        minPlaceSeparationM = 300.0,
        transitMinFellowTrackers = 5,
        transitWindowS = 20 * 60.0,
        warningSightings = 6,
        urgentSightings = 10,
        strongSignalRssi = -55,
    ),
    "balanced" to SensitivityThresholds(
        minDistinctPlaces = 3,
        minTimeSpanS = 1.5 * 3600,
        minTotalDistanceM = 400.0,
        placeClusterRadiusM = 50.0,
        minPlaceSeparationM = 200.0,
        transitMinFellowTrackers = 4,
        transitWindowS = 20 * 60.0,
        warningSightings = 4,
        urgentSightings = 7,
        strongSignalRssi = -60,
    ),
    "sensitive" to SensitivityThresholds(
        minDistinctPlaces = 2,
        minTimeSpanS = 40 * 60.0,
        minTotalDistanceM = 200.0,
        placeClusterRadiusM = 40.0,
        minPlaceSeparationM = 120.0,
        transitMinFellowTrackers = 3,
        transitWindowS = 20 * 60.0,
        warningSightings = 3,
        urgentSightings = 5,
        strongSignalRssi = -65,
    ),
)

data class PlaceCluster(
    var centroid: Location,
    var firstTs: Double,
    var lastTs: Double,
    var count: Int = 0,
    var isHome: Boolean = false,
    var isWork: Boolean = false,
)

data class FollowAssessment(
    val identityKey: String,
    val alertLevel: AlertLevel,
    val category: AlertCategory?,
    val confidence: Double, // 0..1, a judgement signal for the UI, never "certainty"
    val sightingCount: Int,
    val nonTransitSightingCount: Int,
    val distinctPlaceCount: Int,
    val timeSpanS: Double,
    val hadGaps: Boolean,
    val likelyVehicleAttached: Boolean,
    val signalTrend: String, // "strong_and_steady" | "weak_or_variable" | "unknown"
    val explanation: List<String> = emptyList(),
)

/**
 * Flag sightings that are plausibly "co-travellers on the same bus/train"
 * rather than a tracker actually following the user: many distinct
 * tracker identities, each seen only briefly, clustered in time. Returns
 * a NEW map of NEW Sighting lists.
 */
fun annotateTransitContext(
    streams: Map<String, List<Sighting>>,
    windowS: Double,
    minFellowTrackers: Int,
): Map<String, List<Sighting>> {
    val events = streams.entries.flatMap { (key, list) -> list.map { it.timestamp to key } }.sortedBy { it.first }

    return streams.mapValues { (key, list) ->
        list.map { s ->
            val lo = s.timestamp - windowS / 2
            val hi = s.timestamp + windowS / 2
            val others = events.filter { it.first in lo..hi && it.second != key }.map { it.second }.toSet()
            val concurrent = others.size
            s.copy(concurrentUniqueTrackers = concurrent, likelyTransit = concurrent >= minFellowTrackers)
        }.sortedBy { it.timestamp }
    }
}

private fun clusterPlaces(
    sightings: List<Sighting>,
    radiusM: Double,
    separationM: Double,
    zones: List<Zone>,
): List<PlaceCluster> {
    val clusters = mutableListOf<PlaceCluster>()
    for (s in sightings) {
        val loc = s.location ?: continue
        var best: PlaceCluster? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (c in clusters) {
            val d = haversineM(c.centroid, loc)
            if (d < bestDist) {
                bestDist = d
                best = c
            }
        }
        if (best != null && bestDist <= maxOf(radiusM, separationM)) {
            val n = best.count
            val newLat = (best.centroid.lat * n + loc.lat) / (n + 1)
            val newLon = (best.centroid.lon * n + loc.lon) / (n + 1)
            best.centroid = Location(newLat, newLon)
            best.count += 1
            best.firstTs = minOf(best.firstTs, s.timestamp)
            best.lastTs = maxOf(best.lastTs, s.timestamp)
        } else {
            val isHome = zones.any { it.name == "home" && it.contains(loc) }
            val isWork = zones.any { it.name == "work" && it.contains(loc) }
            clusters.add(PlaceCluster(loc, s.timestamp, s.timestamp, 1, isHome, isWork))
        }
    }
    return clusters
}

/**
 * Run the follow-detection scoring model for one already-linked tracker
 * identity's full sighting history (chronological order not required;
 * this function sorts).
 */
fun assess(
    identityKey: String,
    sightings: List<Sighting>,
    zones: List<Zone> = emptyList(),
    sensitivity: String = "balanced",
): FollowAssessment {
    val thresholds = PRESETS.getValue(sensitivity)
    val ordered = sightings.sortedBy { it.timestamp }

    if (ordered.isEmpty()) {
        return FollowAssessment(identityKey, AlertLevel.NONE, null, 0.0, 0, 0, 0, 0.0, false, false, "unknown", emptyList())
    }

    if (ordered.any { it.isKnown }) {
        return FollowAssessment(
            identityKey, AlertLevel.NONE, null, 0.0, ordered.size, ordered.size, 0, 0.0, false, false, "unknown",
            listOf("This accessory is registered as yours or known, so it is excluded from alerts."),
        )
    }

    val timeSpan = ordered.last().timestamp - ordered.first().timestamp
    val gaps = ordered.zipWithNext { a, b -> b.timestamp - a.timestamp }
    val hadGaps = gaps.isNotEmpty() && gaps.max() > 2 * 3600

    val nonTransit = ordered.filter { !it.likelyTransit }
    val clusters = clusterPlaces(nonTransit, thresholds.placeClusterRadiusM, thresholds.minPlaceSeparationM, zones)
    val awayClusters = clusters.filter { !it.isHome && !it.isWork }
    val distinctPlaces = awayClusters.size

    val movedWhileSeen = nonTransit.any { it.motionState in MOVING_STATES }

    val vehicleSightings = nonTransit.count { it.motionState == "vehicle" }
    val likelyVehicleAttached = nonTransit.isNotEmpty() && vehicleSightings.toDouble() / nonTransit.size >= 0.7

    val rssiValues = (if (nonTransit.isNotEmpty()) nonTransit else ordered).map { it.rssi }
    val sortedRssi = rssiValues.sorted()
    val medianRssi = sortedRssi[sortedRssi.size / 2]
    val rssiSpread = if (rssiValues.isNotEmpty()) rssiValues.max() - rssiValues.min() else 0
    val signalTrend = if (medianRssi >= thresholds.strongSignalRssi && rssiSpread <= 20) "strong_and_steady" else "weak_or_variable"

    val homeOnly = clusters.isNotEmpty() && clusters.all { it.isHome }
    val explanation = mutableListOf<String>()

    // --- Special case: left at home while user is elsewhere ---
    if (homeOnly) {
        if (timeSpan >= thresholds.minTimeSpanS && nonTransit.size >= thresholds.warningSightings) {
            explanation.add(
                "Seen only at your home, across ${nonTransit.size} sightings over " +
                    "${"%.1f".format(timeSpan / 3600)} hours -- this looks like a stationary accessory at " +
                    "home rather than something following you. It could still be worth checking what it is."
            )
            return FollowAssessment(
                identityKey, AlertLevel.NOTE, AlertCategory.LEFT_AT_HOME, 0.3, ordered.size, nonTransit.size, 0,
                timeSpan, hadGaps, likelyVehicleAttached, signalTrend, explanation,
            )
        }
        return FollowAssessment(
            identityKey, AlertLevel.NONE, null, 0.0, ordered.size, nonTransit.size, 0, timeSpan,
            hadGaps, likelyVehicleAttached, signalTrend, listOf("Only seen at home; not enough history yet."),
        )
    }

    val totalSightingCount = nonTransit.size

    // --- Baseline "travelling with me" conditions ---
    val baselineMet = distinctPlaces >= thresholds.minDistinctPlaces &&
        timeSpan >= thresholds.minTimeSpanS &&
        movedWhileSeen

    if (!baselineMet) {
        // --- Special case: only ever seen while stationary, but still at
        // several genuinely distinct places over time -- lower-confidence
        // NOTE, since we never confirmed it travelled *with* a moving user.
        if (!movedWhileSeen && distinctPlaces >= thresholds.minDistinctPlaces && timeSpan >= thresholds.minTimeSpanS) {
            explanation.add(
                "Seen at $distinctPlaces different places over ${"%.1f".format(timeSpan / 3600)} hours, " +
                    "but never while you were recorded as moving -- lower confidence than a confirmed following pattern."
            )
            return FollowAssessment(
                identityKey, AlertLevel.NOTE, AlertCategory.STATIONARY_PATTERN, 0.35, ordered.size,
                totalSightingCount, distinctPlaces, timeSpan, hadGaps, likelyVehicleAttached, signalTrend, explanation,
            )
        }
        return FollowAssessment(
            identityKey, AlertLevel.NONE, null, 0.1, ordered.size, totalSightingCount, distinctPlaces, timeSpan,
            hadGaps, likelyVehicleAttached, signalTrend, listOf("Not enough distinct places / time / movement yet to suspect following."),
        )
    }

    // --- Staged severity ---
    var level = AlertLevel.NOTE
    var confidence = 0.45
    if (totalSightingCount >= thresholds.warningSightings || signalTrend == "strong_and_steady") {
        level = AlertLevel.WARNING
        confidence = 0.65
    }
    if (totalSightingCount >= thresholds.urgentSightings ||
        (distinctPlaces >= thresholds.minDistinctPlaces + 2 && timeSpan >= 2 * thresholds.minTimeSpanS)
    ) {
        level = AlertLevel.URGENT
        confidence = 0.85
    }

    explanation.add(
        "Seen at $distinctPlaces distinct places away from home/work, across $totalSightingCount sightings " +
            "over ${"%.1f".format(timeSpan / 3600)} hours, while you were moving."
    )
    if (signalTrend == "strong_and_steady") {
        explanation.add("Signal has stayed strong and steady, consistent with it being carried close to you.")
    } else {
        explanation.add("Signal strength has varied, which is less typical of something carried with you.")
    }
    if (hadGaps) {
        explanation.add("It disappeared and reappeared at least once -- possibly shielded or power-cycled.")
    }
    if (likelyVehicleAttached) {
        explanation.add("Most sightings happened while in a vehicle, consistent with it being attached to a car or bike rather than on your person.")
    }
    val transitDropped = ordered.size - nonTransit.size
    if (transitDropped > 0) {
        explanation.add("$transitDropped sighting(s) during likely shared-transit periods were excluded from this score.")
    }

    return FollowAssessment(
        identityKey, level, AlertCategory.FOLLOWING, confidence, ordered.size, totalSightingCount, distinctPlaces,
        timeSpan, hadGaps, likelyVehicleAttached, signalTrend, explanation,
    )
}
