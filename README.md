# Nizhal

**நிழல்** (Tamil for "shade/shadow") — something that quietly stays with
you for protection, not surveillance. Nizhal is an unwanted-tracker-alert
detector: it passively listens for Bluetooth location-tracking
accessories (AirTags, Samsung SmartTags, Google Find Hub Network
accessories, and similar), and tells you when one has been travelling
with you across places and time, instead of just sitting near you once.

It has three parts:

| Part | Where | Status |
|---|---|---|
| Android app (the real product) | `android/` | Builds and runs; see below |
| Python CLI scanner (prototyping/testing tool, cross-platform via [bleak](https://github.com/hbldh/bleak)) | `scanner/` | Complete, 49 passing tests |
| Stationary sweeper (ESP32/Raspberry Pi, optional hardware) | `sweeper/` | Firmware + companion script written; **untested on real hardware** — see `sweeper/README.md` |

If you only read one section, read **Safety first**, below.

---

## Safety first

Nizhal can tell you a tracker *might* be travelling with you. It cannot
tell you *who* put it there, and it is not a safety plan by itself.

- If you are in immediate danger, **call 112** before doing anything in
  this app.
- Before touching or disabling a tracker you find, consider documenting
  it (the app's Evidence screen) and contacting police or a support
  helpline. **Disabling or removing a tracker can alert whoever placed
  it that it has been found.**
- Nizhal never helps you find or identify a *person* — only Bluetooth
  accessories broadcasting publicly. It is defensive-only: there is no
  code path in this app that locates, tracks, or identifies anyone
  else's device for offensive use.
- The in-app Safety Guide has India-specific help resources, each with
  a source and a last-checked date, and flags which ones this project
  could *not* independently verify rather than presenting everything as
  equally reliable.

---

## What it actually does, honestly

**It will miss some trackers.** Only five families are recognized
(Apple Find My, Google Find Hub Network, Samsung SmartTag, a generic
cross-manufacturer IETF DULT-style signature, and an experimental
name-based heuristic for Tile). Anything else — or a device using a
rotation/obfuscation scheme not covered here — is invisible to it.

**It will sometimes be wrong.** The follow-detection algorithm is a
confidence score, not a fact. A long shared bus ride, a tracker
genuinely left in a shared car, or an unusual route can all produce a
false alarm; conversely a short errand won't yet have enough evidence
to alert at all. Every alert shows its "why" (places, timespan, sighting
count, signal trend) so you can judge it yourself, and sensitivity is
adjustable in Settings.

---

## How the follow-detection algorithm works

Source: `scanner/nizhal_scanner/detection.py` (Python) and
`android/detection-core/src/main/kotlin/org/nizhal/detection/Detection.kt`
(Kotlin) — the two are a line-for-line port of each other, developed in
Python first (fast iteration, no Android SDK needed) and then ported to
Kotlin with the same bugs already fixed (see `IdentityLinker` below).

1. **Parsing** (`ble-parsers` / `nizhal_scanner/ble/parsers/`): each raw
   advertisement is matched against known family signatures (company
   ID, service UUID, type bytes), documented in each parser file with
   its sources. Families whose byte semantics are disputed across
   sources are marked `experimental` and never alone drive a
   high-severity alert.
2. **Identity linking** (`IdentityLinker`): trackers rotate their
   broadcast identifier (Apple's keys, Google's EIDs) on a timer. The
   linker cross-links a new identifier to a recent prior one by time
   proximity and, where the family makes it meaningful, a partial
   address/key match — producing a stable `identityKey` with a
   `confirmed` or `heuristic` confidence label. It rate-limits and caps
   how many *new* identities it will mint per minute, so a flood of
   spoofed advertisements can't exhaust memory or spam alerts (see
   "Robustness" below).
3. **Sighting log**: every sighting (fingerprint→identity, family,
   timestamp, place, signal, motion state) is stored — encrypted on
   Android, see Privacy below — and auto-deleted after a configurable
   retention window (default 7 days) unless the tracker has been
   flagged as evidence.
4. **Scoring** (`assess()`): for each identity's sighting history,
   - sightings are **place-clustered** (a running-mean centroid merge)
     so GPS jitter at one spot doesn't look like several places;
   - clusters inside your marked home/work zones are discounted;
   - a **transit filter** (`annotate_transit_context`) flags sightings
     where many *other* distinct tracker identities were also heard in
     the same narrow time window — a proxy for "I'm on a crowded
     bus/train with lots of strangers' accessories nearby", so that
     doesn't light up as a suspect;
   - three **sensitivity presets** (conservative / balanced /
     sensitive) set the thresholds for how many distinct places, how
     much elapsed time, and how many sightings are needed before an
     alert fires, and at what count it escalates from `note` →
     `warning` → `urgent`. **A high-confidence alert is never silently
     suppressed** — only its notification repeat cadence is throttled.
   - special cases get their own path: **vehicle-attached** (most
     sightings tagged "vehicle" motion state), **left at home** (all
     clusters are the home zone), **stationary-only** (several distinct
     places, but never while you were recorded moving — lower
     confidence), and **shielded/intermittent** (a >2h gap between
     sightings is called out in the explanation).
5. Every result carries a plain-English **explanation list**, a
   **confidence** (0–1, explicitly framed as judgement, not certainty),
   and the counts behind it — the Alert Detail screen shows all of it.

Defaults were tuned against eight named synthetic scenarios
(`synthetic.py` / `Synthetic.kt`: walking-with-a-tracker, a shared bus
ride, an office day, a home day, a vehicle-attached tracker, a tracker
left at home, a shielded/intermittent tracker, and an idle day) until
each produced the semantically-correct alert level — the tuning history
is visible in the git log for `synthetic.py`.

---

## Privacy & security design

- **No network permission in the default build, anywhere.** Grep the
  manifest yourself: `android/app/src/main/AndroidManifest.xml` has no
  `INTERNET` permission. If a networked feature is ever added it must
  ship as a separate, clearly labelled build flavor — never silently
  added here.
- **Encrypted at rest.** The Room database is opened through
  [SQLCipher](https://github.com/sqlcipher/android-database-sqlcipher),
  keyed by a random passphrase that itself lives only inside
  `EncryptedSharedPreferences`, backed by a key in the Android Keystore
  (`DbPassphraseProvider.kt`). The key never leaves the Keystore; the
  passphrase never exists in plaintext outside that encrypted prefs
  file.
- **Excluded from backup.** `android:allowBackup="false"` plus
  `data_extraction_rules.xml` — nothing here rides along in a device
  backup or transfer.
- **Auto-deletion.** Sightings older than the retention window (default
  7 days, configurable) are purged automatically unless flagged as
  evidence (`TrackerRepository.purgeExpiredSightings`).
- **Debug mode is off by default** and auto-expires (`SettingsStore` /
  the rate-limiting in `BleParserConfig`) rather than silently staying
  on.
- **Minimal, justified permissions.** No `neverForLocation` flag on
  `BLUETOOTH_SCAN` — because this app deliberately correlates sightings
  with place, it *is* bound by location-permission rules, which is the
  honest tradeoff stated in the manifest's own comments.
- **Discreet mode**: a neutral name/icon (toggling between two
  `activity-alias` entries, never disabling the real activity itself —
  see `DiscreetModeManager.kt`) and lock-screen-safe notifications
  (`NotificationHelper.kt` sets a generic `setPublicVersion()` so a
  glance at a locked phone reveals nothing).
- **Optional app lock** via the device's own screen lock
  (`androidx.biometric` — Nizhal never reads or stores biometric data
  itself) and an optional password-protected, AES-256-GCM evidence
  export container (`EvidenceEncryption.kt`) for sharing outside the
  app.
- **"Clear everything now"** wipes the encrypted database file and all
  in-memory linking state (`TrackerRepository.wipeEverything`).
- **Hostile-input handling.** Every BLE advertisement is treated as
  untrusted: `ParserRegistry.parse()` wraps every parser call so a
  malformed advertisement can, at worst, fail to be recognized — never
  crash the scanner (`FuzzParserRegistryTest.kt` / Hypothesis tests feed
  it 25,000+ random/truncated/oversized adverts). The identity linker
  caps how many *new* identities it will mint per minute, so an
  advertisement flood can't be used to exhaust memory or spam alerts.
  Fuzzing the follow-detection scorer itself (not just the parsers)
  caught and fixed a real crash: see "What fuzzing actually found",
  below.

---

## What fuzzing actually found

This isn't a checkbox — fuzzing the Python/Kotlin follow-detection
scorer with degenerate sighting histories (NaN/Infinity coordinates, as
a corrupted GPS fix could plausibly produce) immediately reproduced a
real `ValueError: math domain error` crash inside `haversine_m()`
(`math.sin()`/`math.cos()` on a non-finite longitude). A single bad GPS
fix would have crashed the whole assessment pipeline. Fixed in both
`geo.py` and `Geo.kt` by treating a non-finite coordinate as
"arbitrarily far away" instead of computing through it. This is the
kind of bug that only shows up under fuzzing, not hand-written test
cases, which is why both the parsers and the scorer itself are fuzzed.

---

## Building it

### Python scanner (Windows, or any OS with Python 3.10+)

```
cd scanner
python -m venv .venv
.venv\Scripts\activate
pip install -e ".[dev]"
pytest                      # 53 tests
nizhal-scan --help
```

Useful subcommands (see `cli.py`): `nizhal-scan scan` (real BLE scan via
bleak, with follow-detection), `nizhal-scan record --out <file>` (save
raw advertisements to replay later), `nizhal-scan replay --input <file>`,
`nizhal-scan demo` (seed the synthetic scenarios through the real
detection engine with no hardware), plus `assess`, `register-owner`,
`register-known`, `zone-set`/`zone-list`, `purge`, and `wipe`.

### Android app (Windows + Android Studio, or command line)

Requirements: JDK 17, Android SDK platform 34 + build-tools 34.0.0
(Android Studio installs these for you; command-line setup is
`sdkmanager "platforms;android-34" "build-tools;34.0.0"`).

**Android Studio:** open the `android/` folder as a project, let Gradle
sync, run the `app` configuration.

**Command line:**
```
cd android
./gradlew :app:assembleDebug      # produces app/build/outputs/apk/debug/app-debug.apk
./gradlew :detection-core:test :ble-parsers:test
```

The app name/package are read from `product.config.json` at the repo
root by `app/build.gradle.kts` (Gradle) and `scanner/config.py`
(Python) — rename the whole product by editing that one file.

`detection-core` and `ble-parsers` are plain Kotlin/JVM modules with
zero Android dependency, specifically so the detection logic and BLE
parsers can be compiled and unit-tested with just a JDK, before an
Android SDK is even involved — which is how this project was actually
verified step-by-step in an environment that started with neither
Android Studio nor an Android SDK installed.

---

## Test coverage, as of this build

| Suite | Count | What it covers |
|---|---|---|
| Python (`pytest`) | 53 | parsers (incl. Hypothesis fuzzing), identity linking, detection scoring (incl. a Hypothesis fuzz test that found the bug above), storage, replay, bleak adapter, end-to-end engine, the evaluation harness itself |
| Kotlin `ble-parsers` | 20 | Apple/Google parsers, registry dispatch, a 25,000+-iteration hand-rolled fuzz test |
| Kotlin `detection-core` | 22 | identity linking (incl. the 3 bugs described below), detection scoring across the synthetic scenarios, a fuzz test (the one that found the haversine bug) |

Three real logic bugs were found by the Python end-to-end integration
test while building `IdentityLinker` and fixed before being ported to
Kotlin (so Kotlin never had to re-discover them): a window/threshold
collision that made re-linking impossible, an identity cap that bounded
the wrong pool, and exact-fingerprint reactivation being incorrectly
subject to heuristic distance/time limits.

---

## The evaluation harness that *is* runnable (`nizhal-scan evaluate`)

`scanner/nizhal_scanner/evaluation.py` (`nizhal-scan evaluate`) is the
part of the spec's evaluation plan that doesn't need real hardware: it
re-runs the detection engine incrementally over each synthetic scenario
to measure actual time-to-alert (how many hours of synthetic sightings
it took to reach `note`/`warning`/`urgent`), and runs a 2,000+-trial
random sweep over "nothing's-wrong" days (many random seeds of the
shared-bus-ride and office-day scenarios) to estimate a false-alarm
*floor*. A sample run at the `balanced` preset:

```
- following on foot: urgent (confidence 85%), time-to-urgent: 1.7h
- followed after leaving a bus: urgent (confidence 85%), time-to-urgent: 2.0h
- vehicle-attached tracker: urgent (confidence 85%), time-to-urgent: 2.0h
- intermittent / shielded tracker: urgent (confidence 85%), time-to-urgent: 20.0h
- stationary-only tracker: note (confidence 35%), never reaches warning
- unregistered tracker left at home: note (confidence 30%), never reaches warning

Silence-expected scenarios: shared bus ride and office day both stay at 'none'.
False-alarm sweep: 0.0% of 'nothing's wrong' trials reached 'warning' or above.
```

This is real output from real code, not a projection — but it is still
synthetic data describing the algorithm's own behavior against its own
test scenarios, not a measurement of real-world false-alarm rate. See
the module's own docstring and the limitations below for exactly what
it does and doesn't prove.

## Known limitations (read this before trusting an evaluation claim)

This was built and verified in an environment with **no physical
Android device, no real tracker hardware, and no Google Play Services**
available to test against. That changes what "tested" can honestly mean
here:

- **No real-hardware field testing.** The product spec calls for
  controlled field tests across scenarios (pocket/backpack/bike/
  car/walk/bus/metro/office/home) with owned trackers, measuring
  detection rate, time-to-alert, and false-alarm rate. **This was not
  done** — there was no tracker hardware or phone available. Everything
  claimed above about detection behavior is validated against the
  synthetic scenario generator and unit/fuzz tests only, not real BLE
  radios, real GPS, or real battery/OS behavior.
- **No comparison testing** against the phone's own built-in alerts,
  AirGuard, or Apple Tracker Detect — same reason.
- **No usability/safety review** with real people, including a
  domestic-safety expert, as the spec asks for.
- **No battery/memory/storage measurement** on a real device.
- **"Play sound" is unverified.** The Google Find Hub Network path
  (`ManualSweepController.playSound`) writes to a publicly documented
  GATT characteristic, but has never been tried against a real
  accessory, and the non-owner authorization rules for that
  characteristic are not fully public either. For every other family,
  the app deliberately does **not** attempt a reverse-engineered,
  undocumented write — it tells the user to use that manufacturer's own
  official detector app instead.
- **Localization**: see `android/app/src/main/res/values-ta/strings.xml`
  for the Tamil translation; Hindi was an explicit stretch goal and was
  not attempted.
- **Stationary sweeper (ESP32/Raspberry Pi)**: firmware and a companion
  script exist (`sweeper/`), reusing the same tested detection engine,
  but neither has been run against real ESP32 or Raspberry Pi hardware
  — see `sweeper/README.md` for exactly what is and isn't verified
  there.
- The **reverse-engineering tool** stretch goal was not built in this
  pass.
- **Robustness against OS background restrictions** across different
  phone brands (the spec asks for 3+) and a real device reboot were not
  tested, for the same hardware-availability reason; `BootRestartReceiver`
  and `START_STICKY` are implemented but unverified on real hardware.

None of this is hidden in the UI either: the onboarding flow and
Settings both state the false-positive/false-negative tradeoff
in plain language, consistent with the product's honesty requirement.

---

## References studied (not copied)

This project studied, but does not copy code from: the
[AirGuard](https://github.com/seemoo-lab/AirGuard) app (TU Darmstadt
SEEMOO), the IETF [Detecting Unwanted Location Trackers
drafts](https://datatracker.ietf.org/doc/draft-ledvina-apple-google-unwanted-trackers/)
(cited throughout as work-in-progress), Apple's and Google's own
unwanted-tracking-alert documentation and Apple's Tracker Detect app,
Android's BLE scanning documentation, [bleak](https://github.com/hbldh/bleak),
survivor-support guidance (NNEDV Safety Net, Coalition Against
Stalkerware), and Open Find My research. Every parser and the detection
algorithm were written as original code against publicly documented
protocol details, with sources cited in each file's doc comment, and
families whose details could not be independently confirmed are marked
`experimental`.
