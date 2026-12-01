import time

import pytest

from nizhal_scanner import storage
from nizhal_scanner.geo import Location, Zone
from nizhal_scanner.models import (
    AccessoryState,
    ParseConfidence,
    ParsedAdvertisement,
    TrackerFamily,
)


@pytest.fixture
def conn(tmp_path):
    return storage.connect(str(tmp_path / "test.db"))


def _parsed(fp="fp-1") -> ParsedAdvertisement:
    return ParsedAdvertisement(
        family=TrackerFamily.APPLE_FINDMY,
        state=AccessoryState.SEPARATED,
        confidence=ParseConfidence.CONFIRMED,
        fingerprint=fp,
        stable_address_hint=None,
    )


def test_record_and_fetch_sighting(conn):
    now = time.time()
    storage.record_sighting(conn, "id-1", _parsed(), now, Location(13.0, 80.0), -60, "walking")
    sightings = storage.get_sightings(conn, "id-1")
    assert len(sightings) == 1
    assert sightings[0].rssi == -60
    assert sightings[0].is_known is False


def test_owner_registration_marks_known(conn):
    now = time.time()
    storage.record_sighting(conn, "id-1", _parsed(), now, None, -60)
    storage.register_owner_tracker(conn, "id-1", "My keys")
    sightings = storage.get_sightings(conn, "id-1")
    assert sightings[0].is_known is True


def test_known_tracker_expiry(conn):
    now = time.time()
    storage.record_sighting(conn, "id-1", _parsed(), now, None, -60)
    storage.register_known_tracker(conn, "id-1", "Friend's tag", expiry_ts=now - 10)  # already expired
    changed = storage.expire_known_trackers(conn, now=now)
    assert changed == 1
    sightings = storage.get_sightings(conn, "id-1")
    assert sightings[0].is_known is False


def test_retention_deletes_old_sightings_unless_flagged(conn):
    now = time.time()
    old_ts = now - 30 * 86400
    storage.record_sighting(conn, "id-old", _parsed("fp-a"), old_ts, None, -60)
    storage.record_sighting(conn, "id-flagged", _parsed("fp-b"), old_ts, None, -60)
    storage.set_flagged(conn, "id-flagged", True, now=now)

    deleted = storage.purge_expired_sightings(conn, retention_days=7, now=now)
    assert deleted == 1
    assert storage.get_sightings(conn, "id-old") == []
    assert len(storage.get_sightings(conn, "id-flagged")) == 1


def test_zones_roundtrip(conn):
    storage.upsert_zone(conn, Zone("home", Location(13.0, 80.0), 100.0))
    zones = storage.list_zones(conn)
    assert len(zones) == 1
    assert zones[0].name == "home"


def test_wipe_everything_clears_all_tables(conn):
    now = time.time()
    storage.record_sighting(conn, "id-1", _parsed(), now, Location(13.0, 80.0), -60)
    storage.upsert_zone(conn, Zone("home", Location(13.0, 80.0), 100.0))
    storage.set_flagged(conn, "id-1", True)

    storage.wipe_everything(conn)

    assert storage.get_sightings(conn, "id-1") == []
    assert storage.list_zones(conn) == []
