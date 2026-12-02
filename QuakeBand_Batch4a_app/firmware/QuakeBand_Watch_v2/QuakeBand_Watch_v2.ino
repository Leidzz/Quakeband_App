/*
  =====================================================================
  QuakeBand Watch v2 - touch LCD smartwatch + emergency beacon
  =====================================================================
  Board     : Seeed XIAO nRF52840, core "Seeed nRF52 Boards" (NOT mbed)
  Libraries : Adafruit GFX Library, Adafruit ST7735 and ST7789 Library,
              Adafruit BusIO, RTClib (Adafruit),
              SparkFun MAX3010x Pulse and Proximity Sensor Library
              (Wire, SPI, Bluefruit and InternalFileSystem come with the core)
  Hardware  : QuakeBand_Circuit_v7_TouchLCD.svg
              LCD CLK D8, DIN D10, DC D6, BL D7, RST D2 (shared with touch),
              touch IRQ D1, button D3, motor D0, I2C D4/D5. LCD CS -> GND.

  Tabs in this sketch folder
    QuakeBand_Watch_v2.ino  state machine, button, serial, setup and loop
    config.h                pins, thresholds, colours, feature switches
    ble.ino                 beacon (DATA_CONTRACT section 1, unchanged)
    sensors.ino             ADXL345 (fall, quake, steps, raise), MAX30102, battery
    touch.ino               CST816T touch
    display.ino             screens and drawing
    tools.ino               stopwatch, timer, alarm
    storage.ino             settings saved in flash

  EMERGENCY (proposal)
    Fall, or strong shaking, followed by no movement -> 10 s pre-alert -> SOS
    Hold the button 3 s (any screen, even when off)  ->  5 s pre-alert -> SOS
    Pre-alert: press the button or tap CANCEL.
    SOS: beacon advertises reason, heart rate and battery. Hold 3 s to stop.

  EVERYDAY (extras, smartwatch navigation, v2.1)
    Watch face is home. Swipe up: Apps (heart, steps, stopwatch, timer, alarm,
    flashlight, settings, watch info). Swipe down: Controls (brightness,
    flashlight, tap vibration). Swipe left/right on the face: widget cards
    (heart rate, steps, battery). Long press the face: choose digital, analog
    or minimal. Swipe right inside an app: back. Short press: watch face, or screen off.
    None of this can turn off fall/quake detection, the button SOS or the beacon.

  Serial (115200)
    T2026-11-15 21:30:00  set clock      A06:30  set alarm     G8000  step goal
    f fake fall   q fake quake   s manual SOS   x cancel/stop   ? help
  =====================================================================
*/

#include "config.h"
#include <Adafruit_TinyUSB.h>
#include <Wire.h>
#include <SPI.h>
#include <stdarg.h>
#include <bluefruit.h>
#include <Adafruit_GFX.h>
#include <Adafruit_ST7789.h>
#include <RTClib.h>
#include "MAX30105.h"
#include "heartRate.h"
#include <Adafruit_LittleFS.h>
#include <InternalFileSystem.h>

// ---------------------------------------------------------------------
// Hardware objects
// ---------------------------------------------------------------------
Adafruit_ST7789 tft(-1, PIN_LCD_DC, PIN_LCD_RST);
GFXcanvas16     strip(LCD_W, STRIP_H);
RTC_DS3231      rtc;
MAX30105        pulse;

bool lcdOk = false, touchOk = false, rtcOk = false, adxlOk = false, maxOk = false, bleOk = false, fsOk = false;

// ---------------------------------------------------------------------
// Emergency state
// ---------------------------------------------------------------------
DeviceState state = ST_STANDBY;
uint8_t     reason = RS_NONE;
uint32_t    prealertStart = 0;
uint32_t    prealertLen = PREALERT_AUTO_MS;
uint32_t    alertStartUnix = 0;
uint32_t    alertStartMs = 0;
uint32_t    lastReminder = 0;

// ---------------------------------------------------------------------
// Sensors
// ---------------------------------------------------------------------
float     lastMag = 1.0f;
FallPhase fallPhase = FP_IDLE;
uint8_t   lowCount = 0;
uint32_t  phaseStart = 0;
float     shakeLevel = 0;
bool      quakeArmed = false;
uint32_t  quakeArmedAt = 0;
uint32_t  lastActiveMs = 0;

