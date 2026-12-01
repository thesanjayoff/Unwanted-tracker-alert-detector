"""A synthetic-data evaluation harness: the part of the product spec's
evaluation plan that is actually possible to run without real tracker
hardware, a real phone, or real people.

IMPORTANT, read before citing a number from this module anywhere: every
figure produced here comes from the deterministic scenario generator in
synthetic.py, not from a real BLE radio, real GPS, or a real person
carrying a tracker around. It validates that the ALGORITHM behaves as
intended against its own test scenarios and estimates a FALSE-ALARM
*floor* from many random variations of "ordinary, nothing's-wrong" days
-- it is not, and cannot substitute for, the controlled field tests,
device comparison, battery/memory measurement, or usability review the
full product spec also calls for. See README.md's Limitations section
for what wasn't done and why.
"""
from __future__ import annotations

from dataclasses import dataclass, field

from nizhal_scanner.detection import AlertLevel, PRESETS, annotate_transit_context, assess
from nizhal_scanner import synthetic

# Each "interesting" scenario, paired with the identity key a human
# analyst would actually care about (mirrors the assertions already made
# in tests/test_detection.py -- this harness reports the same signal in
# a human-readable table instead of a pass/fail assertion).
_SCENARIOS_WITH_TARGET = [
    (synthetic.scenario_following_on_foot, "tracker-1", "following on foot"),
    (synthetic.scenario_followed_after_leaving_bus, "stranger-0", "followed after leaving a bus"),
    (synthetic.scenario_vehicle_attached_tracker, "car-tracker", "vehicle-attached tracker"),
    (synthetic.scenario_intermittent_shielded_tracker, "shielded-tracker", "intermittent / shielded tracker"),
    (synthetic.scenario_stationary_only_tracker, "stationary-tracker", "stationary-only tracker"),
    (synthetic.scenario_home_with_family_trackers, "unknown-home-tag", "unregistered tracker left at home"),
]

# Scenarios where NO alert at all is the correct outcome for everyone --
# these feed the false-alarm estimate alongside the random sweep below.
_SCENARIOS_EXPECTING_SILENCE = [
    (synthetic.scenario_shared_bus_ride, "shared bus ride (many strangers' trackers)"),
    (synthetic.scenario_office_day_with_colleagues, "office day (colleagues' trackers, work-zone exclusion)"),
]


@dataclass
class ScenarioResult:
    scenario: str
    identity_key: str
    sensitivity: str
    final_level: AlertLevel
    final_confidence: float
    time_to_note_h: float | None
    time_to_warning_h: float | None
    time_to_urgent_h: float | None
    sightings_used: int
    distinct_places: int


def _assess_incrementally(identity_key: str, all_sightings, zones, sensitivity: str) -> ScenarioResult:
    """Re-runs assess() over growing prefixes of the sighting history to
    find how much evidence (time, sightings) it actually took to reach
    each alert stage -- a real "time-to-alert" measurement against the
    synthetic timeline, not just the final verdict."""
    thresholds = PRESETS[sensitivity]
    ordered = sorted(all_sightings, key=lambda s: s.timestamp)
    t0 = ordered[0].timestamp if ordered else 0.0

    time_to_note = time_to_warning = time_to_urgent = None
    last_result = None
    for i in range(1, len(ordered) + 1):
        prefix = ordered[:i]
        streams = annotate_transit_context({identity_key: prefix}, thresholds.transit_window_s, thresholds.transit_min_fellow_trackers)
        result = assess(identity_key, streams[identity_key], zones=zones, sensitivity=sensitivity)
        last_result = result
        elapsed_h = (prefix[-1].timestamp - t0) / 3600.0
        if time_to_note is None and result.alert_level in (AlertLevel.NOTE, AlertLevel.WARNING, AlertLevel.URGENT):
            time_to_note = elapsed_h
        if time_to_warning is None and result.alert_level in (AlertLevel.WARNING, AlertLevel.URGENT):
            time_to_warning = elapsed_h
        if time_to_urgent is None and result.alert_level == AlertLevel.URGENT:
            time_to_urgent = elapsed_h

    assert last_result is not None
    return ScenarioResult(
        scenario="", identity_key=identity_key, sensitivity=sensitivity,
        final_level=last_result.alert_level, final_confidence=last_result.confidence,
        time_to_note_h=time_to_note, time_to_warning_h=time_to_warning, time_to_urgent_h=time_to_urgent,
        sightings_used=last_result.sighting_count, distinct_places=last_result.distinct_place_count,
    )


