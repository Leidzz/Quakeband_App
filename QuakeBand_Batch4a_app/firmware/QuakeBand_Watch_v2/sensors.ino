// =====================================================================
// Sensors: ADXL345 (fall, quake, steps, raise to wake), MAX30102, battery
// =====================================================================

// ---------------- ADXL345 (direct registers, FIFO polling, no INT pin) ----
uint8_t adxlAddr = ADXL_ADDR;   // set by adxlInit() to the address that answered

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
  const uint8_t candidates[] = { ADXL_ADDR, ADXL_ADDR_ALT };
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
  adxlWrite(0x31, 0x0B);   // full resolution, +-16 g
  adxlWrite(0x2C, 0x0A);   // 100 Hz
  adxlWrite(0x38, 0x9F);   // FIFO stream mode
  adxlWrite(0x2E, 0x00);   // no interrupts (INT1 is not wired on circuit v7)
  adxlWrite(0x2D, 0x08);   // measure
  return true;
}

// ---------------- Step counter (extra) ----------------
#if ENABLE_STEPS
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
    if (gap < STEP_MIN_MS) return;            // too fast, same step bouncing
    lastStep = now;
    if (gap > STEP_MAX_MS) { streak = 1; return; }   // rhythm broken, start again
    if (streak < STEP_COMMIT) {
      if (++streak == STEP_COMMIT) steps += STEP_COMMIT;   // count the first few once the rhythm is real
    } else steps++;
  }
}
#endif

// ---------------- Raise to wake (extra) ----------------
#if ENABLE_RAISE_TO_WAKE
void raiseSample(float gx, float gy, float gz, float mag, uint32_t now) {
  if (!cfg.raiseWake) return;                      // turned off in Settings
  static float lp = 0;
  static uint32_t lastLow = 0;
  float a = (RAISE_AXIS == 0 ? gx : RAISE_AXIS == 1 ? gy : gz) * RAISE_SIGN;
  lp += 0.1f * (a - lp);
  if (lp < RAISE_LOW) lastLow = now;
  if (!screenOn && lp > RAISE_HIGH && now - lastLow < 1500 && fabsf(mag - 1.0f) < 0.3f) {
    lastLow = 0;              // one wake per raise
    wakeScreen();
  }
}
#endif

// ---------------- Fall and quake (unchanged logic from v1) ----------------
void processSample(float gx, float gy, float gz) {
  float mag = sqrtf(gx * gx + gy * gy + gz * gz);
  lastMag = mag;
  uint32_t now = millis();

#if ENABLE_RAISE_TO_WAKE
  raiseSample(gx, gy, gz, mag, now);
#endif
  if (state != ST_STANDBY) { fallPhase = FP_IDLE; return; }
#if ENABLE_STEPS
  stepSample(mag, now);
#endif

  float dev = fabsf(mag - 1.0f);

  switch (fallPhase) {
    case FP_IDLE:
      if (mag > HARD_IMPACT_G) { lowCount = 0; fallPhase = FP_SETTLE; phaseStart = now; }
      else if (mag < FREEFALL_G) {
        if (++lowCount >= FREEFALL_MIN_SAMPLES) { fallPhase = FP_WAIT_IMPACT; phaseStart = now; }
      } else lowCount = 0;
      break;
    case FP_WAIT_IMPACT:
      if (mag > IMPACT_G) { fallPhase = FP_SETTLE; phaseStart = now; }
      else if (now - phaseStart > IMPACT_WINDOW_MS) { fallPhase = FP_IDLE; lowCount = 0; }
      break;
    case FP_SETTLE:
      if (now - phaseStart >= SETTLE_MS) { fallPhase = FP_STILL; phaseStart = now; }
      break;
    case FP_STILL:
      if (dev > STILL_DEV_G) { fallPhase = FP_IDLE; lowCount = 0; }        // the wearer moved
      else if (now - phaseStart >= STILL_CONFIRM_MS) {
        fallPhase = FP_IDLE; lowCount = 0;
        startPrealert(RS_FALL);
        return;
      }
      break;
  }

#if ENABLE_QUAKE_WATCH
  if (dev > QUAKE_SHAKE_DEV_G) shakeLevel += 1.0f; else shakeLevel -= 0.5f;
  if (shakeLevel < 0) shakeLevel = 0;
  if (shakeLevel > QUAKE_SHAKE_NEEDED) {
    shakeLevel = 0;
    quakeArmed = true;
    quakeArmedAt = now;
    lastActiveMs = now;
    dbg("Strong shaking detected - watching for no motion");
  }
  if (quakeArmed) {
    if (dev > QUAKE_MOVE_DEV_G) lastActiveMs = now;
    if (now - lastActiveMs >= QUAKE_STILL_MS) { quakeArmed = false; startPrealert(RS_QUAKE); return; }
    if (now - quakeArmedAt >= QUAKE_ARM_TIMEOUT_MS) quakeArmed = false;
  }
#endif
}

