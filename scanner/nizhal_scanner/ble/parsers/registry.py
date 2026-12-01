"""Parser registry: tries each known family's parser against a raw
advertisement, in priority order, and returns the first match.

Safety rule (hostile-input defense): a parser is never trusted to be
exception-safe on its own. Every call into a parser is wrapped here so a
malformed or deliberately hostile advertisement can, at worst, fail to be
recognized as a tracker -- it can never crash or hang the scanner.
"""
from __future__ import annotations

import logging

from nizhal_scanner.config import MAX_RAW_ADVERTISEMENT_BYTES
from nizhal_scanner.models import ParsedAdvertisement, RawAdvertisement
from nizhal_scanner.ble.parsers.base import BaseTrackerParser
from nizhal_scanner.ble.parsers.apple_findmy import AppleFindMyParser
from nizhal_scanner.ble.parsers.google_findhub import GoogleFindHubParser
from nizhal_scanner.ble.parsers.dult_generic import DultGenericParser
from nizhal_scanner.ble.parsers.samsung_smarttag import SamsungSmartTagParser
from nizhal_scanner.ble.parsers.tile import TileParser

log = logging.getLogger(__name__)

# Cosmetic-only brand overlay: these brands ship current-generation
# hardware that rides on the Apple/Google protocols rather than having a
# protocol of their own, so a local-name match should just relabel the
# already-identified family, not create a separate one.
_BRAND_NAME_HINTS = ("chipolo", "pebblebee")

_PARSERS: tuple[BaseTrackerParser, ...] = (
    AppleFindMyParser(),
    GoogleFindHubParser(),
    DultGenericParser(),
    SamsungSmartTagParser(),
    TileParser(),
)


def _brand_hint(adv: RawAdvertisement) -> str | None:
    if not adv.local_name:
        return None
    lowered = adv.local_name.lower()
    for brand in _BRAND_NAME_HINTS:
        if brand in lowered:
            return brand
    return None


def parse_advertisement(adv: RawAdvertisement) -> ParsedAdvertisement | None:
    """Return a ParsedAdvertisement if `adv` matches a known tracker family,
    else None. Never raises.
    """
    if adv.total_bytes() > MAX_RAW_ADVERTISEMENT_BYTES:
        log.warning("rejecting oversized advertisement (%d bytes)", adv.total_bytes())
        return None

    for parser in _PARSERS:
        try:
            if not parser.matches(adv):
                continue
            result = parser.parse(adv)
        except Exception:  # noqa: BLE001 - BLE input is hostile by design
            log.exception("parser %s raised on advertisement; treating as no match", parser.family)
            continue
        if result is None:
            continue

        brand = _brand_hint(adv)
        if brand and result.brand_hint is None:
            result = ParsedAdvertisement(
                family=result.family,
                state=result.state,
                confidence=result.confidence,
                fingerprint=result.fingerprint,
                stable_address_hint=result.stable_address_hint,
                battery_level=result.battery_level,
                experimental_fields=result.experimental_fields,
                brand_hint=brand,
                notes=result.notes,
            )
        return result

    return None
