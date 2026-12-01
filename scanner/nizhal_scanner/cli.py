"""Command-line entry point: `nizhal-scan <subcommand> ...`.

Defensive-only tool; see README.md. Everything here operates on one local
SQLite file you choose with --db; nothing is sent anywhere.
"""
from __future__ import annotations

import argparse
import asyncio
import json
import sys
import time

from nizhal_scanner.config import APP_NAME, DEFAULT_RETENTION_DAYS, DEFAULT_SENSITIVITY
from nizhal_scanner.geo import Location, Zone
from nizhal_scanner.engine import DetectionEngine
from nizhal_scanner import storage


def _open(args) -> "sqlite3.Connection":
    return storage.connect(args.db)


def cmd_scan(args) -> int:
    from nizhal_scanner.scan import live_scan

    conn = _open(args)
    engine = DetectionEngine(conn, sensitivity=args.sensitivity)
    location = Location(args.lat, args.lon) if args.lat is not None and args.lon is not None else None
    print(f"{APP_NAME}: scanning for {args.duration:.0f}s (Ctrl+C to stop early)...")
    matched = asyncio.run(live_scan(engine, args.duration, location=location, motion_state=args.motion))
    print(f"Matched {matched} tracker advertisement(s).")
    zones = storage.list_zones(conn)
    results = engine.assess_all(zones=zones)
    _print_assessments(results)
    return 0


def cmd_record(args) -> int:
    from nizhal_scanner.scan import record_raw

    print(f"Recording raw advertisements for {args.duration:.0f}s to {args.out} ...")
    count = asyncio.run(record_raw(args.duration, args.out))
    print(f"Captured {count} advertisement(s).")
    return 0


def cmd_replay(args) -> int:
    from nizhal_scanner.replay import replay_from_jsonl

    conn = _open(args)
    engine = DetectionEngine(conn, sensitivity=args.sensitivity)
    location = Location(args.lat, args.lon) if args.lat is not None and args.lon is not None else None
    matched = 0
    for raw in replay_from_jsonl(args.input):
        if engine.ingest(raw, location=location, motion_state=args.motion) is not None:
            matched += 1
    print(f"Replayed capture: matched {matched} tracker advertisement(s).")
    zones = storage.list_zones(conn)
    results = engine.assess_all(zones=zones)
    _print_assessments(results)
    return 0


def cmd_assess(args) -> int:
    conn = _open(args)
    engine = DetectionEngine(conn, sensitivity=args.sensitivity)
    zones = storage.list_zones(conn)
    results = engine.assess_all(zones=zones)
    _print_assessments(results)
    return 0


def _print_assessments(results: dict) -> None:
    if not results:
        print("No tracked identities with stored sightings yet.")
        return
    for key, result in results.items():
        print(f"\n[{result.alert_level.value.upper()}] {key}")
        if result.category:
            print(f"  category: {result.category.value}")
        print(f"  confidence: {result.confidence:.2f}")
        for line in result.explanation:
            print(f"  - {line}")


def cmd_register_owner(args) -> int:
    conn = _open(args)
    storage.register_owner_tracker(conn, args.identity_key, args.label)
    print(f"Registered '{args.identity_key}' as your own tracker ({args.label}).")
    return 0


def cmd_register_known(args) -> int:
    conn = _open(args)
    expiry = time.time() + args.expiry_days * 86400 if args.expiry_days else None
    storage.register_known_tracker(conn, args.identity_key, args.label, expiry_ts=expiry)
    print(f"Registered '{args.identity_key}' as known ({args.label}).")
    return 0


def cmd_zone_set(args) -> int:
    conn = _open(args)
    storage.upsert_zone(conn, Zone(args.name, Location(args.lat, args.lon), args.radius))
    print(f"Zone '{args.name}' set.")
    return 0


def cmd_zone_list(args) -> int:
    conn = _open(args)
    for zone in storage.list_zones(conn):
        print(f"{zone.name}: ({zone.center.lat}, {zone.center.lon}) radius={zone.radius_m}m")
    return 0


def cmd_purge(args) -> int:
    conn = _open(args)
    deleted = storage.purge_expired_sightings(conn, args.retention_days)
    expired_known = storage.expire_known_trackers(conn)
    print(f"Deleted {deleted} expired sighting(s). Un-marked {expired_known} expired known tracker(s).")
    return 0


def cmd_wipe(args) -> int:
    conn = _open(args)
    if not args.yes:
        confirm = input("This permanently deletes everything in this database. Type 'yes' to continue: ")
        if confirm.strip().lower() != "yes":
            print("Aborted.")
            return 1
    storage.wipe_everything(conn)
    print("All data wiped.")
    return 0


