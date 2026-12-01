import pytest

from nizhal_scanner import synthetic
from nizhal_scanner.detection import AlertCategory, AlertLevel, PRESETS, annotate_transit_context, assess


def _assess_all(scenario, sensitivity="balanced", transit_filter=True):
    streams = scenario.streams
    if transit_filter:
        thresholds = PRESETS[sensitivity]
        streams = annotate_transit_context(streams, thresholds.transit_window_s, thresholds.transit_min_fellow_trackers)
    return {
        key: assess(key, sightings, zones=scenario.zones, sensitivity=sensitivity)
        for key, sightings in streams.items()
    }


def test_following_on_foot_triggers_alert():
    scenario = synthetic.scenario_following_on_foot()
    results = _assess_all(scenario)
    result = results["tracker-1"]
    assert result.alert_level in (AlertLevel.WARNING, AlertLevel.URGENT)
    assert result.category == AlertCategory.FOLLOWING
    assert result.distinct_place_count >= 2
    assert result.explanation


def test_shared_bus_ride_does_not_trigger():
    scenario = synthetic.scenario_shared_bus_ride()
    results = _assess_all(scenario)
    for key, result in results.items():
        assert result.alert_level == AlertLevel.NONE, f"{key} unexpectedly alerted: {result.explanation}"


def test_followed_after_leaving_bus_triggers_only_for_follower():
    scenario = synthetic.scenario_followed_after_leaving_bus()
    results = _assess_all(scenario)
    follower = results["stranger-0"]
    assert follower.alert_level in (AlertLevel.NOTE, AlertLevel.WARNING, AlertLevel.URGENT)
    for key, result in results.items():
        if key != "stranger-0":
            assert result.alert_level == AlertLevel.NONE, f"{key} unexpectedly alerted"


def test_office_day_with_colleagues_does_not_trigger():
    scenario = synthetic.scenario_office_day_with_colleagues()
    results = _assess_all(scenario)
    for key, result in results.items():
        assert result.alert_level == AlertLevel.NONE, f"{key} unexpectedly alerted (work-zone exclusion failed)"


def test_known_family_tracker_never_alerts():
    scenario = synthetic.scenario_home_with_family_trackers()
    results = _assess_all(scenario)
    assert results["family-tag"].alert_level == AlertLevel.NONE

    unknown = results["unknown-home-tag"]
    assert unknown.alert_level in (AlertLevel.NONE, AlertLevel.NOTE)
    if unknown.alert_level == AlertLevel.NOTE:
        assert unknown.category == AlertCategory.LEFT_AT_HOME


def test_vehicle_attached_tracker_triggers_and_is_labelled():
    scenario = synthetic.scenario_vehicle_attached_tracker()
    results = _assess_all(scenario)
    result = results["car-tracker"]
    assert result.alert_level != AlertLevel.NONE
    assert result.likely_vehicle_attached is True


def test_intermittent_tracker_still_detected_despite_gaps():
    scenario = synthetic.scenario_intermittent_shielded_tracker()
    results = _assess_all(scenario)
    result = results["shielded-tracker"]
    assert result.alert_level != AlertLevel.NONE
    assert result.had_gaps is True


def test_stationary_only_tracker_gets_lower_confidence_note():
    scenario = synthetic.scenario_stationary_only_tracker()
    results = _assess_all(scenario)
    result = results["stationary-tracker"]
    assert result.alert_level in (AlertLevel.NONE, AlertLevel.NOTE)
    if result.alert_level == AlertLevel.NOTE:
        assert result.category == AlertCategory.STATIONARY_PATTERN
        assert result.confidence < 0.5


@pytest.mark.parametrize("sensitivity", ["conservative", "balanced", "sensitive"])
def test_all_scenarios_run_without_error_at_every_sensitivity(sensitivity):
    for builder in synthetic.ALL_SCENARIOS:
        scenario = builder()
        _assess_all(scenario, sensitivity=sensitivity)  # must not raise


def test_sensitive_preset_is_at_least_as_eager_as_conservative():
    scenario = synthetic.scenario_following_on_foot()
    conservative = _assess_all(scenario, sensitivity="conservative")["tracker-1"]
    sensitive = _assess_all(scenario, sensitivity="sensitive")["tracker-1"]
    order = {AlertLevel.NONE: 0, AlertLevel.NOTE: 1, AlertLevel.WARNING: 2, AlertLevel.URGENT: 3}
    assert order[sensitive.alert_level] >= order[conservative.alert_level]
