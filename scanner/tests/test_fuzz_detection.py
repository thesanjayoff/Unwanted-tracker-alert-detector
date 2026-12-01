"""Hostile/degenerate-input fuzzing for the follow-detection scorer itself,
mirroring the parser fuzz tests in test_registry_and_misc_parsers.py and
the hand-rolled Kotlin equivalent in detection-core's FuzzAssessTest.kt.

A real phone can produce degenerate sighting histories (NaN/inf from a
GPS glitch, clock skew, a single sighting, thousands of them) and this
must never crash -- it's the thing deciding whether to alert someone who
may be in danger, so it has to keep running even on bad input rather
than silently dying.
"""
import math

from hypothesis import given, settings, strategies as st

from nizhal_scanner.detection import PRESETS, annotate_transit_context, assess, Sighting
from nizhal_scanner.geo import Location, Zone
from nizhal_scanner.models import TrackerFamily

_FAMILIES = list(TrackerFamily)
_SENSITIVITIES = list(PRESETS.keys())
_MOTION_STATES = ["stationary", "walking", "vehicle", "cycling", "unknown", "garbage", ""]

_finite_or_weird_float = st.one_of(
    st.floats(allow_nan=True, allow_infinity=True, width=64),
    st.floats(min_value=-1e7, max_value=1e7),
)

_locations = st.one_of(
    st.none(),
    st.builds(
        Location,
        lat=_finite_or_weird_float,
        lon=_finite_or_weird_float,
        accuracy_m=st.floats(min_value=0, max_value=1e5, allow_nan=False, allow_infinity=False),
    ),
)

_sightings = st.builds(
    Sighting,
    identity_key=st.sampled_from(["fam:a", "fam:b", "fam:c"]),
    family=st.sampled_from(_FAMILIES),
    timestamp=_finite_or_weird_float,
    location=_locations,
    rssi=st.integers(min_value=-300, max_value=100),
    motion_state=st.sampled_from(_MOTION_STATES),
)


@given(sightings=st.lists(_sightings, max_size=60), sensitivity=st.sampled_from(_SENSITIVITIES))
@settings(max_examples=200, deadline=None)
def test_assess_never_crashes(sightings, sensitivity):
    by_key: dict[str, list[Sighting]] = {}
    for s in sightings:
        by_key.setdefault(s.identity_key, []).append(s)

    thresholds = PRESETS[sensitivity]
    annotated = annotate_transit_context(by_key, thresholds.transit_window_s, thresholds.transit_min_fellow_trackers)

    zones = [Zone("home", Location(0.0, 0.0), 100.0)]
    for key, lst in annotated.items():
        result = assess(key, lst, zones=zones, sensitivity=sensitivity)
        assert math.isnan(result.confidence) or 0.0 <= result.confidence <= 1.0


def test_assess_handles_empty_and_single_sighting():
    assert assess("x", []).alert_level.value == "none"
    assess("x", [Sighting("x", TrackerFamily.APPLE_FINDMY, 0.0, None, -60)])
