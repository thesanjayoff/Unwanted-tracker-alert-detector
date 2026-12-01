#!/usr/bin/env python3
"""Nizhal stationary sweeper -- Raspberry Pi companion script (OPTIONAL
hardware stretch goal; not core to the Android app).

NOT TESTED on real Raspberry Pi hardware or a real ESP32 board in this
build -- there was neither available. This reuses the exact same,
already-tested `nizhal_scanner` engine (parsers, identity linking,
follow-detection, encryption-free SQLite storage -- same caveat as the
main scanner about storage encryption, see scanner/README notes) that
backs the Python CLI; only the input source and the "stationary" framing
are new, so correctness of detection itself inherits the main test
suite's coverage. What's unverified is specifically: real BLE radio
behavior on a Pi, and the ESP32 serial protocol below.

Two independent ways to get advertisements in, pick one:

1. `--mode direct`  (DEFAULT, needs no ESP32): the Raspberry Pi's own
   Bluetooth radio scans directly via bleak, exactly like the main
   scanner's `nizhal-scan scan` command, but configured for a STATIONARY
   placement: a single fixed location (yours -- e.g. where your car is
   parked) is attached to every sighting instead of a moving phone's
   location, and continuous scanning never stops for a set duration like
   the interactive CLI does.

2. `--mode serial` (needs the ESP32 firmware in sweeper/esp32/): reads
   newline-delimited JSON sighting lines from the ESP32 over USB serial
   and feeds them into the SAME engine. The ESP32's own family
   classification is logged for cross-checking but NOT trusted -- the
   raw manufacturer-data bytes are re-parsed here through the real,
   tested parsers, so there is exactly one source of truth for "is this
   a tracker" across the whole project.

Usage:
    python nizhal_sweeper.py --mode direct --lat 13.0827 --lon 80.2707 \
        --db sweeper.db --duration 3600
    python nizhal_sweeper.py --mode serial --port /dev/ttyUSB0 \
        --lat 13.0827 --lon 80.2707 --db sweeper.db
"""
from __future__ import annotations

import argparse
import asyncio
import json
import sys
import time

sys.path.insert(0, "../../scanner")  # run from sweeper/raspberrypi/ against the sibling scanner/ package

from nizhal_scanner.engine import DetectionEngine  # noqa: E402
from nizhal_scanner.geo import Location  # noqa: E402
from nizhal_scanner.models import RawAdvertisement  # noqa: E402
from nizhal_scanner.storage import connect  # noqa: E402


def run_direct(args: argparse.Namespace) -> None:
    try:
        from bleak import BleakScanner
    except ImportError:
        print("bleak is required for --mode direct: pip install -e ../../scanner[dev]", file=sys.stderr)
        raise SystemExit(1)

    from nizhal_scanner.ble.bleak_adapter import from_bleak

    conn = connect(args.db)
    engine = DetectionEngine(conn, sensitivity=args.sensitivity)
    location = Location(args.lat, args.lon, accuracy_m=5.0, source="fixed_sweeper_placement")
    motion_state = args.motion

    def on_detection(device, advertisement_data) -> None:
        raw = from_bleak(device.address, advertisement_data, timestamp=time.time())
        engine.ingest(raw, location=location, motion_state=motion_state)

    async def scan() -> None:
        scanner = BleakScanner(detection_callback=on_detection)
        print(f"Scanning continuously for {args.duration}s (stationary mode, fixed location)...")
        await scanner.start()
        await asyncio.sleep(args.duration)
        await scanner.stop()

    asyncio.run(scan())
    _assess_and_report(engine)


def run_serial(args: argparse.Namespace) -> None:
    try:
        import serial
    except ImportError:
        print("pyserial is required for --mode serial: pip install pyserial", file=sys.stderr)
        raise SystemExit(1)

    conn = connect(args.db)
    engine = DetectionEngine(conn, sensitivity=args.sensitivity)
    location = Location(args.lat, args.lon, accuracy_m=5.0, source="fixed_sweeper_placement")

    print(f"Listening on {args.port} for ESP32 sightings (Ctrl+C to stop and assess)...")
    with serial.Serial(args.port, args.baud, timeout=1) as ser:
        try:
            while True:
                line = ser.readline().decode("utf-8", errors="replace").strip()
                if not line:
                    continue
                try:
                    record = json.loads(line)
                except json.JSONDecodeError:
                    continue
                if "address" not in record:
                    continue  # a status line ({"status": ...}), not a sighting

                manufacturer_hex = record.get("manufacturer_hex", "")
                ad_structures = {}
                if manufacturer_hex:
                    ad_structures[0xFF] = bytes.fromhex(manufacturer_hex)

                raw = RawAdvertisement(
                    timestamp=time.time(),
                    address=record.get("address", "00:00:00:00:00:00"),
                    rssi=int(record.get("rssi", -90)),
                    ad_structures=ad_structures,
                )
                motion_state = "vehicle" if record.get("event") in ("arrival", "departure") else "stationary"
                identity_key = engine.ingest(raw, location=location, motion_state=motion_state)
                esp32_guess = record.get("family", "")
                if identity_key and esp32_guess and not identity_key.startswith(esp32_guess):
                    print(f"NOTE: ESP32 guessed family={esp32_guess} but the real parser disagreed ({identity_key})")
        except KeyboardInterrupt:
            pass

    _assess_and_report(engine)


def _assess_and_report(engine: DetectionEngine) -> None:
    results = engine.assess_all()
    alerting = {k: v for k, v in results.items() if v.alert_level.value != "none"}
    print(f"\n{len(results)} tracked identities, {len(alerting)} with an active alert.")
    for key, result in alerting.items():
        print(f"  {key}: {result.alert_level.value} (confidence {result.confidence:.0%})")
        for line in result.explanation:
            print(f"    - {line}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--mode", choices=["direct", "serial"], default="direct")
    parser.add_argument("--db", default="sweeper.db")
    parser.add_argument("--sensitivity", choices=["conservative", "balanced", "sensitive"], default="balanced")
    parser.add_argument("--lat", type=float, required=True, help="fixed latitude of this sweeper's placement")
    parser.add_argument("--lon", type=float, required=True, help="fixed longitude of this sweeper's placement")
    parser.add_argument("--duration", type=float, default=3600.0, help="--mode direct only: seconds to scan")
    parser.add_argument("--motion", default="stationary", help="--mode direct only: motion_state to record")
    parser.add_argument("--port", default="/dev/ttyUSB0", help="--mode serial only: ESP32 serial port")
    parser.add_argument("--baud", type=int, default=115200, help="--mode serial only")
    args = parser.parse_args()

    if args.mode == "direct":
        run_direct(args)
    else:
        run_serial(args)


if __name__ == "__main__":
    main()
