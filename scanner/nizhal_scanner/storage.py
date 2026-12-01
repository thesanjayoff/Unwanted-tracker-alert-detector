"""Local SQLite storage: sightings, owner/known trackers, zones, alerts.

Privacy rules enforced here (see product spec):
  * Everything stays in one local file. Nothing is written anywhere else.
  * Sightings auto-delete after a configurable retention period (default
    7 days) UNLESS their tracker identity has been flagged (an active
    investigation keeps its evidence until the user clears it).
  * A single `wipe_everything` call satisfies "clear everything now."

NOTE on encryption: this Python CLI tool is the prototyping/testing
scanner described in the product spec as optional, for development use on
a laptop. It deliberately does NOT encrypt this SQLite file at rest --
the primary product (the Android app) encrypts its database with a key in
the Android Keystore; see android/app's storage layer. Treat any database
produced by this tool as sensitive and keep it off shared machines.
"""
from __future__ import annotations

import json
import sqlite3
import time
from contextlib import closing
from dataclasses import dataclass

from nizhal_scanner.detection import FollowAssessment, Sighting
from nizhal_scanner.geo import Location, Zone
from nizhal_scanner.models import ParsedAdvertisement

_SCHEMA = """
CREATE TABLE IF NOT EXISTS identities (
    identity_key TEXT PRIMARY KEY,
    family TEXT NOT NULL,
    first_seen REAL NOT NULL,
    last_seen REAL NOT NULL,
    is_owner INTEGER NOT NULL DEFAULT 0,
    is_known INTEGER NOT NULL DEFAULT 0,
    known_label TEXT,
    known_expiry REAL,
    flagged INTEGER NOT NULL DEFAULT 0,
    flagged_at REAL
);

CREATE TABLE IF NOT EXISTS sightings (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    identity_key TEXT NOT NULL,
    family TEXT NOT NULL,
    state TEXT,
    confidence TEXT,
    timestamp REAL NOT NULL,
    lat REAL,
    lon REAL,
    accuracy_m REAL,
    location_source TEXT,
    rssi INTEGER,
    motion_state TEXT,
    battery_level TEXT,
    FOREIGN KEY (identity_key) REFERENCES identities(identity_key)
);
CREATE INDEX IF NOT EXISTS idx_sightings_identity ON sightings(identity_key);
CREATE INDEX IF NOT EXISTS idx_sightings_timestamp ON sightings(timestamp);

CREATE TABLE IF NOT EXISTS zones (
    name TEXT PRIMARY KEY,
    lat REAL NOT NULL,
    lon REAL NOT NULL,
    radius_m REAL NOT NULL
);

CREATE TABLE IF NOT EXISTS link_events (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    identity_key TEXT NOT NULL,
    from_fingerprint TEXT NOT NULL,
    to_fingerprint TEXT NOT NULL,
    confidence TEXT NOT NULL,
    reason TEXT,
    timestamp REAL NOT NULL
);

CREATE TABLE IF NOT EXISTS alerts (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    identity_key TEXT NOT NULL,
    level TEXT NOT NULL,
    category TEXT,
    confidence REAL,
    created_at REAL NOT NULL,
    explanation_json TEXT,
    acknowledged INTEGER NOT NULL DEFAULT 0,
    resolution TEXT
);
"""


def connect(db_path: str) -> sqlite3.Connection:
    conn = sqlite3.connect(db_path)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON")
    with closing(conn.cursor()) as cur:
        cur.executescript(_SCHEMA)
    conn.commit()
    return conn


