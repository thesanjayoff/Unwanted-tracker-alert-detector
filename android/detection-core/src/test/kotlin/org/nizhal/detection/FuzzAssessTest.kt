package org.nizhal.detection

import java.util.Random
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nizhal.bleparsers.TrackerFamily

/**
 * Robustness fuzzing for the follow-detection scorer itself -- not just
 * the BLE parsers. assess() ultimately runs over whatever ended up in
 * the (encrypted, but structurally untrusted-by-construction) sighting
 * history, including degenerate cases a real phone can actually produce:
 * a GPS glitch reporting NaN/Infinity, clock skew producing out-of-order
 * or duplicate timestamps, a single sighting, or thousands of them.
 */
class FuzzAssessTest {
    @Test
    fun `random sighting histories never crash assess or annotateTransitContext`() {
        val random = Random(2024)
        repeat(2_000) {
            val sightings = randomSightings(random)
            val streams = sightings.groupBy { it.identityKey }
            val annotated = annotateTransitContext(streams, windowS = random.nextDouble() * 3600, minFellowTrackers = random.nextInt(10))
            for ((key, list) in annotated) {
                val result = assess(key, list, zones = randomZones(random), sensitivity = randomSensitivity(random))
                assertTrue(result.confidence in 0.0..1.0 || result.confidence.isNaN())
            }
        }
    }

    @Test
    fun `assess never throws on empty or single-item histories`() {
        assess("x", emptyList())
        assess("x", listOf(Sighting("x", TrackerFamily.APPLE_FINDMY, 0.0, null, -60)))
    }

    private fun randomSensitivity(random: Random): String =
        PRESETS.keys.toList()[random.nextInt(PRESETS.size)]

    private fun randomZones(random: Random): List<Zone> {
        if (random.nextBoolean()) return emptyList()
        return listOf(Zone("home", randomLocation(random), random.nextDouble() * 500))
    }

    private fun randomSightings(random: Random): List<Sighting> {
        val identityCount = 1 + random.nextInt(4)
        val identities = (0 until identityCount).map { "fam:$it" }
        val count = random.nextInt(60)
        return (0 until count).map {
            Sighting(
                identityKey = identities[random.nextInt(identities.size)],
                family = TrackerFamily.entries[random.nextInt(TrackerFamily.entries.size)],
                timestamp = randomTimestamp(random),
                location = if (random.nextInt(5) == 0) null else randomLocation(random),
                rssi = random.nextInt(400) - 300,
                motionState = listOf("stationary", "walking", "vehicle", "cycling", "unknown", "garbage").random(random),
            )
        }
    }

    private fun randomTimestamp(random: Random): Double = when (random.nextInt(10)) {
        0 -> Double.NaN
        1 -> Double.POSITIVE_INFINITY
        2 -> Double.NEGATIVE_INFINITY
        3 -> 0.0
        else -> random.nextDouble() * 1e7
    }

    private fun randomLocation(random: Random): Location = when (random.nextInt(10)) {
        0 -> Location(Double.NaN, Double.NaN)
        1 -> Location(Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        else -> Location(random.nextDouble() * 180 - 90, random.nextDouble() * 360 - 180, random.nextDouble() * 500)
    }

    private fun <T> List<T>.random(random: Random): T = this[random.nextInt(this.size)]
}
