/*
  =====================================================================
  QuakeBand - wearable beacon firmware (breadboard prototype)
  =====================================================================
  Board     : Seeed XIAO nRF52840
  Core      : "Seeed nRF52 Boards" by Seeed Studio (NOT the mbed-enabled one)
  Libraries : Adafruit GFX Library
              Adafruit SSD1306
              RTClib (by Adafruit)
              SparkFun MAX3010x Pulse and Proximity Sensor Library
              (Wire and Bluefruit come with the board core)

  Wiring (matches the breadboard guide)
    D0  -> 1k resistor -> 2N2222 base (vibration motor driver)
    D1  -> ADXL345 INT1 (wired but not used by this sketch)
    D2  -> MAX30102 INT (sensor data is polled over I2C)
    D3  -> push button to GND (internal pull-up)
    D4  -> SDA bus   D5 -> SCL bus
    I2C addresses: OLED 0x3C / ADXL345 0x53 (or 0x1D if its SDO pin is high) / MAX30102 0x57 / DS3231 0x68

  What it does
    STANDBY  : OLED shows time and heart rate. Button short press = next page.
    AUTO     : Fall (free-fall + impact + no motion) or hard impact + no motion
               Quake shaking followed by a long period of no motion
               -> PRE-ALERT for 10 s (strong vibration + countdown)
               -> press the button to cancel or the SOS beacon starts
    MANUAL   : Hold the button 2 s in standby -> SOS beacon starts at once
    ALERT    : BLE beacon advertises with status + heart rate + battery
               Hold the button 3 s to stop the beacon

  BLE advertisement layout (manufacturer data)
    company id FF FF (test id) | 'Q' 'B' | version | reason | HR | battery | seq | 8-byte chip ID (little endian)
    reason : 0 standby / 1 manual / 2 fall / 3 quake
    battery: 0-100 percent or 255 when unknown
    The advertised device name is QB- followed by all 16 hex digits of the chip ID.

  Serial monitor commands (115200 baud)
    T2026-11-12 21:30:00   set the DS3231 clock
    f = fake fall pre-alert    q = fake quake pre-alert
    v = test vibration in standby
    s = manual SOS             x = cancel or stop
  =====================================================================
*/

#include <Adafruit_TinyUSB.h>   // needed for Serial on the Seeed nRF52 Boards core
#include <Wire.h>
#include <stdarg.h>
#include <bluefruit.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <RTClib.h>
#include "MAX30105.h"
#include "spo2_algorithm.h"

// ---------------------------------------------------------------------
// User settings
// ---------------------------------------------------------------------
#define BLE_ADVERTISE_IN_STANDBY  0   // 1 = also advertise while idle (handy for testing)
#define ENABLE_QUAKE_WATCH        1   // 1 = shake then stillness detector
#define QB_DEMO_TIMING            1   // 1 = short timers for classroom demos (QB_ prefix avoids a name clash)
#define SERIAL_DEBUG              1   // 1 = print a status line every second

// ---------------------------------------------------------------------
// Pins and addresses
// ---------------------------------------------------------------------
const uint8_t QB_PIN_MOTOR  = D0;
const uint8_t QB_PIN_BUTTON = D3;

const uint8_t OLED_ADDR  = 0x3C;
// ADXL345: 0x53 when SDO is tied to GND, 0x1D when SDO is high or floating.
// adxlInit() tries both and keeps the one that answers.
uint8_t adxlAddr = 0x53;

const int16_t SCREEN_W = 128;
const int16_t SCREEN_H = 64;

// ---------------------------------------------------------------------
// Timing and thresholds (tune these on real hardware)
// ---------------------------------------------------------------------
const uint32_t PREALERT_MS         = 10000;
const uint32_t SOS_HOLD_MS         = 2000;
const uint32_t STOP_HOLD_MS        = 3000;
const uint32_t DEBOUNCE_MS         = 30;
const uint32_t SCREEN_TIMEOUT_MS   = 30000;
const uint32_t BLE_REFRESH_MS      = 2000;
const uint32_t BATTERY_PERIOD_MS   = 30000;
const uint32_t DRAW_PERIOD_MS      = 200;

// Fall detection (values in g)
const float    FREEFALL_G            = 0.50f;
const uint8_t  FREEFALL_MIN_SAMPLES  = 6;      // 60 ms at 100 Hz
const float    IMPACT_G              = 2.5f;
const float    HARD_IMPACT_G         = 4.0f;
const uint32_t IMPACT_WINDOW_MS      = 700;
const uint32_t SETTLE_MS             = 1500;
const uint32_t STILL_CONFIRM_MS      = 4000;
const float    STILL_DEV_G           = 0.20f;

