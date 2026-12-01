"""Apple Find My / "Offline Finding" advertisement parser.

Covers AirTags and any accessory certified for the Find My network, in the
state where they are separated from their owner and broadcasting publicly
(the only state a third-party scanner can ever observe for this family —
see the module-level note on AccessoryState.SEPARATED).

Header bytes (CONFIRMED by multiple independent public sources: the
OpenHaystack project, the PoPETS 2021 "Who Can Find My Devices?" paper, and
the PETS 2023 "Track You" paper on AirTag safety alerts):

    AD type 0xFF (Manufacturer Specific Data)
      company_id  = 0x004C little-endian  -> bytes 4C 00   (Apple)
      apple_type  = 0x12                                   (Offline Finding)
      apple_len   = 0x19 (commonly cited; treated permissively, see below)
      status      = 1 byte
      public_key  = 22 bytes (of a 28-byte rotating EC public key; the
                    remaining 6 bytes of the key are broadcast as the BLE
                    device address itself, per OpenHaystack's firmware and
                    Advertisement.swift)
      hint        = 1 byte

Sources disagree on the exact bit semantics of `status` (battery bits) and
on the precise TLV length accounting (see EXPERIMENTAL fields below) and on
the identifier-rotation interval (15 min vs ~24h reported in different
sources) -- those specifics are therefore treated as best-effort and never
used alone to drive a high-severity alert. The core family identification
(company id + type byte + plausible length) is treated as CONFIRMED.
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

_APPLE_COMPANY_ID = bytes([0x4C, 0x00])
_OFFLINE_FINDING_TYPE = 0x12
_KEY_LEN = 22
_MIN_PAYLOAD_LEN = 1 + _KEY_LEN  # status + key, hint byte is optional/best-effort


def _mac_bytes(address: str) -> bytes | None:
    try:
        parts = address.split(":")
        if len(parts) != 6:
            return None
        return bytes(int(p, 16) for p in parts)
    except ValueError:
        return None


class AppleFindMyParser(BaseTrackerParser):
    family = TrackerFamily.APPLE_FINDMY

    def matches(self, adv: RawAdvertisement) -> bool:
        data = adv.ad_structures.get(0xFF)
        if data is None or len(data) < 4:
            return False
        return data[0:2] == _APPLE_COMPANY_ID and data[2] == _OFFLINE_FINDING_TYPE

    def parse(self, adv: RawAdvertisement) -> ParsedAdvertisement | None:
        data = adv.ad_structures.get(0xFF)
        if data is None or len(data) < 4:
            return None
        if data[0:2] != _APPLE_COMPANY_ID or data[2] != _OFFLINE_FINDING_TYPE:
            return None

        declared_len = data[3]
        payload = data[4:]
        if len(payload) < _MIN_PAYLOAD_LEN:
            return None  # too short to contain status+key; reject, don't guess

        experimental: list[str] = []
        # Sources disagree by ~1 byte on how `declared_len` is accounted for;
        # accept a small window rather than hard-failing on it.
        if not (_MIN_PAYLOAD_LEN - 1 <= declared_len <= _MIN_PAYLOAD_LEN + 2):
            experimental.append("declared_length_mismatch")

        status_byte = payload[0]
        key_bytes = payload[1 : 1 + _KEY_LEN]
        hint_byte = payload[1 + _KEY_LEN] if len(payload) > 1 + _KEY_LEN else None
        if hint_byte is None:
            experimental.append("hint_byte_missing")

        # Battery bits: commercial sources place a 2-bit level in the top
        # bits of the status byte (0=full,1=medium,2=low,3=critical); not
        # independently confirmed against Apple's own documentation.
        battery_bits = (status_byte >> 6) & 0b11
        battery_level = {0: "normal", 1: "normal", 2: "low", 3: "critical"}.get(
            battery_bits, "unknown"
        )
        experimental.append("battery_bit_semantics")

        # Cross-check: the first 6 key bytes should equal the BLE address
        # (with the 2 top bits forced for a random-static address). This is
        # not required to accept the parse (address may be unavailable or
        # already resolved by the OS), but strengthens fingerprint confidence
        # when it holds.
        mac = _mac_bytes(adv.address)
        key_address_consistent = False
        if mac is not None:
            masked_mac0 = mac[0] | 0b1100_0000
            masked_key0 = key_bytes[0] | 0b1100_0000
            key_address_consistent = (
                masked_mac0 == masked_key0 and mac[1:6] == key_bytes[1:6]
            )
        if not key_address_consistent:
            experimental.append("key_address_cross_check_failed")

        fingerprint = hashlib.sha256(key_bytes).hexdigest()[:32]

        return ParsedAdvertisement(
            family=self.family,
            # Only the separated/lost broadcast is ever visible to a
            # third-party scanner for this family (see module docstring).
            state=AccessoryState.SEPARATED,
            confidence=ParseConfidence.CONFIRMED,
            fingerprint=fingerprint,
            stable_address_hint=None,  # address rotates with the key; not stable
            battery_level=battery_level,
            experimental_fields=tuple(experimental),
            notes="Apple Find My / Offline Finding (separated-from-owner broadcast)",
        )
