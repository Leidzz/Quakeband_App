/*
  =====================================================================
  QuakeBand - ADXL345 test and calibration sketch (breadboard, OLED)
  =====================================================================
  Purpose : Check that the ADXL345 works, then record real numbers for
            walking, shaking, sitting still and a drop, so we can tune the
            fall and quake thresholds in the main firmware.

  Board     : Seeed XIAO nRF52840 ("Seeed nRF52 Boards" core)
  Libraries : Adafruit GFX, Adafruit SSD1306 (same as the main firmware)

  Wiring (same breadboard as now)
    D4 SDA, D5 SCL. ADXL345: VCC 3V3, GND, CS -> 3V3 (I2C mode), SDO -> GND (0x53)
    INT1 is NOT needed: this sketch reads the FIFO by polling, like the
    final firmware will (on circuit v7 the LCD uses D1 and D2).
    D3 push button to GND: short press = reset peaks and counters.

  OLED shows   : live g, min/max g, samples per second, event counters,
                 step count, shake meter (100% = quake shaking detected), still timer.
  Serial (115200): one line every 50 ms, ready for Tools > Serial Plotter:
                   g:1.01 dev:0.01 shake:0 still_s:3 x:0.02 y:-0.01 z:1.00 steps:0
                 x/y/z tell us which axis points out of the watch face (for raise to wake).
                 plus a text line for every event (FREEFALL, IMPACT, ...).

  The thresholds below are COPIED from QuakeBand_Watch.ino so this sketch
  shows exactly when the real firmware would react. Change them here while
  testing, then copy the values that work back into the main firmware.
  =====================================================================
*/

#include <Adafruit_TinyUSB.h>
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>

// ----- thresholds (same names and values as the main firmware) -----
const float    FREEFALL_G           = 0.50f;
const uint8_t  FREEFALL_MIN_SAMPLES = 6;       // 60 ms at 100 Hz
const float    IMPACT_G             = 2.5f;
const float    HARD_IMPACT_G        = 4.0f;
const uint32_t IMPACT_WINDOW_MS     = 700;
const float    QUAKE_SHAKE_DEV_G    = 0.35f;
const float    QUAKE_SHAKE_NEEDED   = 300.0f;  // about 3 s of strong shaking
const float    QUAKE_MOVE_DEV_G     = 0.12f;
// step counter (same as QuakeBand_Watch_v2)
const float    STEP_HIGH_G   = 0.12f;
const float    STEP_LOW_G    = 0.02f;
const uint32_t STEP_MIN_MS   = 280;
const uint32_t STEP_MAX_MS   = 2000;
const uint8_t  STEP_COMMIT   = 6;

const uint8_t  PIN_BUTTON = D3;
const uint8_t  ADXL_ADDR  = 0x53;
const uint8_t  OLED_ADDR  = 0x3C;

Adafruit_SSD1306 display(128, 64, &Wire, -1);
bool oledOk = false;
bool adxlOk = false;

// live values
float    g = 1.0f, dev = 0.0f;
float    ax = 0, ay = 0, az = 0;     // per-axis g, to find which axis points out of the watch face
uint32_t steps = 0;
float    gMin = 9.9f, gMax = 0.0f;
float    shake = 0.0f;
uint32_t lastMove = 0;
uint32_t samples = 0, sps = 0;

// events
uint16_t nFreefall = 0, nImpact = 0, nHard = 0, nFall = 0, nQuake = 0;
uint8_t  lowCount = 0;
bool     inFreefall = false;
uint32_t freefallAt = 0;
uint32_t impactHoldUntil = 0;   // ignore the bounce right after an impact

// ---------------------------------------------------------------------
void adxlWrite(uint8_t reg, uint8_t val) {
  Wire.beginTransmission(ADXL_ADDR);
  Wire.write(reg);
  Wire.write(val);
  Wire.endTransmission();
}

uint8_t adxlRead8(uint8_t reg) {
  Wire.beginTransmission(ADXL_ADDR);
  Wire.write(reg);
  Wire.endTransmission(false);
  Wire.requestFrom((uint8_t)ADXL_ADDR, (uint8_t)1);
  return Wire.available() ? Wire.read() : 0;
}

