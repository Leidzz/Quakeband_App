// =====================================================================
// CST816T touch (I2C 0x15, IRQ on D1, RST shared with the LCD)
// The chip sleeps by itself when idle and answers I2C only after a touch,
// so we read it when the IRQ fires and while a finger is down.
// =====================================================================

volatile bool touchIrq = false;
void touchIsr() { touchIrq = true; }

bool     touching = false;
int16_t  tStartX = 0, tStartY = 0, tLastX = 0, tLastY = 0;
uint32_t tLastRead = 0, tLastOk = 0, tStartMs = 0;

bool touchInit() {
  // lcdInit() already pulsed the shared reset; give the chip time to boot.
  delay(60);
  bool ok = false;
  for (uint8_t i = 0; i < 3 && !ok; i++) { ok = i2cPresent(TOUCH_ADDR); if (!ok) delay(20); }
  if (ok) {
    Wire.beginTransmission(TOUCH_ADDR);   // IrqCtl: IRQ on touch, on change and on gestures
    Wire.write(0xFA);
    Wire.write(0x70);
    Wire.endTransmission();
  }
  pinMode(PIN_TOUCH_INT, INPUT_PULLUP);
  attachInterrupt(digitalPinToInterrupt(PIN_TOUCH_INT), touchIsr, FALLING);
  dbg("Touch CST816T: %s", ok ? "OK" : "not found (it may be asleep; it wakes on touch)");
  return ok;
}

// Returns false if the chip did not answer.
bool touchRead(uint8_t& gesture, uint8_t& fingers, int16_t& x, int16_t& y) {
  Wire.beginTransmission(TOUCH_ADDR);
  Wire.write(0x01);
  if (Wire.endTransmission(false) != 0) return false;
  if (Wire.requestFrom((uint8_t)TOUCH_ADDR, (uint8_t)6) != 6) return false;
  uint8_t b[6];
  for (uint8_t i = 0; i < 6; i++) b[i] = Wire.read();
  gesture = b[0];
  fingers = b[1] & 0x0F;
  int16_t rx = ((b[2] & 0x0F) << 8) | b[3];
  int16_t ry = ((b[4] & 0x0F) << 8) | b[5];
#if TOUCH_SWAP_XY
  int16_t t = rx; rx = ry; ry = t;
#endif
#if TOUCH_FLIP_X
  rx = LCD_W - 1 - rx;
#endif
#if TOUCH_FLIP_Y
  ry = LCD_H - 1 - ry;
#endif
  x = rx; y = ry;
  return true;
}

void touchEvent(uint8_t g, int16_t x, int16_t y) {
  lastInteraction = millis();
  if (!screenOn) { wakeScreen(); return; }        // a touch on a dark screen only wakes it
  onGesture(g, x, y);
}

void handleTouch(uint32_t now) {
  bool irq = touchIrq;
  if (!irq && !(touching && now - tLastRead >= 20)) return;
  touchIrq = false;
  tLastRead = now;

  uint8_t gesture = 0, fingers = 0;
  int16_t x = 0, y = 0;
  if (!touchRead(gesture, fingers, x, y)) {
    if (touching && now - tLastOk > 500) touching = false;   // lost the chip mid-touch
    return;
  }
  tLastOk = now;
  touchOk = true;

  if (fingers > 0) {
    if (!touching) { touching = true; tStartX = x; tStartY = y; tStartMs = now; }
    tLastX = x; tLastY = y;
    return;
  }

  // finger lifted (or the chip only reported a finished gesture)
  int16_t sx = touching ? tStartX : x, sy = touching ? tStartY : y;
  int16_t ex = touching ? tLastX : x, ey = touching ? tLastY : y;
  bool hadTouch = touching;
  touching = false;

  int16_t dx = ex - sx, dy = ey - sy;
  uint8_t g = G_NONE;
  if (abs(dx) > 50 && abs(dx) > abs(dy)) g = dx < 0 ? G_LEFT : G_RIGHT;
  else if (abs(dy) > 50) g = dy < 0 ? G_UP : G_DOWN;
  else if (gesture == 0x03) g = G_LEFT;            // chip gesture codes as a fallback
  else if (gesture == 0x04) g = G_RIGHT;
  else if (gesture == 0x01) g = G_UP;
  else if (gesture == 0x02) g = G_DOWN;
  else if (hadTouch && abs(dx) < 25 && abs(dy) < 25 && now - tStartMs >= LONG_PRESS_MS) g = G_LONG;   // held still
  else if (hadTouch || gesture == 0x05) g = G_TAP;

  if (g != G_NONE) touchEvent(g, sx, sy);
}