// Quake detection
const float    QUAKE_SHAKE_DEV_G     = 0.35f;
const float    QUAKE_SHAKE_NEEDED    = 300.0f; // about 3 s of strong shaking
const float    QUAKE_MOVE_DEV_G      = 0.12f;
const uint32_t QUAKE_ARM_TIMEOUT_MS  = 600000UL;
#if defined(QB_DEMO_TIMING) && (QB_DEMO_TIMING + 0) == 1
const uint32_t QUAKE_STILL_MS        = 15000;
#else
const uint32_t QUAKE_STILL_MS        = 60000;
#endif

// Pulse sensor
const uint32_t FINGER_IR_MIN = 30000;   // below this nothing is touching the sensor

// Battery (XIAO nRF52840 has a divider on the BAT pin)
#ifndef VBAT_ENABLE
#define VBAT_ENABLE 14
#endif
#ifndef VBAT_DIVIDER
#define VBAT_DIVIDER 2.961f             // (1M + 510k) / 510k - calibrate with a multimeter
#endif

// ---------------------------------------------------------------------
// Types
// ---------------------------------------------------------------------
enum DeviceState : uint8_t { ST_STANDBY = 0, ST_PREALERT = 1, ST_ALERT = 2 };
enum AlertReason : uint8_t { RS_NONE = 0, RS_MANUAL = 1, RS_FALL = 2, RS_QUAKE = 3 };
enum FallPhase   : uint8_t { FP_IDLE = 0, FP_WAIT_IMPACT, FP_SETTLE, FP_STILL };

// ---------------------------------------------------------------------
// Vibration patterns (ON OFF ON OFF ... in milliseconds)
// ---------------------------------------------------------------------
const uint16_t PAT_CLICK[]    = { 60 };
const uint16_t PAT_CONFIRM[]  = { 150, 100, 150 };
const uint16_t PAT_PREALERT[] = { 400, 200, 400, 200, 400, 1000 };
#define PAT_LEN(a) ((uint8_t)(sizeof(a) / sizeof((a)[0])))

// ---------------------------------------------------------------------
// Globals
// ---------------------------------------------------------------------
Adafruit_SSD1306 display(SCREEN_W, SCREEN_H, &Wire, -1, 400000UL, 400000UL);
RTC_DS3231       rtc;
MAX30105         particleSensor;

bool oledOk = false;
bool rtcOk  = false;
bool adxlOk = false;
bool maxOk  = false;
bool bleOk  = false;

// device state
DeviceState state = ST_STANDBY;
uint8_t     reason = RS_NONE;
uint32_t    prealertStart = 0;
uint32_t    alertStartUnix = 0;

// accelerometer
float       lastMag = 1.0f;
FallPhase   fallPhase = FP_IDLE;
uint8_t     lowCount = 0;
uint32_t    phaseStart = 0;
float       shakeLevel = 0;
bool        quakeArmed = false;
uint32_t    quakeArmedAt = 0;
uint32_t    lastActiveMs = 0;

// pulse
uint32_t    lastIR = 0;
uint8_t     hr = 0;
uint8_t     spo2 = 0;
uint32_t    irWindow[BUFFER_SIZE], redWindow[BUFFER_SIZE];
size_t      pulseSamples = 0;
uint32_t    lastSampleMs = 0;

// vibration engine
const uint16_t* vibSteps = nullptr;
uint8_t     vibLen = 0;
uint8_t     vibIdx = 0;
bool        vibLoop = false;
uint32_t    vibNext = 0;

// display
bool        displayAwake = true;
uint8_t     page = 0;
const uint8_t PAGE_COUNT = 2;
uint32_t    lastInteraction = 0;
uint32_t    lastDraw = 0;

// BLE
uint64_t    deviceId = 0;
char        bleName[20];
bool        bleAdvOn = false;
uint8_t     bleSeq = 0;
uint32_t    lastBlePublish = 0;
uint8_t     lastPubReason = 0xFF;

// battery
uint8_t     batteryPct = 255;
uint32_t    lastBatteryRead = 0;

// serial input
char        cmdBuf[40];
uint8_t     cmdLen = 0;

const char* DOW[] = { "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat" };
const char* MON[] = { "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec" };

// ---------------------------------------------------------------------
// Small helpers
// ---------------------------------------------------------------------
void dbg(const char* fmt, ...) {
#if SERIAL_DEBUG
  char buf[96];
  va_list ap;
  va_start(ap, fmt);
  vsnprintf(buf, sizeof(buf), fmt, ap);
  va_end(ap);
  Serial.println(buf);
#endif
}

const char* reasonText(uint8_t r) {
  switch (r) {
    case RS_MANUAL: return "MANUAL SOS";
    case RS_FALL:   return "FALL DETECTED";
    case RS_QUAKE:  return "QUAKE + NO MOTION";
    default:        return "STANDBY";
  }
}

bool i2cPresent(uint8_t addr) {
  Wire.beginTransmission(addr);
  return Wire.endTransmission() == 0;
}

