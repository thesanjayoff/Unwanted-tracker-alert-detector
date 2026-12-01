import string

from hypothesis import given, strategies as st

from nizhal_scanner.ble.parsers.registry import parse_advertisement
from nizhal_scanner.models import RawAdvertisement, TrackerFamily


def test_dult_generic_matches_uuid():
    identifier = bytes(range(6))
    data = bytes([0xB2, 0xFC]) + identifier + bytes([0x00])
    adv = RawAdvertisement(timestamp=0, address="00:00:00:00:00:00", rssi=-70, ad_structures={0x16: data})
    result = parse_advertisement(adv)
    assert result is not None
    assert result.family == TrackerFamily.DULT_GENERIC


def test_samsung_company_id_heuristic():
    data = bytes([0x75, 0x00]) + bytes(10)
    adv = RawAdvertisement(timestamp=0, address="00:00:00:00:00:00", rssi=-70, ad_structures={0xFF: data})
    result = parse_advertisement(adv)
    assert result is not None
    assert result.family == TrackerFamily.SAMSUNG_SMARTTAG
    assert "no_public_byte_spec" in result.experimental_fields


def test_tile_name_heuristic_and_brand_hint_overlay():
    adv = RawAdvertisement(
        timestamp=0, address="00:00:00:00:00:00", rssi=-70, ad_structures={}, local_name="Chipolo ONE"
    )
    # Chipolo alone (no Apple/Google header) should not be misidentified as Tile.
    assert parse_advertisement(adv) is None

    tile_adv = RawAdvertisement(
        timestamp=0, address="00:00:00:00:00:00", rssi=-70, ad_structures={}, local_name="My Tile"
    )
    result = parse_advertisement(tile_adv)
    assert result is not None
    assert result.family == TrackerFamily.TILE


def test_unrecognized_advertisement_returns_none():
    adv = RawAdvertisement(
        timestamp=0, address="00:00:00:00:00:00", rssi=-70, ad_structures={0x09: b"MyPhone"}
    )
    assert parse_advertisement(adv) is None


def test_oversized_advertisement_rejected():
    data = bytes([0x4C, 0x00, 0x12, 0x19]) + bytes(500)
    adv = RawAdvertisement(timestamp=0, address="00:00:00:00:00:00", rssi=-70, ad_structures={0xFF: data})
    assert parse_advertisement(adv) is None


# --- Fuzzing: malformed/hostile advertisements must never crash the registry ---

_ad_type_strategy = st.integers(min_value=0, max_value=255)
_bytes_strategy = st.binary(min_size=0, max_size=64)
_name_strategy = st.text(alphabet=string.printable, max_size=32)


@given(
    ad_map=st.dictionaries(_ad_type_strategy, _bytes_strategy, max_size=5),
    name=st.one_of(st.none(), _name_strategy),
    rssi=st.integers(min_value=-120, max_value=0),
)
def test_registry_never_raises_on_arbitrary_input(ad_map, name, rssi):
    adv = RawAdvertisement(
        timestamp=0.0,
        address="DE:AD:BE:EF:00:00",
        rssi=rssi,
        ad_structures=ad_map,
        local_name=name,
    )
    parse_advertisement(adv)  # must not raise