uint32_t  steps = 0;
uint32_t  lastIR = 0;
uint8_t   hr = 0;
uint8_t   rates[RATE_SIZE];
uint8_t   rateSpot = 0, rateCount = 0;
uint32_t  lastBeatMs = 0;
bool      pulseAwake = true;

uint8_t   batteryPct = 255;
uint32_t  lastBatteryRead = 0;

// ---------------------------------------------------------------------
// UI state
// ---------------------------------------------------------------------
bool     screenOn = true;
uint8_t  page = PG_FACE;
uint8_t  backPage = PG_FACE; // where "back" (swipe right) returns to
uint8_t  widgetIdx = 0;      // v2.2: which widget card is shown
uint8_t  overlay = OV_NONE;
uint32_t lastInteraction = 0;
bool     needFull = true;
uint32_t holdStart = 0;      // for the hold progress overlay
bool     holdForStop = false;

// Tools
bool     swRunning = false;
uint32_t swStartMs = 0, swAccumMs = 0;
uint32_t timerSetMs = 60000;
uint32_t timerLeftMs = 60000;
uint32_t timerEndMs = 0;
bool     timerRunning = false;
uint8_t  ringKind = RING_NONE;
uint32_t ringStart = 0;
uint32_t snoozeUnix = 0;

Settings cfg;
bool     cfgDirty = false;
uint32_t cfgChangedMs = 0;

// BLE
uint64_t deviceId = 0;
char     bleName[20];
bool     bleAdvOn = false;
uint8_t  bleSeq = 0;
uint32_t lastBlePublish = 0;
uint8_t  lastPubReason = 0xFF;

// ---------------------------------------------------------------------
// Vibration patterns (ON OFF ON OFF ... ms)
// ---------------------------------------------------------------------
const uint16_t PAT_CLICK[]    = { 40 };
const uint16_t PAT_TICK[]     = { 80 };
const uint16_t PAT_CONFIRM[]  = { 150, 100, 150 };
const uint16_t PAT_PREALERT[] = { 400, 200, 400, 200, 400, 1000 };
const uint16_t PAT_ALERT[]    = { 600, 150, 600 };
const uint16_t PAT_RING[]     = { 250, 150, 250, 150, 250, 900 };
#define PAT_LEN(a) ((uint8_t)(sizeof(a) / sizeof((a)[0])))

const uint16_t* vibSteps = nullptr;
uint8_t  vibLen = 0, vibIdx = 0;
bool     vibLoop = false;
uint32_t vibNext = 0;

const char* DOW[] = { "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat" };
const char* MON[] = { "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec" };

char     cmdBuf[40];
uint8_t  cmdLen = 0;

// ---------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------
void dbg(const char* fmt, ...) {
#if SERIAL_DEBUG
  char buf[100];
  va_list ap;
  va_start(ap, fmt);
  vsnprintf(buf, sizeof(buf), fmt, ap);
  va_end(ap);
  Serial.println(buf);
#endif
}

const char* reasonText(uint8_t r) {
  switch (r) {
    case RS_MANUAL: return "Manual SOS";
    case RS_FALL:   return "Fall detected";
    case RS_QUAKE:  return "Quake + no motion";
    default:        return "Standby";
  }
}

bool i2cPresent(uint8_t addr) {
  Wire.beginTransmission(addr);
  return Wire.endTransmission() == 0;
}

bool inRect(const Rect& r, int16_t x, int16_t y) {
  return x >= r.x && x < r.x + r.w && y >= r.y && y < r.y + r.h;
}

// ---------------------------------------------------------------------
// Vibration (non-blocking)
// ---------------------------------------------------------------------
void vibStop() {
  vibLen = 0;
  digitalWrite(PIN_MOTOR, LOW);
}

void vibStart(const uint16_t* s, uint8_t len, bool loopIt) {
  vibSteps = s; vibLen = len; vibIdx = 0; vibLoop = loopIt;
  digitalWrite(PIN_MOTOR, HIGH);
  vibNext = millis() + s[0];
}

