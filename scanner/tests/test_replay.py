from nizhal_scanner.models import RawAdvertisement
from nizhal_scanner.replay import record_to_jsonl, replay_from_jsonl


def test_roundtrip(tmp_path):
    path = tmp_path / "capture.jsonl"
    advs = [
        RawAdvertisement(
            timestamp=1.0,
            address="AA:BB:CC:DD:EE:FF",
            rssi=-55,
            ad_structures={0xFF: bytes([0x4C, 0x00, 0x12, 0x19]), 0x16: bytes([0xAA, 0xFE])},
            local_name="Thing",
        ),
        RawAdvertisement(timestamp=2.0, address="11:22:33:44:55:66", rssi=-70, ad_structures={}),
    ]
    count = record_to_jsonl(advs, path)
    assert count == 2

    replayed = list(replay_from_jsonl(path))
    assert len(replayed) == 2
    assert replayed[0].address == "AA:BB:CC:DD:EE:FF"
    assert replayed[0].ad_structures[0xFF] == bytes([0x4C, 0x00, 0x12, 0x19])
    assert replayed[0].local_name == "Thing"
    assert replayed[1].local_name is None