bool adxlInit() {
  uint8_t id = adxlRead8(0x00);
  Serial.print("ADXL345 device id: 0x");
  Serial.println(id, HEX);                 // must be E5
  if (id != 0xE5) return false;
  adxlWrite(0x2D, 0x00);   // standby while configuring
  adxlWrite(0x31, 0x0B);   // full resolution, +-16 g
  adxlWrite(0x2C, 0x0A);   // 100 Hz
  adxlWrite(0x38, 0x9F);   // FIFO stream mode
  adxlWrite(0x2E, 0x00);   // no interrupts
  adxlWrite(0x2D, 0x08);   // measure
  return true;
}

void stepSample(float mag, uint32_t now) {
  static float smooth = 1.0f;
  static bool above = false;
  static uint32_t lastStep = 0;
  static uint8_t streak = 0;
  smooth += 0.25f * (mag - smooth);
  if (!above && smooth > 1.0f + STEP_HIGH_G) above = true;
  else if (above && smooth < 1.0f + STEP_LOW_G) {
    above = false;
    uint32_t gap = now - lastStep;
    if (gap < STEP_MIN_MS) return;
    lastStep = now;
    if (gap > STEP_MAX_MS) { streak = 1; return; }
    if (streak < STEP_COMMIT) { if (++streak == STEP_COMMIT) steps += STEP_COMMIT; }
    else steps++;
  }
}

void resetStats() {
  steps = 0;
  gMin = 9.9f; gMax = 0.0f;
  nFreefall = nImpact = nHard = nFall = nQuake = 0;
  shake = 0;
  Serial.println("--- peaks and counters reset ---");
}

// Same logic as the firmware, but it only counts and prints.
void processSample(float mag, uint32_t now) {
  g = mag;
  dev = fabsf(mag - 1.0f);
  samples++;
  if (mag < gMin) gMin = mag;
  if (mag > gMax) gMax = mag;

  // free fall
  if (mag < FREEFALL_G) {
    if (++lowCount == FREEFALL_MIN_SAMPLES) {
      nFreefall++;
      inFreefall = true;
      freefallAt = now;
      Serial.println("EVENT FREEFALL");
    }
  } else {
    lowCount = 0;
  }

  // impacts
  if ((int32_t)(now - impactHoldUntil) >= 0) {
    if (mag > HARD_IMPACT_G) {
      nHard++;
      impactHoldUntil = now + 300;
      Serial.print("EVENT HARD IMPACT "); Serial.println(mag, 2);
    } else if (mag > IMPACT_G) {
      nImpact++;
      impactHoldUntil = now + 300;
      Serial.print("EVENT IMPACT "); Serial.println(mag, 2);
    }
  }
  if (inFreefall && mag > IMPACT_G) {
    nFall++;
    inFreefall = false;
    Serial.println("EVENT FALL PATTERN (free fall then impact) - firmware would now wait for no movement");
  }
  if (inFreefall && now - freefallAt > IMPACT_WINDOW_MS) inFreefall = false;

  // quake shaking meter
  if (dev > QUAKE_SHAKE_DEV_G) shake += 1.0f; else shake -= 0.5f;
  if (shake < 0) shake = 0;
  if (shake > QUAKE_SHAKE_NEEDED) {
    nQuake++;
    shake = 0;
    Serial.println("EVENT QUAKE SHAKING - firmware would now wait for a long period of no movement");
  }

  if (dev > QUAKE_MOVE_DEV_G) lastMove = now;
  stepSample(mag, now);
}

void pollAccel(uint32_t now) {
  if (!adxlOk) return;
  uint8_t n = adxlRead8(0x39) & 0x3F;
  if (n > 32) n = 32;
  while (n--) {
    Wire.beginTransmission(ADXL_ADDR);
    Wire.write(0x32);
    Wire.endTransmission(false);
    if (Wire.requestFrom((uint8_t)ADXL_ADDR, (uint8_t)6) != 6) return;
    uint8_t b[6];
    for (uint8_t i = 0; i < 6; i++) b[i] = Wire.read();
    float gx = (int16_t)((b[1] << 8) | b[0]) * 0.0039f;
    float gy = (int16_t)((b[3] << 8) | b[2]) * 0.0039f;
    float gz = (int16_t)((b[5] << 8) | b[4]) * 0.0039f;
    ax = gx; ay = gy; az = gz;
    processSample(sqrtf(gx * gx + gy * gy + gz * gz), now);
  }
}