void vibUpdate(uint32_t now) {
  if (vibLen == 0 || (int32_t)(now - vibNext) < 0) return;
  if (++vibIdx >= vibLen) {
    if (!vibLoop) { vibStop(); return; }
    vibIdx = 0;
  }
  digitalWrite(PIN_MOTOR, (vibIdx % 2 == 0) ? HIGH : LOW);
  vibNext = now + vibSteps[vibIdx];
}

// ---------------------------------------------------------------------
// Emergency state machine
// ---------------------------------------------------------------------
void resetDetectors() {
  fallPhase = FP_IDLE;
  lowCount = 0;
  quakeArmed = false;
  shakeLevel = 0;
}

void startPrealert(uint8_t r) {
  if (state != ST_STANDBY) return;
  stopRing();
  state = ST_PREALERT;
  reason = r;
  prealertStart = millis();
  prealertLen = (r == RS_MANUAL) ? PREALERT_MANUAL_MS : PREALERT_AUTO_MS;
  overlay = OV_NONE;
  vibStart(PAT_PREALERT, PAT_LEN(PAT_PREALERT), true);
  wakeScreen();
  dbg("PRE-ALERT: %s (%lu s to cancel)", reasonText(r), (unsigned long)(prealertLen / 1000));
}

void cancelPrealert() {
  state = ST_STANDBY;
  reason = RS_NONE;
  resetDetectors();
  vibStart(PAT_CLICK, PAT_LEN(PAT_CLICK), false);
  needFull = true;
  lastInteraction = millis();
  dbg("Pre-alert cancelled");
}

void startAlert(uint8_t r) {
  state = ST_ALERT;
  reason = r;
  alertStartUnix = rtcOk ? rtc.now().unixtime() : 0;
  alertStartMs = millis();
  lastReminder = millis();
  vibStart(PAT_CONFIRM, PAT_LEN(PAT_CONFIRM), false);
  wakeScreen();
  dbg("SOS ACTIVE: %s", reasonText(r));
}

void stopAlert() {
  state = ST_STANDBY;
  reason = RS_NONE;
  resetDetectors();
  overlay = OV_NONE;
  vibStart(PAT_CONFIRM, PAT_LEN(PAT_CONFIRM), false);
  needFull = true;
  lastInteraction = millis();
  dbg("SOS stopped");
}

void updateState(uint32_t now) {
  if (state == ST_PREALERT) {
    if (now - prealertStart >= prealertLen) startAlert(reason);
  } else if (state == ST_ALERT) {
    if (now - lastReminder >= REMINDER_BUZZ_MS) {
      lastReminder = now;
      vibStart(PAT_ALERT, PAT_LEN(PAT_ALERT), false);
    }
  }
#ifdef LED_RED
  bool ledOn = (state == ST_ALERT) || (state == ST_PREALERT && ((now / 250) % 2) == 0);
  digitalWrite(LED_RED, ledOn ? LOW : HIGH);   // active low
#endif
}

