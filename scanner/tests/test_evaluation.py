from nizhal_scanner.detection import AlertLevel
from nizhal_scanner.evaluation import format_report, run_false_alarm_sweep, run_scenario_report


def test_scenario_report_covers_every_interesting_scenario():
    results = run_scenario_report(sensitivity="balanced")
    assert len(results) == 6
    for r in results:
        assert r.sightings_used > 0
        assert r.final_level in AlertLevel


def test_scenario_report_time_to_alert_is_monotonic_with_level_reached():
    results = {r.identity_key: r for r in run_scenario_report(sensitivity="balanced")}
    r = results["tracker-1"]  # following_on_foot: should reach at least NOTE
    assert r.time_to_note_h is not None
    if r.time_to_warning_h is not None:
        assert r.time_to_warning_h >= r.time_to_note_h
    if r.time_to_urgent_h is not None:
        assert r.time_to_warning_h is not None
        assert r.time_to_urgent_h >= r.time_to_warning_h


def test_false_alarm_sweep_runs_many_trials_and_stays_low():
    summary = run_false_alarm_sweep(sensitivity="balanced", seeds_per_scenario=10)
    assert summary.trials > 0
    # Not a hard product guarantee -- just a regression guard: the balanced
    # preset should not be flooding "nothing's wrong" days with warnings.
    assert summary.warning_or_above / summary.trials < 0.2


def test_format_report_is_a_nonempty_string_for_every_sensitivity():
    for sensitivity in ("conservative", "balanced", "sensitive"):
        report = format_report(sensitivity=sensitivity, seeds_per_scenario=5)
        assert "NIZHAL SYNTHETIC-DATA EVALUATION REPORT" in report
        assert "SYNTHETIC DATA ONLY" in report
