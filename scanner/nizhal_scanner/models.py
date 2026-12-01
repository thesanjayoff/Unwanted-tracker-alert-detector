"""Shared data model for raw and parsed BLE advertisements.

Kept deliberately small and immutable: these are the types that cross the
boundary between "hostile BLE input" and the rest of the app, and between
the scanner and the detection engine.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum


class TrackerFamily(str, Enum):
    APPLE_FINDMY = "apple_findmy"
    GOOGLE_FINDHUB = "google_findhub"
    DULT_GENERIC = "dult_generic"
    SAMSUNG_SMARTTAG = "samsung_smarttag"
    TILE = "tile"


class AccessoryState(str, Enum):
    """What the advertisement itself tells us about owner-proximity.

    Research note: for Apple Find My accessories, only the "separated from
    owner" broadcast is ever visible to a third-party scanner at all (an
    accessory near its owner's phone talks to it over an encrypted,
    paired GATT connection instead of broadcasting this payload), so Apple
    adverts are always SEPARATED. Google Find Hub Network accessories
    signal this explicitly with a frame-type byte.
    """

    SEPARATED = "separated"
    UNWANTED_TRACKING_PROTECTION = "utp"  # Google FHN-specific separated-like mode
    UNKNOWN = "unknown"


class ParseConfidence(str, Enum):
    """Confidence that THIS FAMILY was correctly identified.

    Per product rule: "mark any family I could not verify as experimental."
    CONFIRMED means multiple independent public sources agree on the header
    bytes used to recognize the family. EXPERIMENTAL means the signature is
    a best-effort heuristic from a single or inconclusive source and must
    not, by itself, drive a high-severity alert.
    """

    CONFIRMED = "confirmed"
    EXPERIMENTAL = "experimental"


@dataclass(frozen=True)
class RawAdvertisement:
    """One BLE advertisement/scan-response event, as observed.

    `ad_structures` maps AD type -> raw bytes *of that structure's value*
    (i.e. with the length/type prefix already stripped), exactly as seen
    over the air. Treat every field here as untrusted/hostile input.
    """

    timestamp: float  # unix epoch seconds
    address: str  # BLE address, "AA:BB:CC:DD:EE:FF" form
    rssi: int
    ad_structures: dict[int, bytes] = field(default_factory=dict)
    local_name: str | None = None

    def total_bytes(self) -> int:
        return sum(len(v) for v in self.ad_structures.values())


@dataclass(frozen=True)
class ParsedAdvertisement:
    """The result of successfully recognizing a tracker-family advertisement."""

    family: TrackerFamily
    state: AccessoryState
    confidence: ParseConfidence
    fingerprint: str
    """Stable identity string *within one identifier-rotation epoch*."""
    stable_address_hint: str | None
    """If set, the BLE address itself is known (for this family/state) to stay
    fixed across the usual rotation period, so it can be used as a
    higher-confidence cross-sighting link (see models.LinkConfidence)."""
    battery_level: str | None = None  # "unknown" | "normal" | "low" | "critical"
    experimental_fields: tuple[str, ...] = ()
    brand_hint: str | None = None
    notes: str = ""
