from nizhal_scanner.geo import Location
from nizhal_scanner.identity import IdentityLinker
from nizhal_scanner.models import (
    AccessoryState,
    ParseConfidence,
    ParsedAdvertisement,
    TrackerFamily,
)


def _apple_adv(fingerprint: str) -> ParsedAdvertisement:
    return ParsedAdvertisement(
        family=TrackerFamily.APPLE_FINDMY,
        state=AccessoryState.SEPARATED,
        confidence=ParseConfidence.CONFIRMED,
        fingerprint=fingerprint,
        stable_address_hint=None,
    )


def _fhn_utp_adv(fingerprint: str) -> ParsedAdvertisement:
    return ParsedAdvertisement(
        family=TrackerFamily.GOOGLE_FINDHUB,
        state=AccessoryState.UNWANTED_TRACKING_PROTECTION,
        confidence=ParseConfidence.CONFIRMED,
        fingerprint=fingerprint,
        stable_address_hint="AA:BB:CC:DD:EE:FF",
    )


def test_same_fingerprint_stays_same_identity():
    linker = IdentityLinker()
    k1, conf1 = linker.ingest(_apple_adv("fp-1"), timestamp=0, location=Location(1, 1))
    k2, conf2 = linker.ingest(_apple_adv("fp-1"), timestamp=10, location=Location(1, 1))
    assert k1 == k2
    assert conf1 == conf2 == "confirmed"


def test_stable_address_hint_is_always_confirmed_and_grouped():
    linker = IdentityLinker()
    k1, conf1 = linker.ingest(_fhn_utp_adv("fp-a"), timestamp=0, location=Location(1, 1))
    # Different EID fingerprint, same stable address -> still one identity, still confirmed.
    k2, conf2 = linker.ingest(_fhn_utp_adv("fp-b"), timestamp=5, location=Location(1, 1))
    assert k1 == k2
    assert conf1 == conf2 == "confirmed"


def test_rotation_link_within_window_and_distance_is_heuristic():
    linker = IdentityLinker(active_timeout_s=10, rotation_link_window_s=600, rotation_link_distance_m=50)
    k1, _ = linker.ingest(_apple_adv("fp-old"), timestamp=0, location=Location(13.0, 80.0))
    # fp-old goes quiet; a different fingerprint shows up later, close by in
    # time and space -- plausibly the same accessory after a key rotation.
    k2, conf2 = linker.ingest(_apple_adv("fp-new"), timestamp=400, location=Location(13.0003, 80.0))
    assert k2 == k1
    assert conf2 == "heuristic"
    assert linker.link_events
    assert linker.link_events[0].confidence == "heuristic"


def test_rotation_link_rejected_when_too_far():
    linker = IdentityLinker(active_timeout_s=10, rotation_link_window_s=600, rotation_link_distance_m=50)
    k1, _ = linker.ingest(_apple_adv("fp-old"), timestamp=0, location=Location(13.0, 80.0))
    k2, conf2 = linker.ingest(_apple_adv("fp-new"), timestamp=400, location=Location(13.05, 80.0))
    assert k2 != k1
    assert conf2 == "confirmed"  # treated as a brand-new identity, not a guess


def test_rotation_link_rejected_without_location():
    linker = IdentityLinker(active_timeout_s=10, rotation_link_window_s=600, rotation_link_distance_m=50)
    k1, _ = linker.ingest(_apple_adv("fp-old"), timestamp=0, location=Location(13.0, 80.0))
    k2, conf2 = linker.ingest(_apple_adv("fp-new"), timestamp=400, location=None)
    assert k2 != k1  # never link blind, even within the time window


def test_identity_cap_is_enforced():
    linker = IdentityLinker(max_identities=5, max_new_per_minute=1000)
    keys = set()
    for i in range(50):
        k, _ = linker.ingest(_apple_adv(f"fp-{i}"), timestamp=float(i), location=Location(float(i), 0))
        keys.add(k)
    # A flood of 50 never-before-seen fingerprints must not mint 50 real
    # identities: once at capacity, new ones collapse into the overflow
    # bucket instead of growing memory unboundedly.
    assert len(keys) <= 6  # 5 cap + 1 overflow bucket, generously


def test_new_identity_rate_limit():
    linker = IdentityLinker(max_identities=10_000, max_new_per_minute=3)
    keys = [linker.ingest(_apple_adv(f"fp-{i}"), timestamp=1.0, location=None)[0] for i in range(10)]
    overflow_count = sum(1 for k in keys if k.endswith(":overflow"))
    assert overflow_count > 0
