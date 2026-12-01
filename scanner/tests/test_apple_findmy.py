from nizhal_scanner.ble.parsers.apple_findmy import AppleFindMyParser
from nizhal_scanner.models import AccessoryState, ParseConfidence, RawAdvertisement

PARSER = AppleFindMyParser()


def _adv(data: bytes, address: str = "AA:BB:CC:DD:EE:FF") -> RawAdvertisement:
    return RawAdvertisement(timestamp=0.0, address=address, rssi=-60, ad_structures={0xFF: data})


def test_matches_header():
    key = bytes(range(22))
    data = bytes([0x4C, 0x00, 0x12, 0x19, 0x10]) + key + bytes([0x00])
    adv = _adv(data)
    assert PARSER.matches(adv)
    result = PARSER.parse(adv)
    assert result is not None
    assert result.state == AccessoryState.SEPARATED
    assert result.confidence == ParseConfidence.CONFIRMED
    assert len(result.fingerprint) == 32


def test_key_address_consistency_detected():
    key = bytes([0x12, 0x34, 0x56, 0x78, 0x9A, 0xBC]) + bytes(range(16))
    # top 2 bits of mac byte0 forced to match forced-random-static key byte0
    mac_byte0 = key[0] | 0b1100_0000
    address = ":".join(f"{b:02X}" for b in (mac_byte0, *key[1:6]))
    status = 0x10
    data = bytes([0x4C, 0x00, 0x12, 0x19, status]) + key + bytes([0x00])
    adv = _adv(data, address=address)
    result = PARSER.parse(adv)
    assert result is not None
    assert "key_address_cross_check_failed" not in result.experimental_fields


def test_rejects_wrong_company_id():
    data = bytes([0x00, 0x00, 0x12, 0x19]) + bytes(24)
    adv = _adv(data)
    assert not PARSER.matches(adv)
    assert PARSER.parse(adv) is None


def test_rejects_truncated_payload():
    data = bytes([0x4C, 0x00, 0x12, 0x19, 0x10]) + bytes(5)  # way too short
    adv = _adv(data)
    assert PARSER.matches(adv)  # header alone matches
    assert PARSER.parse(adv) is None  # but parse must reject, not crash


def test_never_raises_on_garbage():
    for garbage in (b"", b"\x4c\x00", b"\x4c\x00\x12", bytes(300)):
        adv = _adv(garbage)
        PARSER.matches(adv)
        PARSER.parse(adv)  # must not raise
