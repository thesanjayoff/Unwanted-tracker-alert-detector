"""Minimal geo helpers: just enough for place-clustering and zone checks.

No mapping/geocoding dependency on purpose -- this module never leaves the
device and never calls any network service.
"""
from __future__ import annotations

import math
from dataclasses import dataclass

_EARTH_RADIUS_M = 6_371_000.0


@dataclass(frozen=True)
class Location:
    lat: float
    lon: float
    accuracy_m: float = 50.0
    source: str = "unknown"  # "gps" | "fused" | "coarse_cell_wifi" | "unknown"


def haversine_m(a: Location, b: Location) -> float:
    lat1, lat2 = math.radians(a.lat), math.radians(b.lat)
    dlat = lat2 - lat1
    dlon = math.radians(b.lon - a.lon)
    h = math.sin(dlat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dlon / 2) ** 2
    return 2 * _EARTH_RADIUS_M * math.asin(min(1.0, math.sqrt(h)))


@dataclass(frozen=True)
class Zone:
    """A user-marked place (home/work) the detector should discount."""

    name: str
    center: Location
    radius_m: float = 120.0

    def contains(self, loc: Location) -> bool:
        return haversine_m(self.center, loc) <= self.radius_m
