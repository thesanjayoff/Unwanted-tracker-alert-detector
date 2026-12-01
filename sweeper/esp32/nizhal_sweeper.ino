/*
 * Nizhal stationary sweeper -- ESP32 firmware (OPTIONAL hardware stretch
 * goal; not core to the Android app).
 *
 * IMPORTANT, read before flashing: this was written against the
 * publicly documented Arduino-ESP32 BLE API (BLEDevice/BLEScan from the
 * `ESP32 BLE Arduino` library bundled with the Arduino-ESP32 core) but
 * has NOT been tested on real ESP32 hardware in this build -- there was
 * none available. Treat it as a well-reasoned starting point, not a
 * verified artifact. See sweeper/README.md for the honesty note that
 * applies to this whole directory.
 *
 * What it does:
 *   - Passively scans BLE advertisements continuously (no connections,
 *     no active probing of any accessory -- same "passive only" rule as
 *     the main app).
 *   - Recognizes the same family signatures as the Android/Python
 *     parsers (Apple Find My, Google Find Hub Network, Samsung
 *     SmartTag, generic DULT service UUID) by the same publicly
 *     documented header bytes -- see ble-parsers/.../*.kt for the
 *     sourced documentation of each signature; this firmware does not
 *     re-derive or re-justify them, it just repeats the same bytes.
 *   - Emits one line of newline-delimited JSON per matched sighting over
 *     USB Serial, for a companion script (sweeper/raspberrypi/ or any
 *     host) to ingest into the real Python detection engine -- this
 *     device does NOT run the detection algorithm itself, and does NOT
 *     use WiFi or any network: everything leaves this board only over
 *     the physical USB cable, to local companion software, matching the
 *     product's "no cloud services" rule.
 *   - A "car-friendly low-power mode": alternates short active-scan
 *     windows with light-sleep windows, so it can run from a vehicle's
 *     always-on 12V-to-USB supply without materially draining anything.
 *   - A physical button (GPIO0, "BOOT" on most dev boards) triggers an
 *     immediate longer, higher-duty-cycle sweep and tags the next
 *     batch of sightings as an "arrival" or "departure" event
 *     (alternating each press) -- the product spec's "arrival/departure
 *     sweep" for a parked car, pressed by the user as they get in/out.
 */

#include <Arduino.h>
#include <BLEDevice.h>
#include <BLEScan.h>
#include <BLEAdvertisedDevice.h>
#include <esp_sleep.h>

// ---- Tunables -----------------------------------------------------------
static const uint32_t SCAN_WINDOW_MS = 4000;     // active-scan burst length
static const uint32_t SLEEP_WINDOW_MS = 6000;    // light-sleep length between bursts
static const uint32_t BUTTON_PIN = 0;             // BOOT button on most dev boards
static const uint32_t SWEEP_BURST_MS = 15000;     // longer window after an arrival/departure press

// Apple: company ID 0x004C, Offline Finding type byte 0x12
static const uint8_t APPLE_COMPANY_ID[2] = {0x4C, 0x00};
static const uint8_t APPLE_OFFLINE_FINDING_TYPE = 0x12;
// Samsung: company ID 0x0075 (SmartTag's manufacturer-data prefix)
static const u8_t SAMSUNG_COMPANY_ID[2] = {0x75, 0x00};

bool nextEventIsArrival = true;
volatile bool buttonPressed = false;

void IRAM_ATTR onButtonPress() {
  buttonPressed = true;
}

String bytesToHex(const uint8_t* data, size_t len) {
  String out;
  out.reserve(len * 2);
  for (size_t i = 0; i < len; i++) {
    char buf[3];
    snprintf(buf, sizeof(buf), "%02x", data[i]);
    out += buf;
  }
  return out;
}

String jsonEscape(const String& in) {
  String out;
  for (size_t i = 0; i < in.length(); i++) {
    char c = in[i];
    if (c == '"' || c == '\\') out += '\\';
    out += c;
  }
  return out;
}

/** Classifies one advertisement the same way the Kotlin/Python parsers
 * do -- returns "" if it doesn't match a known family. */