// ---------------------------------------------------------------------
// Vibration motor (non-blocking)
// ---------------------------------------------------------------------
void vibStop() {
  vibLen = 0;
  digitalWrite(QB_PIN_MOTOR, LOW);
}

void vibStart(const uint16_t* steps, uint8_t len, bool loopIt) {
  vibSteps = steps;
  vibLen = len;
  vibIdx = 0;
  vibLoop = loopIt;
  digitalWrite(QB_PIN_MOTOR, HIGH);
  vibNext = millis() + steps[0];
}

void vibUpdate(uint32_t now) {
  if (vibLen == 0) return;
  if ((int32_t)(now - vibNext) < 0) return;
  vibIdx++;
  if (vibIdx >= vibLen) {
    if (vibLoop) {
      vibIdx = 0;
    } else {
      vibStop();
      return;
    }
  }
  digitalWrite(QB_PIN_MOTOR, (vibIdx % 2 == 0) ? HIGH : LOW);
  vibNext = now + vibSteps[vibIdx];
}

// ---------------------------------------------------------------------
// Battery
// ---------------------------------------------------------------------
uint8_t readBatteryPercent() {
#if defined(PIN_VBAT)
  pinMode(VBAT_ENABLE, OUTPUT);
  digitalWrite(VBAT_ENABLE, LOW);        // connect the divider
  delay(5);
  analogReference(AR_INTERNAL_3_0);
  analogReadResolution(12);
  uint32_t raw = analogRead(PIN_VBAT);
  digitalWrite(VBAT_ENABLE, HIGH);       // disconnect it again to save power
  float mv = raw * (3000.0f / 4095.0f) * VBAT_DIVIDER;
  if (mv < 2500.0f) return 255;          // no battery connected
  float pct = (mv - 3300.0f) * 100.0f / (4150.0f - 3300.0f);
  if (pct < 0) pct = 0;
  if (pct > 100) pct = 100;
  return (uint8_t)pct;
#else
  return 255;
#endif
}

// ---------------------------------------------------------------------
// ADXL345 (direct register access)
// ---------------------------------------------------------------------
void adxlWrite(uint8_t reg, uint8_t val) {
  Wire.beginTransmission(adxlAddr);
  Wire.write(reg);
  Wire.write(val);
  Wire.endTransmission();
}

uint8_t adxlRead8(uint8_t reg) {
  Wire.beginTransmission(adxlAddr);
  Wire.write(reg);
  Wire.endTransmission(false);
  Wire.requestFrom(adxlAddr, (uint8_t)1);
  return Wire.available() ? Wire.read() : 0;
}

bool adxlInit() {
  const uint8_t candidates[] = { 0x53, 0x1D };
  bool found = false;
  for (uint8_t i = 0; i < 2 && !found; i++) {
    adxlAddr = candidates[i];
    if (!i2cPresent(adxlAddr)) {
      Serial.print("ADXL345: no response at 0x"); Serial.println(adxlAddr, HEX);
      continue;
    }
    uint8_t id = adxlRead8(0x00);
    if (id == 0xE5) {
      found = true;
      Serial.print("ADXL345: found at 0x"); Serial.println(adxlAddr, HEX);
    } else {
      Serial.print("ADXL345: 0x"); Serial.print(adxlAddr, HEX);
      Serial.print(" answered but device ID is 0x"); Serial.print(id, HEX);
      Serial.println(" (expected 0xE5). Check CS is tied to 3.3V for I2C mode.");
    }
  }
  if (!found) {
    Serial.println("ADXL345: not found. Check VCC 3.3V, GND, SDA->D4, SCL->D5, CS->3.3V.");
    return false;
  }
  adxlWrite(0x2D, 0x00);   // standby while configuring
  adxlWrite(0x31, 0x0B);   // full resolution and +-16 g
  adxlWrite(0x2C, 0x0A);   // 100 Hz output rate
  adxlWrite(0x38, 0x9F);   // FIFO stream mode with 31 sample watermark
  adxlWrite(0x2E, 0x00);   // no interrupts
  adxlWrite(0x2D, 0x08);   // measurement on
  return true;
}

// ---------------------------------------------------------------------
// Alert state machine
// ---------------------------------------------------------------------
void wakeDisplay();

void startPrealert(uint8_t r) {
  if (state != ST_STANDBY) return;
  state = ST_PREALERT;
  reason = r;
  prealertStart = millis();
  vibStart(PAT_PREALERT, PAT_LEN(PAT_PREALERT), true);
  wakeDisplay();
  dbg("PRE-ALERT: %s", reasonText(r));
}

void cancelPrealert() {
  state = ST_STANDBY;
  reason = RS_NONE;
  fallPhase = FP_IDLE;
  lowCount = 0;
  quakeArmed = false;
  shakeLevel = 0;
  vibStart(PAT_CLICK, PAT_LEN(PAT_CLICK), false);
  dbg("Pre-alert cancelled");
}