def cmd_demo(args) -> int:
    """Seed the database with synthetic scenarios so the app/CLI has
    something to show on first run without any real hardware."""
    from nizhal_scanner import synthetic
    from nizhal_scanner.models import ParsedAdvertisement, ParseConfidence, AccessoryState

    conn = _open(args)
    for builder in synthetic.ALL_SCENARIOS:
        scenario = builder()
        for zone in scenario.zones:
            storage.upsert_zone(conn, zone)
        for identity_key, sightings in scenario.streams.items():
            full_key = f"demo:{scenario.name}:{identity_key}"
            for s in sightings:
                parsed = ParsedAdvertisement(
                    family=s.family,
                    state=AccessoryState.UNKNOWN,
                    confidence=ParseConfidence.CONFIRMED,
                    fingerprint=full_key,
                    stable_address_hint=None,
                )
                storage.record_sighting(conn, full_key, parsed, s.timestamp, s.location, s.rssi, s.motion_state)
                if s.is_known:
                    storage.register_known_tracker(conn, full_key, "Demo known tracker")
    print(f"Seeded demo data from {len(synthetic.ALL_SCENARIOS)} synthetic scenarios into {args.db}.")
    return 0


def cmd_evaluate(args) -> int:
    """Runs the synthetic-data evaluation harness -- see evaluation.py's
    module docstring for what this does and doesn't prove."""
    from nizhal_scanner.evaluation import format_report

    report = format_report(sensitivity=args.sensitivity, seeds_per_scenario=args.seeds_per_scenario)
    print(report)
    if args.out:
        with open(args.out, "w", encoding="utf-8") as f:
            f.write(report + "\n")
        print(f"\nAlso wrote this report to {args.out}")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="nizhal-scan", description=f"{APP_NAME} passive BLE tracker scanner (local-only, defensive).")
    sub = parser.add_subparsers(dest="command", required=True)

    def add_common(p):
        p.add_argument("--db", default="nizhal.db", help="SQLite database path")

    p = sub.add_parser("scan", help="Live scan and run follow-detection")
    add_common(p)
    p.add_argument("--duration", type=float, default=30.0)
    p.add_argument("--sensitivity", choices=["conservative", "balanced", "sensitive"], default=DEFAULT_SENSITIVITY)
    p.add_argument("--lat", type=float, default=None)
    p.add_argument("--lon", type=float, default=None)
    p.add_argument("--motion", default="unknown")
    p.set_defaults(func=cmd_scan)

    p = sub.add_parser("record", help="Record raw advertisements to a .jsonl capture")
    p.add_argument("--duration", type=float, default=30.0)
    p.add_argument("--out", required=True)
    p.set_defaults(func=cmd_record)

    p = sub.add_parser("replay", help="Replay a .jsonl capture through the detection engine")
    add_common(p)
    p.add_argument("--input", required=True)
    p.add_argument("--sensitivity", choices=["conservative", "balanced", "sensitive"], default=DEFAULT_SENSITIVITY)
    p.add_argument("--lat", type=float, default=None)
    p.add_argument("--lon", type=float, default=None)
    p.add_argument("--motion", default="unknown")
    p.set_defaults(func=cmd_replay)

    p = sub.add_parser("assess", help="Re-run follow-detection over stored sightings")
    add_common(p)
    p.add_argument("--sensitivity", choices=["conservative", "balanced", "sensitive"], default=DEFAULT_SENSITIVITY)
    p.set_defaults(func=cmd_assess)

    p = sub.add_parser("register-owner", help="Mark a tracker identity as your own")
    add_common(p)
    p.add_argument("--identity-key", required=True)
    p.add_argument("--label", required=True)
    p.set_defaults(func=cmd_register_owner)

    p = sub.add_parser("register-known", help="Mark a tracker identity as known (friend/family), with optional expiry")
    add_common(p)
    p.add_argument("--identity-key", required=True)
    p.add_argument("--label", required=True)
    p.add_argument("--expiry-days", type=float, default=None)
    p.set_defaults(func=cmd_register_known)

    p = sub.add_parser("zone-set", help="Set a home/work zone")
    add_common(p)
    p.add_argument("--name", required=True, choices=["home", "work"])
    p.add_argument("--lat", type=float, required=True)
    p.add_argument("--lon", type=float, required=True)
    p.add_argument("--radius", type=float, default=120.0)
    p.set_defaults(func=cmd_zone_set)

    p = sub.add_parser("zone-list", help="List configured zones")
    add_common(p)
    p.set_defaults(func=cmd_zone_list)

    p = sub.add_parser("purge", help="Delete expired sightings (retention policy)")
    add_common(p)
    p.add_argument("--retention-days", type=float, default=DEFAULT_RETENTION_DAYS)
    p.set_defaults(func=cmd_purge)

    p = sub.add_parser("wipe", help="Delete EVERYTHING in this database")
    add_common(p)
    p.add_argument("--yes", action="store_true", help="skip confirmation prompt")
    p.set_defaults(func=cmd_wipe)

    p = sub.add_parser("demo", help="Seed synthetic demo data (no hardware required)")
    add_common(p)
    p.set_defaults(func=cmd_demo)

    p = sub.add_parser("evaluate", help="Run the synthetic-data evaluation harness (no hardware required)")
    p.add_argument("--sensitivity", choices=["conservative", "balanced", "sensitive"], default=DEFAULT_SENSITIVITY)
    p.add_argument("--seeds-per-scenario", type=int, default=30)
    p.add_argument("--out", default=None, help="also write the report to this file")
    p.set_defaults(func=cmd_evaluate)

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