String classifyFamily(BLEAdvertisedDevice& device) {
  if (device.haveManufacturerData()) {
    std::string raw = device.getManufacturerData();
    if (raw.size() >= 3) {
      const uint8_t* bytes = reinterpret_cast<const uint8_t*>(raw.data());
      if (bytes[0] == APPLE_COMPANY_ID[0] && bytes[1] == APPLE_COMPANY_ID[1] &&
          bytes[2] == APPLE_OFFLINE_FINDING_TYPE) {
        return "apple_findmy";
      }
      if (bytes[0] == SAMSUNG_COMPANY_ID[0] && bytes[1] == SAMSUNG_COMPANY_ID[1]) {
        return "samsung_smarttag";
      }
    }
  }
  if (device.haveServiceUUID()) {
    BLEUUID uuid = device.getServiceUUID();
    std::string uuidStr = uuid.toString();
    if (uuidStr.find("0000feaa") != std::string::npos) return "google_findhub";
    if (uuidStr.find("0000fcb2") != std::string::npos) return "dult_generic";
  }
  return "";
}

class SweeperCallbacks : public BLEAdvertisedDeviceCallbacks {
 public:
  explicit SweeperCallbacks(const String& eventTag) : eventTag_(eventTag) {}

  void onResult(BLEAdvertisedDevice device) override {
    String family = classifyFamily(device);
    if (family.length() == 0) return;

    String manufacturerHex;
    if (device.haveManufacturerData()) {
      std::string raw = device.getManufacturerData();
      manufacturerHex = bytesToHex(reinterpret_cast<const uint8_t*>(raw.data()), raw.size());
    }

    // One line of newline-delimited JSON: the companion script treats
    // this exactly like a raw advertisement record, same shape as
    // scanner/nizhal_scanner/replay.py's JSONL format, minus fields this
    // board has no way to know (no GPS on a bare ESP32 -- the companion
    // script attaches the vehicle's fixed/last-known location instead).
    Serial.print("{\"family\":\"");
    Serial.print(family);
    Serial.print("\",\"address\":\"");
    Serial.print(device.getAddress().toString().c_str());
    Serial.print("\",\"rssi\":");
    Serial.print(device.getRSSI());
    Serial.print(",\"manufacturer_hex\":\"");
    Serial.print(manufacturerHex);
    Serial.print("\",\"event\":\"");
    Serial.print(jsonEscape(eventTag_));
    Serial.print("\",\"millis\":");
    Serial.print(millis());
    Serial.println("}");
  }

 private:
  String eventTag_;
};

void runScanWindow(uint32_t durationMs, const String& eventTag) {
  BLEScan* scan = BLEDevice::getScan();
  SweeperCallbacks callbacks(eventTag);
  scan->setAdvertisedDeviceCallbacks(&callbacks);
  scan->setActiveScan(false);  // passive only -- never solicit scan responses
  scan->start(durationMs / 1000, false);
  scan->stop();
  scan->clearResults();
}

void setup() {
  Serial.begin(115200);
  delay(500);
  Serial.println("{\"status\":\"nizhal_sweeper_boot\"}");

  BLEDevice::init("");
  pinMode(BUTTON_PIN, INPUT_PULLUP);
  attachInterrupt(digitalPinToInterrupt(BUTTON_PIN), onButtonPress, FALLING);
}

void loop() {
  if (buttonPressed) {
    buttonPressed = false;
    String tag = nextEventIsArrival ? "arrival" : "departure";
    nextEventIsArrival = !nextEventIsArrival;
    Serial.print("{\"status\":\"sweep_triggered\",\"event\":\"");
    Serial.print(tag);
    Serial.println("\"}");
    runScanWindow(SWEEP_BURST_MS, tag);
    return;
  }

  runScanWindow(SCAN_WINDOW_MS, "routine");

  // Car-friendly low-power mode: light sleep between bursts. Light sleep
  // (not deep sleep) keeps the button interrupt and Serial state alive,
  // at the cost of higher idle draw than deep sleep -- a reasonable
  // tradeoff for a device plugged into a vehicle's always-on supply
  // rather than running off a small battery. Swap to
  // esp_deep_sleep_start() with an RTC-GPIO wake source if battery life
  // matters more than instant button responsiveness for your setup.
  esp_sleep_enable_timer_wakeup((uint64_t)SLEEP_WINDOW_MS * 1000ULL);
  esp_light_sleep_start();
}
