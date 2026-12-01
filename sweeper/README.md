# Nizhal stationary sweeper (optional hardware stretch goal)

**Honesty note, read first:** nothing in this directory has been tested
against real ESP32 or Raspberry Pi hardware. There was none available
in the environment this project was built in. Both pieces below are
written against publicly documented APIs (Arduino-ESP32's `BLEDevice`
library; `bleak` and `pyserial` on the Python side) and reuse the
already-tested `nizhal_scanner` detection engine wherever possible, but
"written carefully" is not the same claim as "verified working" — treat
this as a documented starting point for whoever has the hardware to
actually try it, not a finished, evaluated feature like the Android app
or the Python CLI scanner.

## What it's for

A phone can't watch your car while you're not in it. A small, always-on
board plugged into a vehicle's 12V-to-USB supply (or a Raspberry Pi
sitting at a fixed location) can keep sweeping for trackers continuously
and flag one that's been sitting there across multiple arrival/departure
cycles — the same follow-detection algorithm, just fed sightings from a
fixed point instead of a moving phone.

## Two pieces, same privacy rules as the rest of the project

- **`esp32/nizhal_sweeper.ino`** — passive-only BLE scan firmware with a
  car-friendly low-power duty cycle (short active-scan bursts, light
  sleep in between) and a physical button for an "arrival"/"departure"
  sweep. It does **not** use WiFi, does **not** run the detection
  algorithm, and does **not** talk to any network — it only emits
  newline-delimited JSON over the USB serial cable, to whatever
  companion software is plugged into the other end. No cloud, same as
  everywhere else in this project.
- **`raspberrypi/nizhal_sweeper.py`** — a companion script with two
  independent modes: `--mode direct` scans with the Pi's own Bluetooth
  radio (no ESP32 needed), and `--mode serial` reads the ESP32's JSON
  lines. Either way, sightings flow into the exact same
  `nizhal_scanner.engine.DetectionEngine` the main CLI uses — the ESP32
  firmware's own family guess is logged for cross-checking but never
  trusted; the raw advertisement bytes are always re-parsed through the
  real, tested parsers, so there's one source of truth for "is this a
  tracker" across the whole project, not a second, divergent
  implementation.

## Known gaps

- No GPS on a bare ESP32: a fixed latitude/longitude you provide is
  attached to every sighting, which is the right model for "this box
  lives in one place" but means it can't itself distinguish "the car
  moved" from "the box moved" — that's a job for a future version with
  a GPS module, not attempted here.
- No encryption at rest for the SQLite database this script writes to
  (same documented limitation as the Python CLI scanner — this is a
  prototyping/testing tool, not a hardened product like the Android
  app, which does encrypt its database).
- Running the Arduino sketch requires the `ESP32 BLE Arduino` library
  and an ESP32 board definition installed in the Arduino IDE (or
  PlatformIO) — not included here, since that's a one-time toolchain
  setup on whoever's machine actually has the board.