void handleButton(uint32_t now) {
  static bool lastRaw = HIGH, stable = HIGH;
  static uint32_t changed = 0;
  bool raw = digitalRead(PIN_BUTTON);
  if (raw != lastRaw) { lastRaw = raw; changed = now; }
  if (now - changed > 30 && raw != stable) {
    stable = raw;
    if (stable == LOW) resetStats();
  }
}

// printf on this core may not support %f, so format floats by hand.
const char* f2(char* out, float v) {
  int32_t c = (int32_t)(v * 100.0f + (v < 0 ? -0.5f : 0.5f));
  const char* sign = c < 0 ? "-" : "";
  if (c < 0) c = -c;
  sprintf(out, "%s%ld.%02ld", sign, (long)(c / 100), (long)(c % 100));
  return out;
}

void draw(uint32_t now) {
  if (!oledOk) return;
  char b[28], x[12], y[12];
  display.clearDisplay();
  display.setTextColor(SSD1306_WHITE);
  display.setTextSize(1);

  if (!adxlOk) {
    display.setCursor(0, 0);  display.print("ADXL345 NOT FOUND");
    display.setCursor(0, 16); display.print("Check SDA/SCL, CS->3V3");
    display.setCursor(0, 28); display.print("SDO->GND (0x53)");
    display.display();
    return;
  }

  display.setTextSize(2);
  snprintf(b, sizeof(b), "%s g", f2(x, g));
  display.setCursor(0, 0); display.print(b);
  display.setTextSize(1);
  snprintf(b, sizeof(b), "%luHz", (unsigned long)sps);
  display.setCursor(98, 0); display.print(b);

  snprintf(b, sizeof(b), "min %s  max %s", f2(x, gMin), f2(y, gMax));
  display.setCursor(0, 18); display.print(b);
  snprintf(b, sizeof(b), "FF%u IMP%u HARD%u", nFreefall, nImpact, nHard);
  display.setCursor(0, 28); display.print(b);
  snprintf(b, sizeof(b), "FALL%u QUAKE%u STEP%lu", nFall, nQuake, (unsigned long)steps);
  display.setCursor(0, 38); display.print(b);

  // shake meter
  uint8_t pct = (uint8_t)min(100.0f, shake * 100.0f / QUAKE_SHAKE_NEEDED);
  display.setCursor(0, 48); display.print("SHAKE");
  display.drawRect(34, 48, 60, 7, SSD1306_WHITE);
  display.fillRect(34, 48, (60 * pct) / 100, 7, SSD1306_WHITE);
  snprintf(b, sizeof(b), "%u%%", pct);
  display.setCursor(98, 48); display.print(b);

  snprintf(b, sizeof(b), "Still %lus  (btn=reset)", (unsigned long)((now - lastMove) / 1000));
  display.setCursor(0, 57); display.print(b);
  display.display();
}

// ---------------------------------------------------------------------
void setup() {
  pinMode(PIN_BUTTON, INPUT_PULLUP);
  Serial.begin(115200);
  uint32_t t0 = millis();
  while (!Serial && millis() - t0 < 1500) delay(10);

  Wire.begin();
  Wire.setClock(400000);
  oledOk = display.begin(SSD1306_SWITCHCAPVCC, OLED_ADDR);
  adxlOk = adxlInit();
  Serial.println(adxlOk ? "ADXL345 OK" : "ADXL345 NOT FOUND - check wiring");
  lastMove = millis();
}

void loop() {
  uint32_t now = millis();
  handleButton(now);
  pollAccel(now);

  static uint32_t lastSec = 0, lastPlot = 0, lastDraw = 0;
  if (now - lastSec >= 1000) { lastSec = now; sps = samples; samples = 0; }
  if (now - lastPlot >= 50) {
    lastPlot = now;
    Serial.print("g:");       Serial.print(g, 2);
    Serial.print(" dev:");    Serial.print(dev, 2);
    Serial.print(" shake:");  Serial.print(shake * 100.0f / QUAKE_SHAKE_NEEDED, 0);
    Serial.print(" still_s:"); Serial.print((now - lastMove) / 1000);
    Serial.print(" x:");  Serial.print(ax, 2);
    Serial.print(" y:");  Serial.print(ay, 2);
    Serial.print(" z:");  Serial.print(az, 2);
    Serial.print(" steps:"); Serial.println(steps);
  }
  if (now - lastDraw >= 150) { lastDraw = now; draw(now); }
  delay(2);
}
