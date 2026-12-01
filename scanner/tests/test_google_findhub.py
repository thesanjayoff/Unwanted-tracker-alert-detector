from nizhal_scanner.ble.parsers.google_findhub import GoogleFindHubParser
from nizhal_scanner.models import AccessoryState, ParseConfidence, RawAdvertisement

PARSER = GoogleFindHubParser()


def _adv(data: bytes, address: str = "11:22:33:44:55:66") -> RawAdvertisement:
    return RawAdvertisement(timestamp=0.0, address=address, rssi=-55, ad_structures={0x16: data})


def test_normal_mode_160bit():
    eid = bytes(range(20))
    data = bytes([0xAA, 0xFE, 0x40]) + eid
    adv = _adv(data)
    assert PARSER.matches(adv)
    result = PARSER.parse(adv)
    assert result is not None
    assert result.state == AccessoryState.UNKNOWN
    assert result.stable_address_hint is None  # address rotates in normal mode


def test_utp_mode_is_stable_identity():
    eid = bytes(range(20))
    data = bytes([0xAA, 0xFE, 0x41]) + eid
    address = "99:88:77:66:55:44"
    adv = _adv(data, address=address)
    result = PARSER.parse(adv)
    assert result is not None
    assert result.state == AccessoryState.UNWANTED_TRACKING_PROTECTION
    assert result.confidence == ParseConfidence.CONFIRMED
    # UTP mode: address is fixed per spec, so it's usable as a stable link
    assert result.stable_address_hint == address


def test_256bit_curve_with_hashed_flags():
    eid = bytes(range(32))
    hashed_flags = 0b0_00_00001  # UTP bit set (LSB per spec text)
    data = bytes([0xAA, 0xFE, 0x41]) + eid + bytes([hashed_flags])
    adv = _adv(data)
    result = PARSER.parse(adv)
    assert result is not None
    assert "hashed_flags_battery_bits" in result.experimental_fields


def test_rejects_bad_uuid():
    data = bytes([0x00, 0x00, 0x40]) + bytes(20)
    adv = _adv(data)
    assert not PARSER.matches(adv)


def test_never_raises_on_garbage():
    for garbage in (b"", b"\xaa\xfe", bytes(300)):
        adv = _adv(garbage)
        PARSER.matches(adv)
        PARSER.parse(adv)