void startAlert(uint8_t r) {
  state = ST_ALERT;
  reason = r;
  alertStartUnix = rtcOk ? rtc.now().unixtime() : 0;
  vibStop();
  digitalWrite(QB_PIN_MOTOR, HIGH);
  wakeDisplay();
  dbg("ALERT ACTIVE: %s", reasonText(r));
}

void stopAlert() {
  state = ST_STANDBY;
  reason = RS_NONE;
  fallPhase = FP_IDLE;
  lowCount = 0;
  quakeArmed = false;
  shakeLevel = 0;
  vibStop();
  dbg("Alert stopped");
}

// ---------------------------------------------------------------------
// Motion processing (called once per accelerometer sample)
// ---------------------------------------------------------------------
void processSample(float mag) {
  lastMag = mag;
  if (state != ST_STANDBY) {
    fallPhase = FP_IDLE;
    return;
  }

  uint32_t now = millis();
  float dev = fabsf(mag - 1.0f);

  // ----- fall detection -----
  switch (fallPhase) {
    case FP_IDLE:
      if (mag > HARD_IMPACT_G) {
        lowCount = 0;
        fallPhase = FP_SETTLE;
        phaseStart = now;
      } else if (mag < FREEFALL_G) {
        if (++lowCount >= FREEFALL_MIN_SAMPLES) {
          fallPhase = FP_WAIT_IMPACT;
          phaseStart = now;
        }
      } else {
        lowCount = 0;
      }
      break;

    case FP_WAIT_IMPACT:
      if (mag > IMPACT_G) {
        fallPhase = FP_SETTLE;
        phaseStart = now;
      } else if (now - phaseStart > IMPACT_WINDOW_MS) {
        fallPhase = FP_IDLE;
        lowCount = 0;
      }
      break;

    case FP_SETTLE:
      if (now - phaseStart >= SETTLE_MS) {
        fallPhase = FP_STILL;
        phaseStart = now;
      }
      break;

    case FP_STILL:
      if (dev > STILL_DEV_G) {
        fallPhase = FP_IDLE;          // the wearer moved - no alert
        lowCount = 0;
      } else if (now - phaseStart >= STILL_CONFIRM_MS) {
        fallPhase = FP_IDLE;
        lowCount = 0;
        startPrealert(RS_FALL);
        return;
      }
      break;
  }

#if ENABLE_QUAKE_WATCH
  // ----- quake shaking followed by stillness -----
  if (dev > QUAKE_SHAKE_DEV_G) shakeLevel += 1.0f;
  else                         shakeLevel -= 0.5f;
  if (shakeLevel < 0) shakeLevel = 0;

  if (shakeLevel > QUAKE_SHAKE_NEEDED) {
    shakeLevel = 0;
    quakeArmed = true;
    quakeArmedAt = now;
    lastActiveMs = now;
    dbg("Strong shaking detected - watching for motion");
  }

  if (quakeArmed) {
    if (dev > QUAKE_MOVE_DEV_G) lastActiveMs = now;
    if (now - lastActiveMs >= QUAKE_STILL_MS) {
      quakeArmed = false;
      startPrealert(RS_QUAKE);
      return;
    }
    if (now - quakeArmedAt >= QUAKE_ARM_TIMEOUT_MS) quakeArmed = false;
  }
#endif
}

void pollAccel() {
  if (!adxlOk) return;
  uint8_t n = adxlRead8(0x39) & 0x3F;      // samples waiting in the FIFO
  if (n > 32) n = 32;
  while (n--) {
    Wire.beginTransmission(adxlAddr);
    Wire.write(0x32);
    Wire.endTransmission(false);
    if (Wire.requestFrom(adxlAddr, (uint8_t)6) != 6) return;
    uint8_t b[6];
    for (uint8_t i = 0; i < 6; i++) b[i] = Wire.read();
    int16_t x = (int16_t)((b[1] << 8) | b[0]);
    int16_t y = (int16_t)((b[3] << 8) | b[2]);
    int16_t z = (int16_t)((b[5] << 8) | b[4]);
    float gx = x * 0.0039f;
    float gy = y * 0.0039f;
    float gz = z * 0.0039f;
    processSample(sqrtf(gx * gx + gy * gy + gz * gz));
  }
}

// ---------------------------------------------------------------------
// MAX30102 heart rate
// ---------------------------------------------------------------------
void initPulseSensor() {
  const uint8_t address = 0x57;
  Wire.setClock(100000);
  maxOk = false;
  hr = spo2 = 0;
  lastIR = pulseSamples = 0;
  if (!i2cPresent(address)) {
    Serial.println("MAX30102: no response at 0x57");
  } else if (!particleSensor.begin(Wire, I2C_SPEED_STANDARD, address)) {
    Serial.print("MAX30102: 0x57 responded; expected part ID 0x15, read 0x");
    Serial.println(particleSensor.readPartID(), HEX);
  } else {
    particleSensor.setup(0x3F, 4, 2, 100, 411, 4096);
    maxOk = true;
    Serial.println("MAX30102: detected and sampling");
  }
  Wire.setClock(400000);
}

