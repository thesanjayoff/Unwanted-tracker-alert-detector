"""Live BLE scanning via bleak (Windows/Linux/macOS).

This is the prototyping/testing scanner described in the product spec --
useful for capturing real advertisements to replay in tests, and for
sanity-checking parsers against real hardware you own. It has no GPS, so
sightings are recorded without a location unless a fixed one is supplied
with --lat/--lon (meant for a stationary desk test, not real use -- the
Android app is what attaches real, moving locations to sightings).
"""
from __future__ import annotations

import asyncio
import logging
import time
from pathlib import Path

from nizhal_scanner.ble.bleak_adapter import from_bleak
from nizhal_scanner.geo import Location

log = logging.getLogger(__name__)


async def record_raw(duration_s: float, out_path: str | Path) -> int:
    """Scan for `duration_s` seconds and append every advertisement seen to
    a .jsonl capture file, verbatim (for replay / parser development)."""
    from bleak import BleakScanner

    from nizhal_scanner.replay import append_one

    count = 0

    def _callback(device, advertisement_data) -> None:
        nonlocal count
        raw = from_bleak(device.address, advertisement_data, timestamp=time.time())
        append_one(out_path, raw)
        count += 1

    async with BleakScanner(_callback):
        await asyncio.sleep(duration_s)
    return count


async def live_scan(
    engine,
    duration_s: float,
    location: Location | None = None,
    motion_state: str = "unknown",
) -> int:
    """Scan for `duration_s` seconds, feeding every advertisement into an
    already-constructed `nizhal_scanner.engine.DetectionEngine`. Returns the
    number of advertisements that matched a known tracker family."""
    from bleak import BleakScanner

    matched = 0

    def _callback(device, advertisement_data) -> None:
        nonlocal matched
        raw = from_bleak(device.address, advertisement_data, timestamp=time.time())
        identity_key = engine.ingest(raw, location=location, motion_state=motion_state)
        if identity_key is not None:
            matched += 1
            log.info("tracker advertisement: %s (family-linked id=%s)", raw.address, identity_key)

    async with BleakScanner(_callback):
        await asyncio.sleep(duration_s)
    return matched
