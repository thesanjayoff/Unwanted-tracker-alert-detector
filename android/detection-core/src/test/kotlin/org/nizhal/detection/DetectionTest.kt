package org.nizhal.detection

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class DetectionTest {
    private fun assessAll(
        scenario: SyntheticScenario,
        sensitivity: String = "balanced",
        transitFilter: Boolean = true,
    ): Map<String, FollowAssessment> {
        var streams = scenario.streams
        if (transitFilter) {
            val thresholds = PRESETS.getValue(sensitivity)
            streams = annotateTransitContext(streams, thresholds.transitWindowS, thresholds.transitMinFellowTrackers)
        }
        return streams.mapValues { (key, sightings) -> assess(key, sightings, scenario.zones, sensitivity) }
    }

    @Test
    fun `following on foot triggers alert`() {
        val results = assessAll(scenarioFollowingOnFoot())
        val result = results.getValue("tracker-1")
        assertTrue(result.alertLevel == AlertLevel.WARNING || result.alertLevel == AlertLevel.URGENT)
        assertEquals(AlertCategory.FOLLOWING, result.category)
        assertTrue(result.distinctPlaceCount >= 2)
        assertTrue(result.explanation.isNotEmpty())
    }

    @Test
    fun `shared bus ride does not trigger`() {
        val results = assessAll(scenarioSharedBusRide())
        for ((key, result) in results) {
            assertEquals(AlertLevel.NONE, result.alertLevel, "$key unexpectedly alerted: ${result.explanation}")
        }
    }

    @Test
    fun `followed after leaving bus triggers only for follower`() {
        val results = assessAll(scenarioFollowedAfterLeavingBus())
        val follower = results.getValue("stranger-0")
        assertTrue(follower.alertLevel != AlertLevel.NONE)
        for ((key, result) in results) {
            if (key != "stranger-0") {
                assertEquals(AlertLevel.NONE, result.alertLevel, "$key unexpectedly alerted")
            }
        }
    }

    @Test
    fun `office day with colleagues does not trigger`() {
        val results = assessAll(scenarioOfficeDayWithColleagues())
        for ((key, result) in results) {
            assertEquals(AlertLevel.NONE, result.alertLevel, "$key unexpectedly alerted (work-zone exclusion failed)")
        }
    }

    @Test
    fun `known family tracker never alerts`() {
        val results = assessAll(scenarioHomeWithFamilyTrackers())
        assertEquals(AlertLevel.NONE, results.getValue("family-tag").alertLevel)

        val unknown = results.getValue("unknown-home-tag")
        assertTrue(unknown.alertLevel == AlertLevel.NONE || unknown.alertLevel == AlertLevel.NOTE)
        if (unknown.alertLevel == AlertLevel.NOTE) {
            assertEquals(AlertCategory.LEFT_AT_HOME, unknown.category)
        }
    }

    @Test
    fun `vehicle attached tracker triggers and is labelled`() {
        val results = assessAll(scenarioVehicleAttachedTracker())
        val result = results.getValue("car-tracker")
        assertTrue(result.alertLevel != AlertLevel.NONE)
        assertTrue(result.likelyVehicleAttached)
    }

    @Test
    fun `intermittent tracker still detected despite gaps`() {
        val results = assessAll(scenarioIntermittentShieldedTracker())
        val result = results.getValue("shielded-tracker")
        assertTrue(result.alertLevel != AlertLevel.NONE)
        assertTrue(result.hadGaps)
    }

    @Test
    fun `stationary only tracker gets lower confidence note`() {
        val results = assessAll(scenarioStationaryOnlyTracker())
        val result = results.getValue("stationary-tracker")
        assertTrue(result.alertLevel == AlertLevel.NONE || result.alertLevel == AlertLevel.NOTE)
        if (result.alertLevel == AlertLevel.NOTE) {
            assertEquals(AlertCategory.STATIONARY_PATTERN, result.category)
            assertTrue(result.confidence < 0.5)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["conservative", "balanced", "sensitive"])
    fun `all scenarios run without error at every sensitivity`(sensitivity: String) {
        for (builder in ALL_SCENARIOS) {
            assessAll(builder(1), sensitivity = sensitivity) // must not throw
        }
    }

    @Test
    fun `sensitive preset is at least as eager as conservative`() {
        val scenario = scenarioFollowingOnFoot()
        val conservative = assessAll(scenario, sensitivity = "conservative").getValue("tracker-1")
        val sensitive = assessAll(scenario, sensitivity = "sensitive").getValue("tracker-1")
        val order = mapOf(AlertLevel.NONE to 0, AlertLevel.NOTE to 1, AlertLevel.WARNING to 2, AlertLevel.URGENT to 3)
        assertTrue(order.getValue(sensitive.alertLevel) >= order.getValue(conservative.alertLevel))
    }
}
