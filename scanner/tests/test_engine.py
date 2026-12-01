from nizhal_scanner import storage
from nizhal_scanner.engine import DetectionEngine
from nizhal_scanner.geo import Location
from nizhal_scanner.models import RawAdvertisement
from nizhal_scanner.synthetic import offset, _ORIGIN


def _apple_raw(timestamp, address, key_bytes) -> RawAdvertisement:
    data = bytes([0x4C, 0x00, 0x12, 0x19, 0x10]) + key_bytes + bytes([0x00])
    return RawAdvertisement(timestamp=timestamp, address=address, rssi=-55, ad_structures={0xFF: data})


def test_engine_ignores_unrecognized_advertisement(tmp_path):
    conn = storage.connect(str(tmp_path / "t.db"))
    engine = DetectionEngine(conn)
    raw = RawAdvertisement(timestamp=0, address="00:00:00:00:00:00", rssi=-80, ad_structures={0x09: b"phone"})
    assert engine.ingest(raw) is None


def test_engine_end_to_end_following_scenario(tmp_path):
    conn = storage.connect(str(tmp_path / "t.db"))
    engine = DetectionEngine(conn, sensitivity="balanced")

    home = _ORIGIN
    places = [home, offset(home, 350, 50), offset(home, 350, 500), offset(home, 350, 950)]
    key_bytes = bytes(range(22))
    t0 = 1_700_000_000.0
    for i, place in enumerate(places):
        for j in range(4):
            ts = t0 + i * 2400 + j * 60
            raw = _apple_raw(ts, "AA:BB:CC:DD:EE:F0", key_bytes)
            engine.ingest(raw, location=place, motion_state="walking")

    from nizhal_scanner.geo import Zone

    zones = [Zone("home", home, radius_m=100)]
    results = engine.assess_all(zones=zones)
    assert len(results) == 1
    (result,) = results.values()
    assert result.alert_level.value != "none"

    alerts = conn.execute("SELECT * FROM alerts").fetchall()
    assert len(alerts) == 1
