"""Wires the pieces together: parse -> link identity -> store -> assess.

This is the one module that knows about all the others; it is what
`cli.py` (live scanning, replay) drives. Keeping it separate from `scan.py`
means the exact same pipeline runs whether advertisements come from a real
adapter or from a recorded `.jsonl` capture.
"""
from __future__ import annotations

import sqlite3

from nizhal_scanner.ble.parsers.registry import parse_advertisement
from nizhal_scanner.detection import PRESETS, annotate_transit_context, assess
from nizhal_scanner.geo import Location
from nizhal_scanner.identity import IdentityLinker
from nizhal_scanner.models import RawAdvertisement
from nizhal_scanner.storage import get_sightings, is_known_or_owner, record_alert, record_sighting


class DetectionEngine:
    def __init__(self, conn: sqlite3.Connection, sensitivity: str = "balanced") -> None:
        self.conn = conn
        self.sensitivity = sensitivity
        self.linker = IdentityLinker()

    def ingest(
        self,
        raw: RawAdvertisement,
        location: Location | None = None,
        motion_state: str = "unknown",
    ) -> str | None:
        """Parse one advertisement and store it if it's a recognized
        tracker family. Returns the identity_key, or None if unrecognized."""
        parsed = parse_advertisement(raw)
        if parsed is None:
            return None
        identity_key, _confidence = self.linker.ingest(parsed, raw.timestamp, location)
        record_sighting(self.conn, identity_key, parsed, raw.timestamp, location, raw.rssi, motion_state)
        return identity_key

    def assess_all(self, zones=None):
        """Re-run follow-detection for every identity with any stored
        sightings, applying transit co-traveller filtering across all of
        them together. Returns {identity_key: FollowAssessment}, and
        persists any resulting alert.
        """
        rows = self.conn.execute("SELECT DISTINCT identity_key FROM identities").fetchall()
        streams = {}
        for row in rows:
            key = row["identity_key"]
            if is_known_or_owner(self.conn, key):
                continue
            sightings = get_sightings(self.conn, key)
            if sightings:
                streams[key] = sightings

        thresholds = PRESETS[self.sensitivity]
        streams = annotate_transit_context(streams, thresholds.transit_window_s, thresholds.transit_min_fellow_trackers)

        results = {}
        for key, sightings in streams.items():
            result = assess(key, sightings, zones=zones, sensitivity=self.sensitivity)
            results[key] = result
            if result.alert_level.value != "none":
                record_alert(self.conn, result)
        return results
