"""Pluggable parser interface for one tracker family.

Every parser must treat `RawAdvertisement` as hostile input: it may be
truncated, padded, or deliberately malformed to try to crash or confuse the
app, or to spoof a tracker identity. A parser must never raise on malformed
input; `matches`/`parse` are called inside a bounded try/except by the
registry, but parsers should still fail closed (return False/None) rather
than relying on that outer guard.
"""
from __future__ import annotations

from abc import ABC, abstractmethod

from nizhal_scanner.models import ParsedAdvertisement, RawAdvertisement, TrackerFamily


class BaseTrackerParser(ABC):
    family: TrackerFamily

    @abstractmethod
    def matches(self, adv: RawAdvertisement) -> bool:
        """Cheap, side-effect-free check: could this advert be our family?"""

    @abstractmethod
    def parse(self, adv: RawAdvertisement) -> ParsedAdvertisement | None:
        """Full parse. Only called after matches() returns True.

        Must return None (never raise) for malformed/ambiguous input.
        """
