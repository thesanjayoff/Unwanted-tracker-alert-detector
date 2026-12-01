"""Google "Find Hub Network" (FHN, formerly FMDN) accessory parser.

Source: Google's own public spec page,
https://developers.google.com/nearby/fast-pair/specifications/extensions/fmdn
(fetched and quoted verbatim during this project's research; CONFIRMED,
primary source -- not a secondary write-up).

Advertisement (AD type 0x16, Service Data - 16-bit UUID):

    service_uuid  = 0xFEAA little-endian -> bytes AA FE
    frame_type    = 1 byte: 0x40 normal, 0x41 = Unwanted Tracking
                    Protection (UTP) mode -- Google's page explicitly maps
                    UTP mode to the DULT "separated state." CONFIRMED.
    eid           = 20 bytes (160-bit curve) or 32 bytes (256-bit curve) --
                    an Ephemeral Identifier, rotates on a fixed ~1024s
                    (2^10) schedule with 1-204s of random jitter.
    hashed_flags  = 1 trailing byte, OPTIONAL (omitted when unsupported):
                    bits 0-4 reserved(0), bits 5-6 battery level
                    (00 unsupported / 01 normal / 10 low / 11 critical),
                    bit 7 = UTP flag (redundant with frame_type).
                    Byte is XORed with the LSB of SHA256(r); decoding its
                    battery sub-field is treated as EXPERIMENTAL here since
                    it duplicates information we already get, more
                    reliably, from `frame_type`.

Key behavioural fact used for identifier-rotation linking: per the spec,
"the BLE address rotates with [the EID], except in UTP mode, when the FHN
address is fixed." That means once an accessory enters the
separated/UTP state -- i.e. exactly the state this app cares about -- its
BLE address becomes a CONFIRMED, high-confidence stable identifier for
linking sightings across time, even though the EID payload itself still
looks different advert to advert in most captures. This is the one tracker
family in this codebase where cross-sighting identity linking does not need
to be labelled experimental.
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

_SERVICE_UUID_LE = bytes([0xAA, 0xFE])
_FRAME_NORMAL = 0x40
_FRAME_UTP = 0x41
_EID_LEN_160 = 20
_EID_LEN_256 = 32


class GoogleFindHubParser(BaseTrackerParser):
    family = TrackerFamily.GOOGLE_FINDHUB

    def matches(self, adv: RawAdvertisement) -> bool:
        data = adv.ad_structures.get(0x16)
        if data is None or len(data) < 3:
            return False
        return data[0:2] == _SERVICE_UUID_LE and data[2] in (_FRAME_NORMAL, _FRAME_UTP)

    def parse(self, adv: RawAdvertisement) -> ParsedAdvertisement | None:
        data = adv.ad_structures.get(0x16)
        if data is None or len(data) < 3:
            return None
        if data[0:2] != _SERVICE_UUID_LE:
            return None

        frame_type = data[2]
        if frame_type not in (_FRAME_NORMAL, _FRAME_UTP):
            return None

        remainder = data[3:]
        experimental: list[str] = []
        eid: bytes
        hashed_flags: int | None = None
        if len(remainder) in (_EID_LEN_160, _EID_LEN_160 + 1):
            eid = remainder[:_EID_LEN_160]
            if len(remainder) == _EID_LEN_160 + 1:
                hashed_flags = remainder[_EID_LEN_160]
        elif len(remainder) in (_EID_LEN_256, _EID_LEN_256 + 1):
            eid = remainder[:_EID_LEN_256]
            if len(remainder) == _EID_LEN_256 + 1:
                hashed_flags = remainder[_EID_LEN_256]
        else:
            return None  # neither curve size fits; reject rather than guess

        battery_level = "unknown"
        if hashed_flags is not None:
            battery_bits = (hashed_flags >> 1) & 0b11
            battery_level = {0: "unknown", 1: "normal", 2: "low", 3: "critical"}.get(
                battery_bits, "unknown"
            )
            experimental.append("hashed_flags_battery_bits")
        else:
            experimental.append("hashed_flags_absent")

        is_utp = frame_type == _FRAME_UTP
        state = AccessoryState.UNWANTED_TRACKING_PROTECTION if is_utp else AccessoryState.UNKNOWN

        fingerprint = hashlib.sha256(eid).hexdigest()[:32]
        stable_address_hint = adv.address if is_utp else None

        return ParsedAdvertisement(
            family=self.family,
            state=state,
            confidence=ParseConfidence.CONFIRMED,
            fingerprint=fingerprint,
            stable_address_hint=stable_address_hint,
            battery_level=battery_level,
            experimental_fields=tuple(experimental),
            notes=(
                "Google Find Hub Network accessory"
                + (" (unwanted tracking protection / separated mode)" if is_utp else "")
            ),
        )
