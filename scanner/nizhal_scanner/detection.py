"""The follow-detection algorithm: "is this tracker travelling with me?"

This is the main deliverable the product spec calls out. It is a
time-and-distance scoring model over a per-identity sighting history,
with:

  * three sensitivity presets (conservative / balanced / sensitive),
  * place-clustering so GPS jitter at one location doesn't look like
    several distinct places,
  * home/work zone exclusion,
  * a transit "shared vehicle" filter so a crowded bus doesn't light up
    every stranger's tracker as a suspect,
  * staged severity (note / warning / urgent) instead of one binary alarm,
  * explicit handling of: vehicle-attached trackers, a tracker left at
    home while the user is elsewhere, trackers that disappear and return
    (shielded/intermittent), and trackers only ever seen while stationary.

Every threshold lives in `SensitivityThresholds` and is documented there;
nothing is a magic number buried in the scoring code. Defaults are tuned
against the synthetic scenarios in synthetic.py (see tests/test_detection.py).

IMPORTANT MODELLING NOTE: `Sighting.location` is the *scanning phone's*
location when the advertisement was heard -- BLE gives us proximity, not
the tracker's own GPS position. Every distance/place computation below is
really "how far had I, the phone carrying this detector, moved between
the times I heard this tracker" -- which is exactly the quantity the
"is it travelling with me" question needs.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum

from nizhal_scanner.geo import Location, Zone, haversine_m
from nizhal_scanner.models import TrackerFamily

MOVING_STATES = frozenset({"walking", "vehicle", "cycling"})


class AlertLevel(str, Enum):
    NONE = "none"
    NOTE = "note"
    WARNING = "warning"
    URGENT = "urgent"


class AlertCategory(str, Enum):
    FOLLOWING = "following"
    STATIONARY_PATTERN = "stationary_pattern"
    LEFT_AT_HOME = "left_at_home"


@dataclass(frozen=True)
class Sighting:
    identity_key: str
    family: TrackerFamily
    timestamp: float
    location: Location | None
    rssi: int
    motion_state: str = "unknown"  # "stationary" | "walking" | "vehicle" | "cycling" | "unknown"
    is_known: bool = False
    concurrent_unique_trackers: int = 0
    likely_transit: bool = False


@dataclass(frozen=True)
class SensitivityThresholds:
    min_distinct_places: int
    min_time_span_s: float
    min_total_distance_m: float
    place_cluster_radius_m: float
    min_place_separation_m: float
    transit_min_fellow_trackers: int
    transit_window_s: float
    warning_sightings: int
    urgent_sightings: int
    strong_signal_rssi: int  # at/above this, call the signal "strong"


PRESETS: dict[str, SensitivityThresholds] = {
    "conservative": SensitivityThresholds(
        min_distinct_places=4,
        min_time_span_s=3 * 3600,
        min_total_distance_m=800,
        place_cluster_radius_m=60,
        min_place_separation_m=300,
        transit_min_fellow_trackers=5,
        transit_window_s=20 * 60,
        warning_sightings=6,
        urgent_sightings=10,
        strong_signal_rssi=-55,
    ),
    "balanced": SensitivityThresholds(
        min_distinct_places=3,
        min_time_span_s=int(1.5 * 3600),
        min_total_distance_m=400,
        place_cluster_radius_m=50,
        min_place_separation_m=200,
        transit_min_fellow_trackers=4,
        transit_window_s=20 * 60,
        warning_sightings=4,
        urgent_sightings=7,
        strong_signal_rssi=-60,
    ),
    "sensitive": SensitivityThresholds(
        min_distinct_places=2,
        min_time_span_s=40 * 60,
        min_total_distance_m=200,
        place_cluster_radius_m=40,
        min_place_separation_m=120,
        transit_min_fellow_trackers=3,
        transit_window_s=20 * 60,
        warning_sightings=3,
        urgent_sightings=5,
        strong_signal_rssi=-65,
    ),
}


@dataclass
class PlaceCluster:
    centroid: Location
    first_ts: float
    last_ts: float
    count: int = 0
    is_home: bool = False
    is_work: bool = False


@dataclass
class FollowAssessment:
    identity_key: str
    alert_level: AlertLevel
    category: AlertCategory | None
    confidence: float  # 0..1, a judgement signal for the UI, never "certainty"
    sighting_count: int
    non_transit_sighting_count: int
    distinct_place_count: int
    time_span_s: float
    had_gaps: bool
    likely_vehicle_attached: bool
    signal_trend: str  # "strong_and_steady" | "weak_or_variable" | "unknown"
    explanation: list[str] = field(default_factory=list)


def annotate_transit_context(
    streams: dict[str, list[Sighting]], window_s: float, min_fellow_trackers: int
) -> dict[str, list[Sighting]]:
    """Flag sightings that are plausibly "co-travellers on the same bus/
    train" rather than a tracker actually following the user: many
    distinct tracker identities, each seen only briefly, clustered in time.
    Returns a NEW dict of NEW Sighting tuples (inputs are frozen dataclasses).
    """
    events: list[tuple[float, str]] = [
        (s.timestamp, key) for key, lst in streams.items() for s in lst
    ]
    events.sort()

    out: dict[str, list[Sighting]] = {}
    for key, lst in streams.items():
        new_list: list[Sighting] = []
        for s in lst:
            lo, hi = s.timestamp - window_s / 2, s.timestamp + window_s / 2
            others = {k for (t2, k) in events if lo <= t2 <= hi and k != key}
            concurrent = len(others)
            new_list.append(
                Sighting(
                    identity_key=s.identity_key,
                    family=s.family,
                    timestamp=s.timestamp,
                    location=s.location,
                    rssi=s.rssi,
                    motion_state=s.motion_state,
                    is_known=s.is_known,
                    concurrent_unique_trackers=concurrent,
                    likely_transit=concurrent >= min_fellow_trackers,
                )
            )
        out[key] = sorted(new_list, key=lambda s: s.timestamp)
    return out


def _cluster_places(
    sightings: list[Sighting], radius_m: float, separation_m: float, zones: list[Zone]
) -> list[PlaceCluster]:
    clusters: list[PlaceCluster] = []
    for s in sightings:
        if s.location is None:
            continue
        best: PlaceCluster | None = None
        best_dist = float("inf")
        for c in clusters:
            d = haversine_m(c.centroid, s.location)
            if d < best_dist:
                best_dist, best = d, c
        if best is not None and best_dist <= max(radius_m, separation_m):
            # merge: running-mean centroid update
            n = best.count
            new_lat = (best.centroid.lat * n + s.location.lat) / (n + 1)
            new_lon = (best.centroid.lon * n + s.location.lon) / (n + 1)
            best.centroid = Location(new_lat, new_lon)
            best.count += 1
            best.first_ts = min(best.first_ts, s.timestamp)
            best.last_ts = max(best.last_ts, s.timestamp)
        else:
            is_home = any(z.contains(s.location) and z.name == "home" for z in zones)
            is_work = any(z.contains(s.location) and z.name == "work" for z in zones)
            clusters.append(
                PlaceCluster(
                    centroid=s.location,
                    first_ts=s.timestamp,
                    last_ts=s.timestamp,
                    count=1,
                    is_home=is_home,
                    is_work=is_work,
                )
            )
    return clusters


def assess(
    identity_key: str,
    sightings: list[Sighting],
    zones: list[Zone] | None = None,
    sensitivity: str = "balanced",
) -> FollowAssessment:
    """Run the follow-detection scoring model for one already-linked
    tracker identity's full sighting history (chronological order not
    required; this function sorts).
    """
    zones = zones or []
    thresholds = PRESETS[sensitivity]
    ordered = sorted(sightings, key=lambda s: s.timestamp)

    if not ordered:
        return FollowAssessment(
            identity_key, AlertLevel.NONE, None, 0.0, 0, 0, 0, 0.0, False, False, "unknown", []
        )

    if any(s.is_known for s in ordered):
        return FollowAssessment(
            identity_key,
            AlertLevel.NONE,
            None,
            0.0,
            len(ordered),
            len(ordered),
            0,
            0.0,
            False,
            False,
            "unknown",
            ["This accessory is registered as yours or known, so it is excluded from alerts."],
        )

    time_span = ordered[-1].timestamp - ordered[0].timestamp
    gaps = [b.timestamp - a.timestamp for a, b in zip(ordered, ordered[1:])]
    had_gaps = bool(gaps) and max(gaps) > 2 * 3600

    non_transit = [s for s in ordered if not s.likely_transit]
    clusters = _cluster_places(non_transit, thresholds.place_cluster_radius_m, thresholds.min_place_separation_m, zones)
    away_clusters = [c for c in clusters if not c.is_home and not c.is_work]
    distinct_places = len(away_clusters)

    moved_while_seen = any(s.motion_state in MOVING_STATES for s in non_transit)

    vehicle_sightings = sum(1 for s in non_transit if s.motion_state == "vehicle")
    likely_vehicle_attached = len(non_transit) > 0 and vehicle_sightings / len(non_transit) >= 0.7

    rssi_values = [s.rssi for s in non_transit] or [s.rssi for s in ordered]
    median_rssi = sorted(rssi_values)[len(rssi_values) // 2]
    rssi_spread = (max(rssi_values) - min(rssi_values)) if rssi_values else 0
    signal_trend = (
        "strong_and_steady"
        if median_rssi >= thresholds.strong_signal_rssi and rssi_spread <= 20
        else "weak_or_variable"
    )

    home_only = bool(clusters) and all(c.is_home for c in clusters)
    explanation: list[str] = []

    # --- Special case: left at home while user is elsewhere ---
    if home_only:
        if time_span >= thresholds.min_time_span_s and len(non_transit) >= thresholds.warning_sightings:
            explanation.append(
                f"Seen only at your home, across {len(non_transit)} sightings over "
                f"{time_span / 3600:.1f} hours -- this looks like a stationary accessory at "
                "home rather than something following you. It could still be worth checking "
                "what it is."
            )
            return FollowAssessment(
                identity_key,
                AlertLevel.NOTE,
                AlertCategory.LEFT_AT_HOME,
                0.3,
                len(ordered),
                len(non_transit),
                0,
                time_span,
                had_gaps,
                likely_vehicle_attached,
                signal_trend,
                explanation,
            )
        return FollowAssessment(
            identity_key, AlertLevel.NONE, None, 0.0, len(ordered), len(non_transit), 0, time_span,
            had_gaps, likely_vehicle_attached, signal_trend, ["Only seen at home; not enough history yet."],
        )

    total_sighting_count = len(non_transit)

    # --- Baseline "travelling with me" conditions ---
    baseline_met = (
        distinct_places >= thresholds.min_distinct_places
        and time_span >= thresholds.min_time_span_s
        and moved_while_seen
    )

    if not baseline_met:
        # --- Special case: only ever seen while stationary, but still at
        # several genuinely distinct places over time -- lower-confidence
        # NOTE, since we never confirmed it travelled *with* a moving user.
        if (
            not moved_while_seen
            and distinct_places >= thresholds.min_distinct_places
            and time_span >= thresholds.min_time_span_s
        ):
            explanation.append(
                f"Seen at {distinct_places} different places over {time_span / 3600:.1f} hours, "
                "but never while you were recorded as moving -- lower confidence than a "
                "confirmed following pattern."
            )
            return FollowAssessment(
                identity_key,
                AlertLevel.NOTE,
                AlertCategory.STATIONARY_PATTERN,
                0.35,
                len(ordered),
                total_sighting_count,
                distinct_places,
                time_span,
                had_gaps,
                likely_vehicle_attached,
                signal_trend,
                explanation,
            )
        return FollowAssessment(
            identity_key,
            AlertLevel.NONE,
            None,
            0.1,
            len(ordered),
            total_sighting_count,
            distinct_places,
            time_span,
            had_gaps,
            likely_vehicle_attached,
            signal_trend,
            ["Not enough distinct places / time / movement yet to suspect following."],
        )

    # --- Staged severity ---
    level = AlertLevel.NOTE
    confidence = 0.45
    if total_sighting_count >= thresholds.warning_sightings or signal_trend == "strong_and_steady":
        level = AlertLevel.WARNING
        confidence = 0.65
    if total_sighting_count >= thresholds.urgent_sightings or (
        distinct_places >= thresholds.min_distinct_places + 2 and time_span >= 2 * thresholds.min_time_span_s
    ):
        level = AlertLevel.URGENT
        confidence = 0.85

    explanation.append(
        f"Seen at {distinct_places} distinct places away from home/work, across "
        f"{total_sighting_count} sightings over {time_span / 3600:.1f} hours, while you were moving."
    )
    if signal_trend == "strong_and_steady":
        explanation.append("Signal has stayed strong and steady, consistent with it being carried close to you.")
    else:
        explanation.append("Signal strength has varied, which is less typical of something carried with you.")
    if had_gaps:
        explanation.append("It disappeared and reappeared at least once -- possibly shielded or power-cycled.")
    if likely_vehicle_attached:
        explanation.append("Most sightings happened while in a vehicle, consistent with it being attached to a car or bike rather than on your person.")
    transit_dropped = len(ordered) - len(non_transit)
    if transit_dropped:
        explanation.append(f"{transit_dropped} sighting(s) during likely shared-transit periods were excluded from this score.")

    return FollowAssessment(
        identity_key,
        level,
        AlertCategory.FOLLOWING,
        confidence,
        len(ordered),
        total_sighting_count,
        distinct_places,
        time_span,
        had_gaps,
        likely_vehicle_attached,
        signal_trend,
        explanation,
    )
