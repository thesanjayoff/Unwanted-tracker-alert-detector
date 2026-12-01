"""Synthetic sighting-scenario generator.

Lets the follow-detection algorithm (and its default thresholds) be tested
without any real hardware: each function below builds a deterministic,
seeded set of `Sighting` streams representing a day-in-the-life situation
named in the product spec (walking with a tracker, a shared bus ride,
an office day with colleagues' trackers, a home with family trackers,
a vehicle-attached tracker, and a long idle/intermittent period), plus the
zones and "expected" outcome a test should see.

Locations are generated with a flat-earth metres-to-degrees approximation
centred on an arbitrary origin; that's accurate enough over the few
kilometres these scenarios span and keeps the generator dependency-free.
"""
from __future__ import annotations

import math
import random
from dataclasses import dataclass, field

from nizhal_scanner.detection import Sighting
from nizhal_scanner.geo import Location, Zone
from nizhal_scanner.models import TrackerFamily

_ORIGIN = Location(lat=13.0827, lon=80.2707)  # Chennai, arbitrary
_M_PER_DEG_LAT = 111_320.0


def offset(base: Location, north_m: float, east_m: float) -> Location:
    dlat = north_m / _M_PER_DEG_LAT
    dlon = east_m / (_M_PER_DEG_LAT * math.cos(math.radians(base.lat)))
    return Location(base.lat + dlat, base.lon + dlon)


@dataclass
class SyntheticScenario:
    name: str
    streams: dict[str, list[Sighting]]
    zones: list[Zone]
    description: str = ""


def _noisy(loc: Location, rng: random.Random, jitter_m: float = 8.0) -> Location:
    return offset(loc, rng.uniform(-jitter_m, jitter_m), rng.uniform(-jitter_m, jitter_m))


def scenario_following_on_foot(seed: int = 1) -> SyntheticScenario:
    """A tracker hidden in a pocket/backpack rides along on a multi-stop
    walk away from home: should trigger an alert."""
    rng = random.Random(seed)
    home = _ORIGIN
    place_a = offset(home, 350, 50)
    place_b = offset(home, 350, 500)
    place_c = offset(home, 350, 950)
    t0 = 1_700_000_000.0

    sightings: list[Sighting] = []
    waypoints = [home, place_a, place_a, place_b, place_b, place_c, place_c, home]
    for i, wp in enumerate(waypoints):
        for _ in range(4):
            ts = t0 + i * 1200 + rng.uniform(0, 300)
            sightings.append(
                Sighting(
                    identity_key="",
                    family=TrackerFamily.APPLE_FINDMY,
                    timestamp=ts,
                    location=_noisy(wp, rng),
                    rssi=rng.randint(-58, -50),
                    motion_state="walking",
                )
            )
    sightings.sort(key=lambda s: s.timestamp)
    zones = [Zone("home", home, radius_m=100)]
    return SyntheticScenario(
        "following_on_foot",
        {"tracker-1": sightings},
        zones,
        "Tracker travels with the user across home -> place A -> place B -> home.",
    )


def scenario_shared_bus_ride(seed: int = 2) -> SyntheticScenario:
    """Many strangers' trackers, each seen briefly during one bus ride and
    never again: must NOT trigger an alert for any of them."""
    rng = random.Random(seed)
    home = _ORIGIN
    t0 = 1_700_100_000.0
    route = [offset(home, 200 * i, 30 * i) for i in range(6)]  # bus moving along a line

    streams: dict[str, list[Sighting]] = {}
    for n in range(6):
        key = f"stranger-{n}"
        sightings = []
        for i, wp in enumerate(route[: rng.randint(2, 5)]):
            ts = t0 + i * 180 + rng.uniform(0, 60)
            sightings.append(
                Sighting(
                    identity_key="",
                    family=TrackerFamily.APPLE_FINDMY,
                    timestamp=ts,
                    location=_noisy(wp, rng),
                    rssi=rng.randint(-75, -60),
                    motion_state="vehicle",
                )
            )
        streams[key] = sightings
    return SyntheticScenario(
        "shared_bus_ride",
        streams,
        [Zone("home", home, radius_m=100)],
        "Six strangers' trackers, each briefly co-present on one bus ride, never seen again.",
    )


