"""Converts bleak's advertisement callback shape into our own
`RawAdvertisement`, so the parser registry never has to know bleak exists.

bleak already strips the AD type/length framing for us and hands back
`manufacturer_data: dict[int company_id, bytes]` and
`service_data: dict[str uuid, bytes]`. We reconstruct the raw AD
*structure value* our parsers expect (company id or UUID bytes back in
front of the payload) so the exact same parser code also works against
hand-built test payloads and recorded/replayed captures.
"""
from __future__ import annotations

import re
import struct

from nizhal_scanner.models import RawAdvertisement

_SHORT_UUID_RE = re.compile(r"^0000([0-9a-fA-F]{4})-0000-1000-8000-00805f9b34fb$")


def _short_uuid_bytes_le(uuid_str: str) -> bytes | None:
    m = _SHORT_UUID_RE.match(uuid_str)
    if not m:
        return None
    value = int(m.group(1), 16)
    return struct.pack("<H", value)


def from_bleak(address: str, advertisement_data, timestamp: float) -> RawAdvertisement:
    """`advertisement_data` is a bleak AdvertisementData (duck-typed here to
    avoid a hard import dependency in code that doesn't need bleak, e.g.
    the replay tool)."""
    ad_structures: dict[int, bytes] = {}

    manufacturer_data = getattr(advertisement_data, "manufacturer_data", None) or {}
    for company_id, payload in manufacturer_data.items():
        # Only one manufacturer-data AD structure fits our model; if a
        # device sends several, the first one wins (rare in practice).
        ad_structures.setdefault(0xFF, struct.pack("<H", company_id) + bytes(payload))

    service_data = getattr(advertisement_data, "service_data", None) or {}
    for uuid_str, payload in service_data.items():
        uuid_bytes = _short_uuid_bytes_le(uuid_str)
        if uuid_bytes is not None:
            ad_structures.setdefault(0x16, uuid_bytes + bytes(payload))

    rssi = getattr(advertisement_data, "rssi", None)
    if rssi is None:
        rssi = -127

    return RawAdvertisement(
        timestamp=timestamp,
        address=address,
        rssi=rssi,
        ad_structures=ad_structures,
        local_name=getattr(advertisement_data, "local_name", None),
    )