// ---------------------------------------------------------------------
// Button: short press, 3 s hold for SOS, 3 s hold to stop SOS
// ---------------------------------------------------------------------
void handleButton(uint32_t now) {
  static bool lastRaw = HIGH, stable = HIGH;
  static bool shortUsed = false, holdUsed = false;
  static uint32_t lastChange = 0, pressStart = 0;
  static uint8_t ticks = 0;

  bool raw = digitalRead(PIN_BUTTON);
  if (raw != lastRaw) { lastRaw = raw; lastChange = now; }

  if (now - lastChange > DEBOUNCE_MS && raw != stable) {
    stable = raw;
    if (stable == LOW) {                         // pressed
      pressStart = now;
      shortUsed = false;
      holdUsed = false;
      ticks = 0;
      lastInteraction = now;
      if (!screenOn) { wakeScreen(); shortUsed = true; }   // first press wakes; a hold still counts
      if (state == ST_PREALERT) { cancelPrealert(); shortUsed = holdUsed = true; }
      else if (ringKind != RING_NONE) { stopRing(); shortUsed = holdUsed = true; }
    } else {                                     // released
      bool wasHold = (overlay == OV_HOLD);
      if (wasHold) { overlay = OV_NONE; needFull = true; }
      if (!shortUsed && !holdUsed && !wasHold && state == ST_STANDBY) {
        if (page != PG_FACE) setPage(PG_FACE);
        else sleepScreen();
      }
    }
  }

  if (stable == LOW && !holdUsed) {
    uint32_t held = now - pressStart;
    bool canHold = (state == ST_STANDBY) || (state == ST_ALERT);
    if (canHold && held >= HOLD_SHOW_MS && overlay != OV_HOLD) {
      overlay = OV_HOLD;
      holdStart = pressStart;
      holdForStop = (state == ST_ALERT);
      wakeScreen();
      needFull = true;
    }
    if (overlay == OV_HOLD && held / 1000 > ticks) {   // one tick per second while holding
      ticks = held / 1000;
      vibStart(PAT_TICK, PAT_LEN(PAT_TICK), false);
    }
    if (state == ST_STANDBY && held >= SOS_HOLD_MS) {
      holdUsed = true;
      overlay = OV_NONE;
      startPrealert(RS_MANUAL);
    } else if (state == ST_ALERT && held >= STOP_HOLD_MS) {
      holdUsed = true;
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
      needFull = true;
    } else Serial.println("Use: T2026-11-15 21:30:00");
  } else if (c[0] == 'A' || c[0] == 'a') {
    int h, m;
    if (sscanf(c + 1, "%d:%d", &h, &m) == 2 && h >= 0 && h < 24 && m >= 0 && m < 60) {
      cfg.alarmH = h; cfg.alarmM = m; cfg.alarmOn = 1;
      markDirty();
      Serial.println("Alarm set and turned on");
    } else Serial.println("Use: A06:30");
  } else if (c[0] == 'G' || c[0] == 'g') {
    int goal = atoi(c + 1);
    if (goal >= 500 && goal <= 50000) { cfg.stepGoal = goal; markDirty(); Serial.println("Step goal set"); }
    else Serial.println("Use: G8000 (500-50000)");
  } else if (c[0] == 'f') startPrealert(RS_FALL);
  else if (c[0] == 'q') startPrealert(RS_QUAKE);
  else if (c[0] == 's') startPrealert(RS_MANUAL);
  else if (c[0] == 'x') {
    if (state == ST_PREALERT) cancelPrealert();
    else if (state == ST_ALERT) stopAlert();
  } else if (c[0] == '?') {
    Serial.println("T<date time>  A<hh:mm>  G<goal>  f q s x");
  }
}

void handleSerial() {
  while (Serial.available()) {
    char ch = (char)Serial.read();
    if (ch == '\n' || ch == '\r') {
      if (cmdLen > 0) { cmdBuf[cmdLen] = 0; parseCommand(cmdBuf); cmdLen = 0; }
    } else if (cmdLen < sizeof(cmdBuf) - 1) cmdBuf[cmdLen++] = ch;
  }
}

// ---------------------------------------------------------------------
// Once per second: day rollover, alarm, saving
// ---------------------------------------------------------------------
void everySecond(uint32_t now) {
  if (rtcOk) {
    DateTime t = rtc.now();
    uint32_t today = (uint32_t)t.year() * 10000UL + t.month() * 100UL + t.day();
    if (today != cfg.day) {                     // new day: reset steps and HR range
      cfg.day = today;
      steps = 0;
      cfg.hrLow = 0; cfg.hrHigh = 0;
      markDirty();
    }
    checkAlarm(t);
  }
  cfg.steps = steps;
  if (cfgDirty && now - cfgChangedMs > 3000) saveSettings();
  static uint32_t lastPeriodicSave = 0;
  static uint32_t savedSteps = 0;
  if (now - lastPeriodicSave >= SAVE_PERIOD_MS) {
    lastPeriodicSave = now;
    if (steps != savedSteps) { savedSteps = steps; saveSettings(); }
  }
}