def run_scenario_report(sensitivity: str = "balanced") -> list[ScenarioResult]:
    results = []
    for builder, identity_key, label in _SCENARIOS_WITH_TARGET:
        scenario = builder()
        r = _assess_incrementally(identity_key, scenario.streams[identity_key], scenario.zones, sensitivity)
        r.scenario = label
        results.append(r)
    return results


@dataclass
class FalseAlarmSummary:
    sensitivity: str
    trials: int
    note_or_above: int = 0
    warning_or_above: int = 0
    by_scenario_warning_or_above: dict[str, int] = field(default_factory=dict)


def run_false_alarm_sweep(sensitivity: str = "balanced", seeds_per_scenario: int = 30) -> FalseAlarmSummary:
    """Runs many random seeded variations of the "nothing's actually
    wrong" scenarios and counts how often the scorer raises an alert
    anyway -- a floor on the real false-alarm rate (real days have GPS
    noise, Bluetooth interference, and human unpredictability a
    synthetic generator doesn't fully capture, so the real rate could be
    higher; it should not be dramatically lower)."""
    thresholds = PRESETS[sensitivity]
    summary = FalseAlarmSummary(sensitivity=sensitivity, trials=0)

    for builder, label in _SCENARIOS_EXPECTING_SILENCE:
        for seed in range(1000, 1000 + seeds_per_scenario):
            scenario = builder(seed=seed)
            streams = annotate_transit_context(scenario.streams, thresholds.transit_window_s, thresholds.transit_min_fellow_trackers)
            for key, sightings in streams.items():
                summary.trials += 1
                result = assess(key, sightings, zones=scenario.zones, sensitivity=sensitivity)
                if result.alert_level != AlertLevel.NONE:
                    summary.note_or_above += 1
                if result.alert_level in (AlertLevel.WARNING, AlertLevel.URGENT):
                    summary.warning_or_above += 1
                    summary.by_scenario_warning_or_above[label] = summary.by_scenario_warning_or_above.get(label, 0) + 1
    return summary


def format_report(sensitivity: str = "balanced", seeds_per_scenario: int = 30) -> str:
    lines = [
        "=" * 72,
        "NIZHAL SYNTHETIC-DATA EVALUATION REPORT",
        f"Sensitivity: {sensitivity}",
        "SYNTHETIC DATA ONLY -- see README.md Limitations before citing this.",
        "=" * 72,
        "",
        "Scenario detection behaviour (time-to-alert measured against the",
        "synthetic timeline, not a wall clock):",
        "",
    ]
    for r in run_scenario_report(sensitivity):
        lines.append(f"- {r.scenario} [{r.identity_key}]")
        lines.append(f"    final: {r.final_level.value} (confidence {r.final_confidence:.0%}), "
                      f"{r.sightings_used} sightings, {r.distinct_places} distinct places")

        def fmt(h):
            return f"{h:.1f}h" if h is not None else "never"

        lines.append(f"    time-to-note: {fmt(r.time_to_note_h)}  "
                      f"time-to-warning: {fmt(r.time_to_warning_h)}  "
                      f"time-to-urgent: {fmt(r.time_to_urgent_h)}")

    lines += ["", "Silence-expected scenarios (should show 'none' for everyone):", ""]
    for builder, label in _SCENARIOS_EXPECTING_SILENCE:
        scenario = builder()
        thresholds = PRESETS[sensitivity]
        streams = annotate_transit_context(scenario.streams, thresholds.transit_window_s, thresholds.transit_min_fellow_trackers)
        levels = {key: assess(key, s, zones=scenario.zones, sensitivity=sensitivity).alert_level.value for key, s in streams.items()}
        worst = max(levels.values(), key=lambda v: ["none", "note", "warning", "urgent"].index(v)) if levels else "none"
        lines.append(f"- {label}: worst alert level across {len(levels)} identities = {worst}")

    lines += ["", f"False-alarm sweep ({seeds_per_scenario} random seeds per silence-expected scenario):", ""]
    fa = run_false_alarm_sweep(sensitivity, seeds_per_scenario)
    note_rate = fa.note_or_above / fa.trials if fa.trials else 0.0
    warn_rate = fa.warning_or_above / fa.trials if fa.trials else 0.0
    lines.append(f"  {fa.trials} identity-assessments: {note_rate:.1%} reached 'note' or above, "
                 f"{warn_rate:.1%} reached 'warning' or above (the figure that matters for alert fatigue).")
    if fa.by_scenario_warning_or_above:
        for label, count in fa.by_scenario_warning_or_above.items():
            lines.append(f"    - warning+ came from: {label} ({count} times)")
    else:
        lines.append("    - no warning/urgent false alarms in this sweep.")

    return "\n".join(lines)