def record_sighting(
    conn: sqlite3.Connection,
    identity_key: str,
    parsed: ParsedAdvertisement,
    timestamp: float,
    location: Location | None,
    rssi: int,
    motion_state: str = "unknown",
) -> None:
    conn.execute(
        """INSERT INTO identities (identity_key, family, first_seen, last_seen)
           VALUES (?, ?, ?, ?)
           ON CONFLICT(identity_key) DO UPDATE SET last_seen = excluded.last_seen""",
        (identity_key, parsed.family.value, timestamp, timestamp),
    )
    conn.execute(
        """INSERT INTO sightings
           (identity_key, family, state, confidence, timestamp, lat, lon, accuracy_m,
            location_source, rssi, motion_state, battery_level)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        (
            identity_key,
            parsed.family.value,
            parsed.state.value,
            parsed.confidence.value,
            timestamp,
            location.lat if location else None,
            location.lon if location else None,
            location.accuracy_m if location else None,
            location.source if location else None,
            rssi,
            motion_state,
            parsed.battery_level,
        ),
    )
    conn.commit()


def record_link_event(conn: sqlite3.Connection, identity_key: str, from_fp: str, to_fp: str, confidence: str, reason: str, timestamp: float) -> None:
    conn.execute(
        "INSERT INTO link_events (identity_key, from_fingerprint, to_fingerprint, confidence, reason, timestamp) VALUES (?, ?, ?, ?, ?, ?)",
        (identity_key, from_fp, to_fp, confidence, reason, timestamp),
    )
    conn.commit()


def register_owner_tracker(conn: sqlite3.Connection, identity_key: str, label: str) -> None:
    conn.execute(
        "UPDATE identities SET is_owner = 1, is_known = 1, known_label = ?, known_expiry = NULL WHERE identity_key = ?",
        (label, identity_key),
    )
    conn.commit()


def register_known_tracker(conn: sqlite3.Connection, identity_key: str, label: str, expiry_ts: float | None = None) -> None:
    conn.execute(
        "UPDATE identities SET is_known = 1, known_label = ?, known_expiry = ? WHERE identity_key = ?",
        (label, expiry_ts, identity_key),
    )
    conn.commit()


def expire_known_trackers(conn: sqlite3.Connection, now: float | None = None) -> int:
    """Known/friend trackers can carry an expiry (product rule); once past
    it, they go back to being treated as unknown. Returns rows updated."""
    now = time.time() if now is None else now
    cur = conn.execute(
        "UPDATE identities SET is_known = 0, known_label = NULL WHERE known_expiry IS NOT NULL AND known_expiry < ? AND is_owner = 0",
        (now,),
    )
    conn.commit()
    return cur.rowcount


def set_flagged(conn: sqlite3.Connection, identity_key: str, flagged: bool, now: float | None = None) -> None:
    now = time.time() if now is None else now
    conn.execute(
        "UPDATE identities SET flagged = ?, flagged_at = ? WHERE identity_key = ?",
        (1 if flagged else 0, now if flagged else None, identity_key),
    )
    conn.commit()


def is_known_or_owner(conn: sqlite3.Connection, identity_key: str) -> bool:
    row = conn.execute(
        "SELECT is_known, is_owner FROM identities WHERE identity_key = ?", (identity_key,)
    ).fetchone()
    return bool(row and (row["is_known"] or row["is_owner"]))


def get_sightings(conn: sqlite3.Connection, identity_key: str) -> list[Sighting]:
    from nizhal_scanner.models import TrackerFamily

    rows = conn.execute(
        "SELECT * FROM sightings WHERE identity_key = ? ORDER BY timestamp ASC", (identity_key,)
    ).fetchall()
    known = is_known_or_owner(conn, identity_key)
    out = []
    for r in rows:
        loc = (
            Location(r["lat"], r["lon"], r["accuracy_m"] or 50.0, r["location_source"] or "unknown")
            if r["lat"] is not None
            else None
        )
        out.append(
            Sighting(
                identity_key=identity_key,
                family=TrackerFamily(r["family"]),
                timestamp=r["timestamp"],
                location=loc,
                rssi=r["rssi"] or -90,
                motion_state=r["motion_state"] or "unknown",
                is_known=known,
            )
        )
    return out


def record_alert(conn: sqlite3.Connection, assessment: FollowAssessment, now: float | None = None) -> None:
    now = time.time() if now is None else now
    conn.execute(
        "INSERT INTO alerts (identity_key, level, category, confidence, created_at, explanation_json) VALUES (?, ?, ?, ?, ?, ?)",
        (
            assessment.identity_key,
            assessment.alert_level.value,
            assessment.category.value if assessment.category else None,
            assessment.confidence,
            now,
            json.dumps(assessment.explanation),
        ),
    )
    conn.commit()


def upsert_zone(conn: sqlite3.Connection, zone: Zone) -> None:
    conn.execute(
        "INSERT INTO zones (name, lat, lon, radius_m) VALUES (?, ?, ?, ?) "
        "ON CONFLICT(name) DO UPDATE SET lat=excluded.lat, lon=excluded.lon, radius_m=excluded.radius_m",
        (zone.name, zone.center.lat, zone.center.lon, zone.radius_m),
    )
    conn.commit()


def list_zones(conn: sqlite3.Connection) -> list[Zone]:
    rows = conn.execute("SELECT * FROM zones").fetchall()
    return [Zone(r["name"], Location(r["lat"], r["lon"]), r["radius_m"]) for r in rows]


def purge_expired_sightings(conn: sqlite3.Connection, retention_days: float, now: float | None = None) -> int:
    """Delete sightings older than the retention window, except for
    identities the user has flagged (an active investigation keeps its
    evidence until explicitly cleared)."""
    now = time.time() if now is None else now
    cutoff = now - retention_days * 86400
    cur = conn.execute(
        """DELETE FROM sightings WHERE timestamp < ? AND identity_key NOT IN
           (SELECT identity_key FROM identities WHERE flagged = 1)""",
        (cutoff,),
    )
    conn.commit()
    return cur.rowcount


def wipe_everything(conn: sqlite3.Connection) -> None:
    for table in ("sightings", "identities", "link_events", "alerts", "zones"):
        conn.execute(f"DELETE FROM {table}")
    conn.commit()
    conn.execute("VACUUM")