// ---------------------------------------------------------------------
// Arduino entry points
// ---------------------------------------------------------------------
void setup() {
  pinMode(PIN_MOTOR, OUTPUT);
  digitalWrite(PIN_MOTOR, LOW);
  pinMode(PIN_BUTTON, INPUT_PULLUP);
  batteryInit();
#ifdef LED_RED
  pinMode(LED_RED, OUTPUT);
  digitalWrite(LED_RED, HIGH);
#endif

  Serial.begin(115200);
  uint32_t t0 = millis();
  while (!Serial && millis() - t0 < 1500) delay(10);

  deviceId = ((uint64_t)NRF_FICR->DEVICEID[1] << 32) | NRF_FICR->DEVICEID[0];
  snprintf(bleName, sizeof(bleName), "QB-%08lX%08lX",
           (unsigned long)NRF_FICR->DEVICEID[1], (unsigned long)NRF_FICR->DEVICEID[0]);

  Wire.begin();
  Wire.setClock(400000);

  lcdInit();                 // also resets the touch chip (shared RST)
  drawBoot("Starting");
  touchOk = touchInit();
  rtcOk = rtc.begin();
  if (rtcOk && rtc.lostPower()) rtc.adjust(DateTime(F(__DATE__), F(__TIME__)));   // use T command for exact time
  adxlOk = adxlInit();
  maxOk = pulse.begin(Wire, I2C_SPEED_FAST);
  if (maxOk) pulse.setup(0x3F, 4, 2, 400, 411, 4096);
  Wire.setClock(400000);     // some libraries reset the clock

  fsOk = InternalFS.begin();
  loadSettings();
  applyBacklight();          // brightness from Settings
  bleInit();
  batteryPct = readBatteryPercent();

  dbg("QuakeBand v%s %s LCD:%d TOUCH:%d RTC:%d ADXL:%d MAX:%d BLE:%d FS:%d",
      QB_FW_VERSION, bleName, lcdOk, touchOk, rtcOk, adxlOk, maxOk, bleOk, fsOk);
  drawBoot(nullptr);
  vibStart(PAT_CONFIRM, PAT_LEN(PAT_CONFIRM), false);
  lastInteraction = millis();
  lastActiveMs = millis();
  needFull = true;
}

void loop() {
  uint32_t now = millis();

  handleSerial();
  handleButton(now);
  handleTouch(now);
  pollAccel();
  updatePulsePower(now);
  pollPulse(now);
  updateState(now);
  updateTools(now);
  vibUpdate(now);
  updateBle(now);

  if (now - lastBatteryRead >= BATTERY_PERIOD_MS) {
    lastBatteryRead = now;
    batteryPct = readBatteryPercent();
  }

  static uint32_t lastSecond = 0;
  if (now - lastSecond >= 1000) {
    lastSecond = now;
    everySecond(now);
#if SERIAL_DEBUG
    Serial.print("state=");  Serial.print((int)state);
    Serial.print(" g=");     Serial.print(lastMag, 2);
    Serial.print(" adxl=");  Serial.print(adxlOk ? "ok" : "MISSING");
    Serial.print(" fall=");  Serial.print((int)fallPhase);      // 0 idle 1 wait impact 2 settle 3 still
    Serial.print(" shake="); Serial.print((int)shakeLevel);     // quake arms at QUAKE_SHAKE_NEEDED
    Serial.print("/");       Serial.print((int)QUAKE_SHAKE_NEEDED);
    if (quakeArmed) {
      Serial.print(" still="); Serial.print((now - lastActiveMs) / 1000);
      Serial.print("/");       Serial.print(QUAKE_STILL_MS / 1000); Serial.print("s");
    }
    Serial.print(" hr=");    Serial.print(hr);
    Serial.print(" steps="); Serial.print(steps);
    Serial.print(" bat=");   Serial.print(batteryPct);
    Serial.print(" scr=");   Serial.println(screenOn);
#endif
  }

  updateDisplay(now);

  // Low-power standby: the CPU sleeps inside delay() (FreeRTOS idle).
  // The ADXL345 FIFO holds 320 ms of samples, so 40 ms is safe.
  bool idle = !screenOn && state == ST_STANDBY && ringKind == RING_NONE && vibLen == 0;
  delay(idle ? 40 : 5);
}