def scenario_followed_after_leaving_bus(seed: int = 3) -> SyntheticScenario:
    """One of the bus's trackers keeps showing up after the user gets off
    and walks to several more places: THIS one should trigger."""
    bus = scenario_shared_bus_ride(seed)
    rng = random.Random(seed + 1)
    home = _ORIGIN
    after_bus_places = [offset(home, 900, 900), offset(home, 1400, 1100), offset(home, 1900, 1300)]
    t0 = 1_700_100_000.0 + 1200  # after the bus ride ends

    follower_key = "stranger-0"
    extra: list[Sighting] = list(bus.streams[follower_key])
    for i, wp in enumerate(after_bus_places):
        for _ in range(3):
            ts = t0 + i * 3000 + rng.uniform(0, 300)
            extra.append(
                Sighting(
                    identity_key="",
                    family=TrackerFamily.APPLE_FINDMY,
                    timestamp=ts,
                    location=_noisy(wp, rng),
                    rssi=rng.randint(-58, -52),
                    motion_state="walking",
                )
            )
    streams = dict(bus.streams)
    streams[follower_key] = sorted(extra, key=lambda s: s.timestamp)
    return SyntheticScenario(
        "followed_after_leaving_bus",
        streams,
        bus.zones,
        "One bus co-traveller keeps appearing at several more places after the user disembarks.",
    )


def scenario_office_day_with_colleagues(seed: int = 4) -> SyntheticScenario:
    """Colleagues' trackers are seen all day, but only ever at the office
    (a marked work zone): must NOT trigger."""
    rng = random.Random(seed)
    home = _ORIGIN
    office = offset(home, 2500, 1500)
    t0 = 1_700_200_000.0

    streams: dict[str, list[Sighting]] = {}
    for n in range(3):
        key = f"colleague-{n}"
        sightings = []
        for i in range(10):
            ts = t0 + i * 1800 + rng.uniform(0, 200)
            sightings.append(
                Sighting(
                    identity_key="",
                    family=TrackerFamily.GOOGLE_FINDHUB,
                    timestamp=ts,
                    location=_noisy(office, rng, jitter_m=20),
                    rssi=rng.randint(-70, -55),
                    motion_state="stationary",
                )
            )
        streams[key] = sightings
    return SyntheticScenario(
        "office_day_with_colleagues",
        streams,
        [Zone("home", home, radius_m=100), Zone("work", office, radius_m=150)],
        "Colleagues' trackers seen all day, but only ever inside the marked work zone.",
    )


def scenario_home_with_family_trackers(seed: int = 5) -> SyntheticScenario:
    """A registered family tracker (must never alert) plus one unknown
    tracker that is only ever seen at home (a different, lower-severity
    'left at home' case, not 'following')."""
    rng = random.Random(seed)
    home = _ORIGIN
    t0 = 1_700_300_000.0

    family_tracker = [
        Sighting(
            identity_key="",
            family=TrackerFamily.SAMSUNG_SMARTTAG,
            timestamp=t0 + i * 3600,
            location=_noisy(home, rng),
            rssi=rng.randint(-60, -50),
            motion_state="stationary",
            is_known=True,
        )
        for i in range(20)
    ]
    unknown_home_tracker = [
        Sighting(
            identity_key="",
            family=TrackerFamily.DULT_GENERIC,
            timestamp=t0 + i * 3600,
            location=_noisy(home, rng),
            rssi=rng.randint(-65, -55),
            motion_state="stationary",
        )
        for i in range(20)
    ]
    return SyntheticScenario(
        "home_with_family_trackers",
        {"family-tag": family_tracker, "unknown-home-tag": unknown_home_tracker},
        [Zone("home", home, radius_m=100)],
        "A registered family tracker and one unregistered tracker, both only ever seen at home.",
    )