void pollPulse(uint32_t now) {
  if (!maxOk) return;
  // Four seconds of red/IR samples at the algorithm's 25 Hz input rate.
  // Drop incomplete windows after a gap, a FIFO overrun, or loss of contact.
  uint16_t received = particleSensor.check();
  if (now - lastSampleMs > 250 || received >= STORAGE_SIZE) {
    hr = spo2 = 0;
    pulseSamples = 0;
    lastIR = 0;
  }
  while (particleSensor.available()) {
    lastIR = particleSensor.getFIFOIR();
    uint32_t red = particleSensor.getFIFORed();
    particleSensor.nextSample();
    lastSampleMs = now;
    if (lastIR < FINGER_IR_MIN) {
      hr = spo2 = 0;
      pulseSamples = 0;
      continue;
    }
    irWindow[pulseSamples] = lastIR;
    redWindow[pulseSamples++] = red;
    if (pulseSamples == BUFFER_SIZE) {
      int32_t bpm, oxygen;
      int8_t validBpm, validOxygen;
      maxim_heart_rate_and_oxygen_saturation(irWindow, BUFFER_SIZE, redWindow,
          &oxygen, &validOxygen, &bpm, &validBpm);
      hr = validBpm && bpm > 0 && bpm < 255 ? bpm : 0;
      spo2 = validOxygen && oxygen > 0 && oxygen <= 100 ? oxygen : 0;
      const size_t retained = BUFFER_SIZE - FreqS;
      memmove(irWindow, irWindow + FreqS, retained * sizeof(uint32_t));
      memmove(redWindow, redWindow + FreqS, retained * sizeof(uint32_t));
      pulseSamples = retained;
    }
  }
}

// ---------------------------------------------------------------------
// BLE beacon
// ---------------------------------------------------------------------
void bleInit() {
  Bluefruit.autoConnLed(false);
  if (!Bluefruit.begin()) {
    dbg("BLE initialization failed");
    return;
  }
  Bluefruit.setTxPower(4);
  // The full permanent watch ID is also available in the scan response.
  Bluefruit.setName(bleName);
  Bluefruit.ScanResponse.addName();
  Bluefruit.Advertising.restartOnDisconnect(true);
  Bluefruit.Advertising.setInterval(160, 160);   // 100 ms
  Bluefruit.Advertising.setFastTimeout(30);
  bleOk = true;
}

uint8_t publishedReason() {
  return (state == ST_ALERT) ? reason : (uint8_t)RS_NONE;
}

void blePublish() {
  if (!bleOk) return;
  uint8_t md[17] = {
    0xFF, 0xFF,                       // company id (0xFFFF = test use)
    'Q', 'B',                         // magic
    0x02,                             // protocol version
    publishedReason(),
    hr,
    batteryPct,
    bleSeq++,
    0  // eight ID bytes filled below
  };
  for (unsigned i = 0; i < 8; ++i) md[9 + i] = (uint8_t)(deviceId >> (8 * i));
  bool wasRunning = Bluefruit.Advertising.isRunning();
  if (wasRunning) Bluefruit.Advertising.stop();
  Bluefruit.Advertising.clearData();
  // Keep the identity in the primary packet even during passive scans.
  bool built = Bluefruit.Advertising.addFlags(BLE_GAP_ADV_FLAGS_LE_ONLY_GENERAL_DISC_MODE)
            && Bluefruit.Advertising.addTxPower()
            && Bluefruit.Advertising.addManufacturerData(md, sizeof(md));
  bleAdvOn = built && Bluefruit.Advertising.start(0);
  if (!bleAdvOn) dbg("BLE advertising failed for %s (packet built: %d)", bleName, built);
  else if (!wasRunning) dbg("BLE advertising started: %s", bleName);
  lastBlePublish = millis();
  lastPubReason = publishedReason();
}

void updateBle(uint32_t now) {
  if (!bleOk) return;
  bool shouldAdvertise = (state == ST_ALERT) || (BLE_ADVERTISE_IN_STANDBY != 0);
  if (shouldAdvertise) {
    if (publishedReason() != lastPubReason || (now - lastBlePublish) >= BLE_REFRESH_MS) {
      blePublish();
    }
  } else if (bleAdvOn) {
    Bluefruit.Advertising.stop();
    bleAdvOn = false;
    lastPubReason = 0xFF;
    dbg("BLE advertising stopped");
  }
}

