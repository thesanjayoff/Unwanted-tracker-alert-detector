"""Cross-sighting identity linking.

Advertisement identifiers rotate (by design -- that's the whole point of
the privacy-preserving protocols these accessories use), but the
follow-detector needs to reason about "the same physical accessory" over
hours or days. This module is the one place that bridges rotating
`ParsedAdvertisement.fingerprint` values into a stable `identity_key`,
and it is honest about how confident each link is:

  - "confirmed": either this is the very first sighting of a fingerprint,
    or the family/state gives us a BLE address that is cryptographically
    guaranteed stable for as long as the accessory stays in that state
    (currently only Google Find Hub Network's UTP/separated mode -- see
    ble/parsers/google_findhub.py).
  - "heuristic": we linked two *different* fingerprints together because
    they appeared close in time and close in space for the same family.
    This is exactly the kind of inference the rotation schemes are
    designed to make hard, so it is never more than a heuristic and is
    surfaced to the UI as such.

A hard cap on tracked identities and a rate limit on *new* identity
creation defend against an advertisement flood (accidental or a deliberate
attempt to bury real alerts / exhaust memory).
"""
from __future__ import annotations

import time
import uuid
from collections import deque
from dataclasses import dataclass, field

from nizhal_scanner.config import MAX_NEW_IDENTIFIERS_PER_MINUTE, MAX_TRACKED_IDENTIFIERS
from nizhal_scanner.geo import Location, haversine_m
from nizhal_scanner.models import ParsedAdvertisement, TrackerFamily

LinkConfidence = str  # "confirmed" | "heuristic"

DEFAULT_ACTIVE_TIMEOUT_S = 120.0
DEFAULT_ROTATION_LINK_WINDOW_S = 20 * 60.0
DEFAULT_ROTATION_LINK_DISTANCE_M = 50.0
# How long we'll still recognize the SAME (unrotated) fingerprint
# reappearing as a confirmed continuation of one identity, even with no
# distance limit -- this covers sparse/irregular scanning (Doze mode,
# OS scan throttling, walking out of range and back), not key rotation.
# Apple's own rotation interval is reported as anywhere from ~15 minutes
# to ~24 hours depending on source (see ble/parsers/apple_findmy.py), so
# 24h is a deliberately generous upper bound.
DEFAULT_EXACT_REACTIVATION_WINDOW_S = 24 * 60 * 60.0


@dataclass
class LinkEvent:
    identity_key: str
    from_fingerprint: str
    to_fingerprint: str
    confidence: LinkConfidence
    reason: str
    timestamp: float


@dataclass
class _IdentityState:
    identity_key: str
    family: TrackerFamily
    last_fingerprint: str
    last_seen_ts: float
    last_location: Location | None
    confidence: LinkConfidence


