"""Generic "unwanted tracker" advertisement, per the joint Apple/Google
IETF draft (draft-ledvina-apple-google-unwanted-trackers) that the DULT
working group's drafts build on.

EXPERIMENTAL: the 0xFCB2 service UUID and byte layout below come from
secondary research during this project (not a verbatim read of the draft's
own text in this session), and the IETF accessory-protocol draft itself is
explicitly a work-in-progress (IETF Internet-Draft, expires 2027-04-30 as
of this writing; cite as draft-ietf-dult-accessory-protocol). Treat any
match from this parser as a low-confidence signal pending verification
against a real conforming accessory or a direct read of the ratified spec.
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

_SERVICE_UUID_LE = bytes([0xB2, 0xFC])  # 0xFCB2, little-endian
_MIN_IDENTIFIER_LEN = 6


class DultGenericParser(BaseTrackerParser):
    family = TrackerFamily.DULT_GENERIC

    def matches(self, adv: RawAdvertisement) -> bool:
        data = adv.ad_structures.get(0x16)
        if data is None or len(data) < 2:
            return False
        return data[0:2] == _SERVICE_UUID_LE

    def parse(self, adv: RawAdvertisement) -> ParsedAdvertisement | None:
        data = adv.ad_structures.get(0x16)
        if data is None or len(data) < 2 or data[0:2] != _SERVICE_UUID_LE:
            return None

        remainder = data[2:]
        if len(remainder) < _MIN_IDENTIFIER_LEN:
            return None

        identifier = remainder[:_MIN_IDENTIFIER_LEN]
        status_byte = remainder[_MIN_IDENTIFIER_LEN] if len(remainder) > _MIN_IDENTIFIER_LEN else None

        state = AccessoryState.UNKNOWN
        experimental = ["uuid_and_layout_unverified"]
        if status_byte is not None:
            near_owner = bool(status_byte & 0x01)
            state = AccessoryState.UNKNOWN if near_owner else AccessoryState.SEPARATED
            experimental.append("status_bit_semantics")

        fingerprint = hashlib.sha256(identifier).hexdigest()[:32]

        return ParsedAdvertisement(
            family=self.family,
            state=state,
            confidence=ParseConfidence.EXPERIMENTAL,
            fingerprint=fingerprint,
            stable_address_hint=None,
            experimental_fields=tuple(experimental),
            notes="Generic DULT-track advertisement (IETF draft, work in progress)",
        )