void pollAccel() {
  if (!adxlOk) return;
  uint8_t n = adxlRead8(0x39) & 0x3F;
  if (n > 32) n = 32;
  while (n--) {
    Wire.beginTransmission(adxlAddr);
    Wire.write(0x32);
    Wire.endTransmission(false);
    if (Wire.requestFrom(adxlAddr, (uint8_t)6) != 6) return;
    uint8_t b[6];
    for (uint8_t i = 0; i < 6; i++) b[i] = Wire.read();
    processSample((int16_t)((b[1] << 8) | b[0]) * 0.0039f,
                  (int16_t)((b[3] << 8) | b[2]) * 0.0039f,
                  (int16_t)((b[5] << 8) | b[4]) * 0.0039f);
  }
}

// ---------------- MAX30102 pulse ----------------
// On while the screen is on, during pre-alert/SOS, and 30 s every 10 min in the background.
void updatePulsePower(uint32_t now) {
  if (!maxOk) return;
  static uint32_t lastBg = 0;
  bool bgWindow = (now - lastBg) < HR_BG_WINDOW_MS;
  if (now - lastBg >= HR_BG_PERIOD_MS) { lastBg = now; bgWindow = true; }
  bool want = screenOn || state != ST_STANDBY || bgWindow;
  if (want && !pulseAwake) {
    pulse.wakeUp();
    pulseAwake = true;
    rateCount = 0;
  } else if (!want && pulseAwake) {
    pulse.shutDown();
    pulseAwake = false;
    hr = 0;
    rateCount = 0;
  }
}

void pollPulse(uint32_t now) {
  if (!maxOk || !pulseAwake) return;
  pulse.check();
  while (pulse.available()) {
    uint32_t ir = pulse.getFIFOIR();
    pulse.nextSample();
    lastIR = ir;
    if (ir < FINGER_IR_MIN) { hr = 0; rateCount = 0; continue; }
    if (checkForBeat((int32_t)ir)) {
      uint32_t delta = now - lastBeatMs;
      lastBeatMs = now;
      if (delta > 300 && delta < 1500) {
        rates[rateSpot] = (uint8_t)(60000UL / delta);
        rateSpot = (rateSpot + 1) % RATE_SIZE;
        if (rateCount < RATE_SIZE) rateCount++;
        uint16_t sum = 0;
        for (uint8_t i = 0; i < rateCount; i++) sum += rates[i];
        hr = (uint8_t)(sum / rateCount);
        if (rateCount == RATE_SIZE) {         // stable reading: update today's range
          if (cfg.hrLow == 0 || hr < cfg.hrLow) cfg.hrLow = hr;
          if (hr > cfg.hrHigh) cfg.hrHigh = hr;
        }
      }
    }
  }
  if (hr != 0 && now - lastBeatMs > 5000) { hr = 0; rateCount = 0; }
}

bool beatRecent() { return hr != 0 && millis() - lastBeatMs < 250; }

// ---------------- Battery ----------------
// VBAT_ENABLE (P0.14) stays LOW all the time. Seeed warns that driving it HIGH
// puts P0.31 at its 3.6 V limit with a full battery and can damage the pin.
// v1 switched it HIGH after each read; v2 does not. Costs about 2 uA.
void batteryInit() {
#if defined(PIN_VBAT)
  pinMode(VBAT_ENABLE, OUTPUT);
  digitalWrite(VBAT_ENABLE, LOW);
#endif
}

uint8_t readBatteryPercent() {
#if defined(PIN_VBAT)
  analogReference(AR_INTERNAL_3_0);
  analogReadResolution(12);
  uint32_t raw = analogRead(PIN_VBAT);
  float mv = raw * (3000.0f / 4095.0f) * VBAT_DIVIDER;
  if (mv < 2500.0f) return 255;                // no battery
  float pct = (mv - 3300.0f) * 100.0f / (4150.0f - 3300.0f);
  if (pct < 0) pct = 0;
  if (pct > 100) pct = 100;
  return (uint8_t)pct;
#else
  return 255;
#endif
}
