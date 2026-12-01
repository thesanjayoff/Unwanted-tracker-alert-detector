from types import SimpleNamespace

from nizhal_scanner.ble.bleak_adapter import from_bleak
from nizhal_scanner.ble.parsers.registry import parse_advertisement
from nizhal_scanner.models import TrackerFamily


def test_from_bleak_reconstructs_apple_manufacturer_data():
    key = bytes(range(22))
    payload = bytes([0x12, 0x19, 0x10]) + key + bytes([0x00])
    fake_adv = SimpleNamespace(
        local_name=None,
        manufacturer_data={0x004C: payload},
        service_data={},
        rssi=-58,
    )
    raw = from_bleak("AA:BB:CC:DD:EE:FF", fake_adv, timestamp=123.0)
    assert raw.ad_structures[0xFF][0:2] == bytes([0x4C, 0x00])
    result = parse_advertisement(raw)
    assert result is not None
    assert result.family == TrackerFamily.APPLE_FINDMY


def test_from_bleak_reconstructs_service_data():
    eid = bytes(range(20))
    fake_adv = SimpleNamespace(
        local_name=None,
        manufacturer_data={},
        service_data={"0000feaa-0000-1000-8000-00805f9b34fb": bytes([0x40]) + eid},
        rssi=-50,
    )
    raw = from_bleak("11:22:33:44:55:66", fake_adv, timestamp=0.0)
    result = parse_advertisement(raw)
    assert result is not None
    assert result.family == TrackerFamily.GOOGLE_FINDHUB


def test_from_bleak_handles_missing_rssi():
    fake_adv = SimpleNamespace(local_name="x", manufacturer_data={}, service_data={})
    raw = from_bleak("00:00:00:00:00:00", fake_adv, timestamp=0.0)
    assert raw.rssi == -127