// ---------------------------------------------------------------------
// Display
// ---------------------------------------------------------------------
void displayPower(bool on) {
  if (!oledOk) return;
  display.ssd1306_command(on ? SSD1306_DISPLAYON : SSD1306_DISPLAYOFF);
  displayAwake = on;
  if (on) lastInteraction = millis();
}

void wakeDisplay() {
  displayPower(true);
}

void printCentered(const char* s, int16_t y) {
  int16_t x1, y1;
  uint16_t w, h;
  display.getTextBounds(s, 0, y, &x1, &y1, &w, &h);
  display.setCursor((SCREEN_W - (int16_t)w) / 2, y);
  display.print(s);
}

void printRight(const char* s, int16_t y) {
  int16_t x1, y1;
  uint16_t w, h;
  display.getTextBounds(s, 0, y, &x1, &y1, &w, &h);
  display.setCursor(SCREEN_W - (int16_t)w, y);
  display.print(s);
}

void drawStandby(const DateTime& t) {
  char b[28];

  display.setTextSize(1);
  display.setCursor(0, 0);
  display.print("QuakeBand");
  if (batteryPct == 255) snprintf(b, sizeof(b), "BAT --");
  else                   snprintf(b, sizeof(b), "BAT %u%%", batteryPct);
  printRight(b, 0);

  if (rtcOk) {
    display.setTextSize(2);
    snprintf(b, sizeof(b), "%02u:%02u:%02u", t.hour(), t.minute(), t.second());
    printCentered(b, 12);

    display.setTextSize(1);
    snprintf(b, sizeof(b), "%s %02u %s %u", DOW[t.dayOfTheWeek()], t.day(), MON[(t.month() + 11) % 12], t.year());
    printCentered(b, 32);
  } else {
    display.setTextSize(1);
    printCentered("RTC not found", 20);
  }

  display.setTextSize(1);
  display.setCursor(0, 44);
  if (!maxOk)        display.print("HR sensor missing");
  else if (lastIR < FINGER_IR_MIN) display.print("Place finger on sensor");
  else {
    display.print("HR ");
    if (hr) display.print(hr); else display.print("--");
    display.print("  SpO2 ");
    if (spo2) { display.print(spo2); display.print("%"); }
    else display.print("--");
  }

  display.setCursor(0, 55);
  display.print("STANDBY");
  printRight(bleAdvOn ? "BLE ON" : "BLE OFF", 55);
}

void drawDiagnostics() {
  char b[28];
  display.setTextSize(1);
  display.setCursor(0, 0);
  display.print("DIAGNOSTICS");

  display.setCursor(0, 12);
  display.print("ACC ");
  display.print(lastMag, 2);
  display.print(" g");

  display.setCursor(0, 22);
  display.print("IR  ");
  display.print((unsigned long)lastIR);

  display.setCursor(0, 32);
  display.print("HR  ");
  display.print(hr);

  display.setCursor(0, 42);
  display.print("Pair code: ");
  display.print(bleName + 13);

  snprintf(b, sizeof(b), "%s", bleName);
  display.setCursor(0, 55);
  display.print(b);
}

void drawPrealert(uint32_t now) {
  uint32_t elapsed = now - prealertStart;
  if (elapsed > PREALERT_MS) elapsed = PREALERT_MS;
  uint32_t left = (PREALERT_MS - elapsed + 999) / 1000;
  char b[24];

  display.setTextSize(1);
  printCentered(reasonText(reason), 0);

  display.setTextSize(2);
  snprintf(b, sizeof(b), "SOS IN %lus", (unsigned long)left);
  printCentered(b, 18);

  display.setTextSize(1);
  printCentered("Press button", 42);
  printCentered("to cancel", 54);
}

void drawAlert(uint32_t now) {
  char b[28];
  display.invertDisplay(((now / 500) % 2) == 0);

  display.setTextSize(2);
  printCentered("SOS ACTIVE", 0);

  display.setTextSize(1);
  printCentered(reasonText(reason), 20);

  if (alertStartUnix != 0) {
    DateTime at(alertStartUnix);
    snprintf(b, sizeof(b), "Since %02u:%02u:%02u", at.hour(), at.minute(), at.second());
    printCentered(b, 32);
  }

  if (hr == 0) snprintf(b, sizeof(b), "HR --   BLE %s", bleAdvOn ? "ON" : "OFF");
  else         snprintf(b, sizeof(b), "HR %u   BLE %s", hr, bleAdvOn ? "ON" : "OFF");
  printCentered(b, 44);

  printCentered("Hold 3s to stop", 56);
}