class IdentityLinker:
    def __init__(
        self,
        active_timeout_s: float = DEFAULT_ACTIVE_TIMEOUT_S,
        rotation_link_window_s: float = DEFAULT_ROTATION_LINK_WINDOW_S,
        rotation_link_distance_m: float = DEFAULT_ROTATION_LINK_DISTANCE_M,
        exact_reactivation_window_s: float = DEFAULT_EXACT_REACTIVATION_WINDOW_S,
        max_identities: int = MAX_TRACKED_IDENTIFIERS,
        max_new_per_minute: int = MAX_NEW_IDENTIFIERS_PER_MINUTE,
    ) -> None:
        # How long a fingerprint can go unseen before we stop treating it as
        # "currently active" and move it to the dangling (re-link candidate)
        # pool. Independent from, and expected to be shorter than,
        # rotation_link_window_s (how far back we'll still accept a link).
        self._active_timeout_s = active_timeout_s
        self._window_s = rotation_link_window_s
        self._distance_m = rotation_link_distance_m
        self._exact_window_s = exact_reactivation_window_s
        self._max_identities = max_identities
        self._max_new_per_minute = max_new_per_minute

        self._by_fingerprint: dict[str, _IdentityState] = {}
        self._dangling: list[_IdentityState] = []
        self._new_id_timestamps: deque[float] = deque()
        self.link_events: list[LinkEvent] = []

    def _migrate_stale_active(self, now: float) -> None:
        stale_fps = [
            fp for fp, s in self._by_fingerprint.items() if now - s.last_seen_ts > self._active_timeout_s
        ]
        for fp in stale_fps:
            self._dangling.append(self._by_fingerprint.pop(fp))

    def _evict_if_needed(self, now: float) -> None:
        retention = max(self._window_s, self._exact_window_s)
        self._dangling = [s for s in self._dangling if now - s.last_seen_ts <= retention]
        total = len(self._by_fingerprint) + len(self._dangling)
        if total <= self._max_identities:
            return
        # Over cap: drop the oldest dangling identities first (least useful
        # to keep around); active ones are left alone here -- the cap on
        # *new* identities (below) is what actually bounds total memory
        # against a flood of fresh, never-before-seen fingerprints.
        self._dangling.sort(key=lambda s: s.last_seen_ts)
        while self._dangling and len(self._by_fingerprint) + len(self._dangling) > self._max_identities:
            self._dangling.pop(0)

    def _rate_limited(self, now: float) -> bool:
        cutoff = now - 60.0
        while self._new_id_timestamps and self._new_id_timestamps[0] < cutoff:
            self._new_id_timestamps.popleft()
        return len(self._new_id_timestamps) >= self._max_new_per_minute

    def _at_capacity(self) -> bool:
        return len(self._by_fingerprint) + len(self._dangling) >= self._max_identities

    def ingest(
        self,
        parsed: ParsedAdvertisement,
        timestamp: float | None = None,
        location: Location | None = None,
    ) -> tuple[str, LinkConfidence]:
        now = time.time() if timestamp is None else timestamp
        self._migrate_stale_active(now)
        self._evict_if_needed(now)

        if parsed.stable_address_hint:
            key = f"{parsed.family.value}:addr:{parsed.stable_address_hint}"
            state = self._by_fingerprint.get(parsed.fingerprint)
            if state is None:
                state = _IdentityState(key, parsed.family, parsed.fingerprint, now, location, "confirmed")
            state.identity_key = key
            state.last_seen_ts = now
            state.last_location = location
            self._by_fingerprint[parsed.fingerprint] = state
            return key, "confirmed"

        existing = self._by_fingerprint.get(parsed.fingerprint)
        if existing is not None:
            existing.last_seen_ts = now
            existing.last_location = location
            return existing.identity_key, existing.confidence

        # The exact same (unrotated) identifier reappearing after a gap --
        # e.g. sparse/irregular scanning, not an actual key rotation -- is
        # not a guess at all: it's the same cryptographic identifier, so
        # reactivate it as CONFIRMED regardless of how far it moved.
        for state in self._dangling:
            if now - state.last_seen_ts > self._exact_window_s:
                continue
            if state.family == parsed.family and state.last_fingerprint == parsed.fingerprint:
                self._dangling.remove(state)
                state.last_seen_ts = now
                state.last_location = location
                self._by_fingerprint[parsed.fingerprint] = state
                return state.identity_key, state.confidence

        for state in self._dangling:
            if state.family != parsed.family:
                continue
            if now - state.last_seen_ts > self._window_s:
                continue
            if location is None or state.last_location is None:
                continue
            if haversine_m(location, state.last_location) > self._distance_m:
                continue
            self._dangling.remove(state)
            self.link_events.append(
                LinkEvent(
                    identity_key=state.identity_key,
                    from_fingerprint=state.last_fingerprint,
                    to_fingerprint=parsed.fingerprint,
                    confidence="heuristic",
                    reason="same family, within time+distance window of a vanished identifier",
                    timestamp=now,
                )
            )
            state.confidence = "heuristic"
            state.last_fingerprint = parsed.fingerprint
            state.last_seen_ts = now
            state.last_location = location
            self._by_fingerprint[parsed.fingerprint] = state
            return state.identity_key, "heuristic"

        if self._rate_limited(now) or self._at_capacity():
            # Don't mint new identities faster than the rate limit allows,
            # and never exceed the hard cap on tracked identities: fold
            # this sighting into a synthetic "overflow" bucket instead of
            # raising, so a flood of fake/spoofed trackers can't exhaust
            # memory or crowd out real alerts.
            return f"{parsed.family.value}:overflow", "heuristic"

        self._new_id_timestamps.append(now)
        new_key = f"{parsed.family.value}:{uuid.uuid4().hex[:12]}"
        self._by_fingerprint[parsed.fingerprint] = _IdentityState(
            new_key, parsed.family, parsed.fingerprint, now, location, "confirmed"
        )
        return new_key, "confirmed"

    def expire(self, now: float) -> None:
        """Optional periodic hygiene hook: move stale active fingerprints
        into the dangling pool and prune dangling entries past the link
        window, even if no new advertisement has arrived to trigger
        `ingest`'s own (equivalent) housekeeping. Safe to call at any time.
        """
        self._migrate_stale_active(now)
        self._evict_if_needed(now)