def scenario_vehicle_attached_tracker(seed: int = 6) -> SyntheticScenario:
    """A tracker planted on a car: seen at every stop, always in 'vehicle'
    motion state, at several distinct places. Should trigger AND be
    labelled likely_vehicle_attached."""
    rng = random.Random(seed)
    home = _ORIGIN
    stops = [offset(home, 600, 200), offset(home, 1200, -300), offset(home, 1800, 400)]
    t0 = 1_700_400_000.0

    sightings = []
    for i, wp in enumerate([home, *stops, home]):
        for _ in range(3):
            ts = t0 + i * 2400 + rng.uniform(0, 200)
            sightings.append(
                Sighting(
                    identity_key="",
                    family=TrackerFamily.TILE,
                    timestamp=ts,
                    location=_noisy(wp, rng),
                    rssi=rng.randint(-62, -50),
                    motion_state="vehicle",
                )
            )
    return SyntheticScenario(
        "vehicle_attached_tracker",
        {"car-tracker": sorted(sightings, key=lambda s: s.timestamp)},
        [Zone("home", home, radius_m=100)],
        "A tracker planted on a car, present at every stop on a multi-stop drive.",
    )


def scenario_intermittent_shielded_tracker(seed: int = 7) -> SyntheticScenario:
    """Disappears for a long idle period, then reappears at further
    places: tests that gaps don't break detection."""
    rng = random.Random(seed)
    home = _ORIGIN
    places = [offset(home, 400, 100), offset(home, 900, 600), offset(home, 1500, 1200)]
    t0 = 1_700_500_000.0

    sightings = []
    for i, wp in enumerate(places):
        for _ in range(3):
            # A big (10h) gap between each group simulates the tracker
            # being shielded (e.g. in a bag) or losing power intermittently.
            ts = t0 + i * 10 * 3600 + rng.uniform(0, 300)
            sightings.append(
                Sighting(
                    identity_key="",
                    family=TrackerFamily.APPLE_FINDMY,
                    timestamp=ts,
                    location=_noisy(wp, rng),
                    rssi=rng.randint(-60, -52),
                    motion_state="walking",
                )
            )
    return SyntheticScenario(
        "intermittent_shielded_tracker",
        {"shielded-tracker": sorted(sightings, key=lambda s: s.timestamp)},
        [Zone("home", home, radius_m=100)],
        "A tracker that goes quiet for ~10h stretches (shielded/powered down) between appearances.",
    )


def scenario_stationary_only_tracker(seed: int = 8) -> SyntheticScenario:
    """Seen at several distinct places, but the phone is always recorded
    as stationary when it's heard (e.g. dropped in a bag that only gets
    opened while stopped): lower-confidence NOTE, not a full alert."""
    rng = random.Random(seed)
    home = _ORIGIN
    places = [offset(home, 500, 0), offset(home, 1000, 500), offset(home, 1500, 1000)]
    t0 = 1_700_600_000.0

    sightings = []
    for i, wp in enumerate(places):
        for _ in range(4):
            ts = t0 + i * 3600 + rng.uniform(0, 200)
            sightings.append(
                Sighting(
                    identity_key="",
                    family=TrackerFamily.GOOGLE_FINDHUB,
                    timestamp=ts,
                    location=_noisy(wp, rng),
                    rssi=rng.randint(-65, -55),
                    motion_state="stationary",
                )
            )
    return SyntheticScenario(
        "stationary_only_tracker",
        {"stationary-tracker": sorted(sightings, key=lambda s: s.timestamp)},
        [Zone("home", home, radius_m=100)],
        "Tracker seen at several distinct places, but never while the phone was moving.",
    )


ALL_SCENARIOS = [
    scenario_following_on_foot,
    scenario_shared_bus_ride,
    scenario_followed_after_leaving_bus,
    scenario_office_day_with_colleagues,
    scenario_home_with_family_trackers,
    scenario_vehicle_attached_tracker,
    scenario_intermittent_shielded_tracker,
    scenario_stationary_only_tracker,
]
