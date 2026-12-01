"""Record/replay format for raw advertisements.

One JSON object per line (JSONL), so captures can be appended to while
scanning and streamed back in during tests without loading a whole file
into memory. This is the format `nizhal-scan record` writes and
`nizhal-scan replay` / the test suite's synthetic generator both read.
"""
from __future__ import annotations

import json
from collections.abc import Iterable, Iterator
from pathlib import Path

from nizhal_scanner.models import RawAdvertisement


def to_jsonable(adv: RawAdvertisement) -> dict:
    return {
        "timestamp": adv.timestamp,
        "address": adv.address,
        "rssi": adv.rssi,
        "ad_structures": {str(k): v.hex() for k, v in adv.ad_structures.items()},
        "local_name": adv.local_name,
    }


def from_jsonable(obj: dict) -> RawAdvertisement:
    return RawAdvertisement(
        timestamp=obj["timestamp"],
        address=obj["address"],
        rssi=obj["rssi"],
        ad_structures={int(k): bytes.fromhex(v) for k, v in obj.get("ad_structures", {}).items()},
        local_name=obj.get("local_name"),
    )


def record_to_jsonl(advertisements: Iterable[RawAdvertisement], path: str | Path) -> int:
    count = 0
    with open(path, "a", encoding="utf-8") as f:
        for adv in advertisements:
            f.write(json.dumps(to_jsonable(adv)) + "\n")
            count += 1
    return count


def append_one(path: str | Path, adv: RawAdvertisement) -> None:
    with open(path, "a", encoding="utf-8") as f:
        f.write(json.dumps(to_jsonable(adv)) + "\n")


def replay_from_jsonl(path: str | Path) -> Iterator[RawAdvertisement]:
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            yield from_jsonable(json.loads(line))