void updateDisplay(uint32_t now) {
  if (!oledOk) return;

  if (state == ST_STANDBY && displayAwake && (now - lastInteraction) > SCREEN_TIMEOUT_MS) {
    displayPower(false);
  }
  if (!displayAwake) return;
  if ((now - lastDraw) < DRAW_PERIOD_MS) return;
  lastDraw = now;

  display.clearDisplay();
  display.setTextColor(SSD1306_WHITE);
  if (state != ST_ALERT) display.invertDisplay(false);

  if (state == ST_PREALERT) {
    drawPrealert(now);
  } else if (state == ST_ALERT) {
    drawAlert(now);
  } else if (page == 0) {
    DateTime t = rtcOk ? rtc.now() : DateTime((uint32_t)0);
    drawStandby(t);
  } else {
    drawDiagnostics();
  }
  display.display();
}

void showBootScreen() {
  if (!oledOk) return;
  char b[28];
  display.clearDisplay();
  display.setTextColor(SSD1306_WHITE);
  display.setTextSize(2);
  printCentered("QuakeBand", 0);
  display.setTextSize(1);
  snprintf(b, sizeof(b), "ADXL345  %s", adxlOk ? "OK" : "MISSING");
  display.setCursor(0, 22);
  display.print(b);
  snprintf(b, sizeof(b), "DS3231   %s", rtcOk ? "OK" : "MISSING");
  display.setCursor(0, 32);
  display.print(b);
  snprintf(b, sizeof(b), "MAX30102 %s", maxOk ? "OK" : "MISSING");
  display.setCursor(0, 42);
  display.print(b);
  snprintf(b, sizeof(b), "%s", bleName);
  display.setCursor(0, 54);
  display.print(b);
  display.display();
}

// ---------------------------------------------------------------------
// Button
// ---------------------------------------------------------------------
void handleButton(uint32_t now) {
  static bool lastRaw = HIGH;
  static bool stable = HIGH;
  static bool skipRelease = false;
  static bool holdConsumed = false;
  static uint32_t lastChange = 0;
  static uint32_t pressStart = 0;

  bool raw = digitalRead(QB_PIN_BUTTON);
  if (raw != lastRaw) {
    lastRaw = raw;
    lastChange = now;
  }

  if ((now - lastChange) > DEBOUNCE_MS && raw != stable) {
    stable = raw;
    if (stable == LOW) {                       // pressed
      pressStart = now;
      skipRelease = false;
      holdConsumed = false;
      lastInteraction = now;
      if (!displayAwake) {
        displayPower(true);
        skipRelease = true;                    // first press only wakes the screen
      }
      if (state == ST_PREALERT) {
        cancelPrealert();
        skipRelease = true;
        holdConsumed = true;
      }
    } else {                                   // released
      if (!skipRelease && !holdConsumed && state == ST_STANDBY) {
        page = (page + 1) % PAGE_COUNT;
        lastDraw = 0;
      }
    }
  }

  if (stable == LOW && !holdConsumed) {
    uint32_t held = now - pressStart;
    if (state == ST_STANDBY && held >= SOS_HOLD_MS) {
      holdConsumed = true;
      startAlert(RS_MANUAL);
    } else if (state == ST_ALERT && held >= STOP_HOLD_MS) {
      holdConsumed = true;
      stopAlert();
    }
  }
}

// ---------------------------------------------------------------------
// Serial commands
// ---------------------------------------------------------------------
void parseCommand(char* c) {
  if (c[0] == 'T' || c[0] == 't') {
    int Y, M, D, h, m, s;
    if (sscanf(c + 1, "%d-%d-%d %d:%d:%d", &Y, &M, &D, &h, &m, &s) == 6 && rtcOk) {
      rtc.adjust(DateTime(Y, M, D, h, m, s));
      Serial.println("RTC updated");
    } else {
      Serial.println("Use: T2026-11-12 21:30:00");
    }
  } else if (strcmp(c, "i") == 0) {
    initPulseSensor();
  } else if (strcmp(c, "v") == 0) {
    if (state == ST_STANDBY) {
      vibStart(PAT_CONFIRM, PAT_LEN(PAT_CONFIRM), false);
      Serial.println("Motor test on D0");
    } else {
      Serial.println("Motor test available in standby");
    }
  } else if (c[0] == 'f') {
    startPrealert(RS_FALL);
  } else if (c[0] == 'q') {
    startPrealert(RS_QUAKE);
  } else if (c[0] == 's') {
    if (state == ST_STANDBY) startAlert(RS_MANUAL);
  } else if (c[0] == 'x') {
    if (state == ST_PREALERT) cancelPrealert();
    else if (state == ST_ALERT) stopAlert();
  }
}

void handleSerial() {
  while (Serial.available()) {
    char ch = (char)Serial.read();
    if (ch == '\n' || ch == '\r') {
      if (cmdLen > 0) {
        cmdBuf[cmdLen] = 0;
        parseCommand(cmdBuf);
        cmdLen = 0;
      }
    } else if (cmdLen < sizeof(cmdBuf) - 1) {
      cmdBuf[cmdLen++] = ch;
    }
  }
}

