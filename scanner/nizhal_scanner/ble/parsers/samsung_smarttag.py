"""Samsung SmartTag / SmartTag+ / SmartTag2 -- EXPERIMENTAL.

Research during this project found no publicly available byte-level
advertisement spec for Samsung's "Galaxy Find Network" offline-finding
beacon. The closest available source is Yu et al., "Security and Privacy
Analysis of Samsung's Crowd-Sourced Bluetooth Location Tracking System"
(USENIX Security 2024), which reverse-engineered the beacon format but
whose exact byte offsets were not read directly in this session.

This parser therefore only flags "a BLE manufacturer-data advert using
Samsung's Bluetooth SIG company identifier (0x0075)" as a *possible*
SmartTag sighting, at EXPERIMENTAL confidence. It must never, by itself,
be allowed to drive more than a low-severity "note" in the detection
engine, and should be verified against a real device (see the
reverse-engineering workflow in the project README) before being trusted
further.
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

_SAMSUNG_COMPANY_ID = bytes([0x75, 0x00])  # Bluetooth SIG-assigned, 0x0075 LE


class SamsungSmartTagParser(BaseTrackerParser):
    family = TrackerFamily.SAMSUNG_SMARTTAG

    def matches(self, adv: RawAdvertisement) -> bool:
        data = adv.ad_structures.get(0xFF)
        return data is not None and len(data) >= 2 and data[0:2] == _SAMSUNG_COMPANY_ID

    def parse(self, adv: RawAdvertisement) -> ParsedAdvertisement | None:
        data = adv.ad_structures.get(0xFF)
        if data is None or len(data) < 2 or data[0:2] != _SAMSUNG_COMPANY_ID:
            return None

        fingerprint = hashlib.sha256(data).hexdigest()[:32]
        return ParsedAdvertisement(
            family=self.family,
            state=AccessoryState.UNKNOWN,
            confidence=ParseConfidence.EXPERIMENTAL,
            fingerprint=fingerprint,
            stable_address_hint=None,
            experimental_fields=("family_signature_unverified", "no_public_byte_spec"),
            notes="Possible Samsung Galaxy Find Network accessory (unverified byte layout)",
        )
