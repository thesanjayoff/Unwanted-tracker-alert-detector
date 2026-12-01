"""Shared configuration constants for the Nizhal scanner.

The app name is defined once, in product.config.json at the repo root,
so the whole product can be renamed by editing a single file.
"""
from __future__ import annotations

import json
from pathlib import Path

_PRODUCT_CONFIG_PATH = Path(__file__).resolve().parents[2] / "product.config.json"

try:
    _product = json.loads(_PRODUCT_CONFIG_PATH.read_text(encoding="utf-8"))
except (FileNotFoundError, json.JSONDecodeError):
    _product = {}

APP_NAME: str = _product.get("app_name", "Nizhal")
DISCREET_APP_NAME: str = _product.get("discreet_app_name", "Device Utility")

# --- Privacy & retention defaults (rule: sightings auto-delete after a
# configurable period, default 7 days, unless the tracker is flagged). ---
DEFAULT_RETENTION_DAYS = 7

# --- Follow-detection sensitivity presets ---
DEFAULT_SENSITIVITY = "balanced"  # conservative | balanced | sensitive

# --- Hostile-input / resource-abuse defenses ---
# Caps so a flood of spoofed/malformed advertisements cannot exhaust memory
# or bury real alerts under fabricated tracker identities.
MAX_TRACKED_IDENTIFIERS = 500
MAX_NEW_IDENTIFIERS_PER_MINUTE = 60
MAX_RAW_ADVERTISEMENT_BYTES = 255  # BLE legacy advertisement payload ceiling