// ---------------------------------------------------------------------
// State timers and status LED
// ---------------------------------------------------------------------
void updateState(uint32_t now) {
  if (state == ST_PREALERT) {
    if ((now - prealertStart) >= PREALERT_MS) startAlert(reason);

  }

#ifdef LED_RED
  bool ledOn = (state == ST_ALERT) || (state == ST_PREALERT && ((now / 250) % 2) == 0);
  digitalWrite(LED_RED, ledOn ? LOW : HIGH);    // XIAO LEDs are active low
#endif
}

// ---------------------------------------------------------------------
// Arduino entry points
// ---------------------------------------------------------------------
void setup() {
  pinMode(QB_PIN_MOTOR, OUTPUT);
  digitalWrite(QB_PIN_MOTOR, LOW);
  pinMode(QB_PIN_BUTTON, INPUT_PULLUP);
#ifdef LED_RED
  pinMode(LED_RED, OUTPUT);
  digitalWrite(LED_RED, HIGH);
#endif

  Serial.begin(115200);
  uint32_t t0 = millis();
  while (!Serial && (millis() - t0) < 1500) delay(10);

  Wire.begin();
  Wire.setClock(400000);

  deviceId = ((uint64_t)NRF_FICR->DEVICEID[1] << 32) | NRF_FICR->DEVICEID[0];
  snprintf(bleName, sizeof(bleName), "QB-%08lX%08lX", (unsigned long)NRF_FICR->DEVICEID[1], (unsigned long)NRF_FICR->DEVICEID[0]);

  // Bring up the OLED before any optional sensor or radio can delay the first frame.
  Wire.setClock(100000);
  uint8_t oledAddress = 0;
  for (unsigned attempt = 0; attempt < 5 && !oledAddress; ++attempt) {
    if (i2cPresent(OLED_ADDR)) oledAddress = OLED_ADDR;
    else if (i2cPresent(0x3D)) oledAddress = 0x3D;
    else delay(50);
  }
  oledOk = oledAddress && display.begin(SSD1306_SWITCHCAPVCC, oledAddress, true, false);
  dbg("OLED address: 0x%02X, initialized: %d", oledAddress, oledOk);
  if (oledOk) {
    display.clearDisplay();
    display.setTextColor(SSD1306_WHITE);
    display.setTextSize(1);
    display.setCursor(0, 12);
    display.println("QuakeBand starting");
    display.println(bleName);
    display.display();
  }
  Wire.setClock(400000);
  rtcOk  = rtc.begin();
  if (rtcOk && rtc.lostPower()) {
    rtc.adjust(DateTime(F(__DATE__), F(__TIME__)));   // fallback - use the T command for exact time
  }
  adxlOk = adxlInit();
  initPulseSensor();
  Wire.setClock(400000);          // some libraries reset the clock to 100 kHz

  bleInit();
  batteryPct = readBatteryPercent();

  dbg("QuakeBand ready - OLED:%d RTC:%d ADXL:%d MAX:%d BLE:%d", oledOk, rtcOk, adxlOk, maxOk, bleOk);
  showBootScreen();
  delay(2000);
  vibStart(PAT_CONFIRM, PAT_LEN(PAT_CONFIRM), false);

  lastInteraction = millis();
}

void loop() {
  uint32_t now = millis();

  handleSerial();
  handleButton(now);
  pollAccel();
  pollPulse(now);
  updateState(now);
  vibUpdate(now);
  updateBle(now);

  if ((now - lastBatteryRead) >= BATTERY_PERIOD_MS) {
    lastBatteryRead = now;
    batteryPct = readBatteryPercent();
  }

  updateDisplay(now);

#if SERIAL_DEBUG
  static uint32_t lastPrint = 0;
  if ((now - lastPrint) >= 1000) {
    lastPrint = now;
    Serial.print("state=");   Serial.print((int)state);
    Serial.print(" g=");      Serial.print(lastMag, 2);
    Serial.print(" adxl=");   Serial.print(adxlOk ? "ok" : "MISSING");
    Serial.print(" fall=");   Serial.print((int)fallPhase);      // 0 idle 1 wait impact 2 settle 3 still
    Serial.print(" shake=");  Serial.print((int)shakeLevel);     // quake arms at 300
    Serial.print("/300");
    if (quakeArmed) {
      Serial.print(" still=");  Serial.print((now - lastActiveMs) / 1000);
      Serial.print("/");        Serial.print(QUAKE_STILL_MS / 1000); Serial.print("s");
    }
    Serial.print(" hr=");     Serial.print(hr);
    Serial.print(" spo2=");   Serial.print(spo2);
    Serial.print(" ir=");     Serial.print((unsigned long)lastIR);
    Serial.print(" bat=");    Serial.println(batteryPct);
  }
#endif

  delay(5);
}
