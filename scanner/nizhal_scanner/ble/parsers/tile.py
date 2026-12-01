"""Tile trackers -- EXPERIMENTAL / placeholder.

Research during this project found no publicly confirmed, byte-level BLE
advertisement spec for Tile's own protocol that generalizes across models.
The one academic reverse-engineering source found (Kumar et al., "Security
and Privacy Analysis of Tile's Location Tracking Protocol," USENIX
Security 2026 prepublication) is explicitly scoped to a single model
generation (Tile Mate, 2022) and its byte layout was not read directly in
this session.

This parser is therefore a placeholder: it only matches a BLE local name
containing "tile" (a weak, easily-absent signal -- most trackers do not
broadcast a plaintext name), and is marked EXPERIMENTAL. It exists mainly
so the pluggable-parser architecture has a concrete slot to fill once a
real Tile device is verified against (see the reverse-engineering
workflow in the project README), per the product rule to mark unverified
families as experimental rather than silently omitting them.

Chipolo and Pebblebee are NOT separate parsers: their current-generation
hardware rides on the Apple Find My or Google Find Hub Network protocols
(selected by the owner at setup), so they are detected by those parsers
and only receive a cosmetic `brand_hint` overlay (see registry.py) when a
BLE local name happens to confirm the brand.
"""
from __future__ import annotations

import hashlib

from nizhal_scanner.models import (
    AccessoryState,
    ParseConfidence,
    ParsedAdvertisement,
    RawAdvertisement,
    TrackerFamily,
)
from nizhal_scanner.ble.parsers.base import BaseTrackerParser


class TileParser(BaseTrackerParser):
    family = TrackerFamily.TILE

    def matches(self, adv: RawAdvertisement) -> bool:
        return bool(adv.local_name) and "tile" in adv.local_name.lower()

    def parse(self, adv: RawAdvertisement) -> ParsedAdvertisement | None:
        if not self.matches(adv):
            return None
        fingerprint = hashlib.sha256(adv.address.encode("ascii", "ignore")).hexdigest()[:32]
        return ParsedAdvertisement(
            family=self.family,
            state=AccessoryState.UNKNOWN,
            confidence=ParseConfidence.EXPERIMENTAL,
            fingerprint=fingerprint,
            stable_address_hint=None,
            experimental_fields=("family_signature_unverified", "name_based_placeholder"),
            notes="Possible Tile tracker (local-name heuristic only, unverified)",
        )
