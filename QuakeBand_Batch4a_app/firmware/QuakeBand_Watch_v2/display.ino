// =====================================================================
// ST7789V2 240x280 display. Every frame is drawn into a 240x40 RAM strip,
// sent to the LCD, then the next strip (7 strips per frame). No flicker and
// only 19 KB of RAM. All drawing below uses screen coordinates; the helpers
// shift them into the current strip (OY = strip top) and skip what is outside.
// =====================================================================
#include <Fonts/FreeSans9pt7b.h>
#include <Fonts/FreeSans12pt7b.h>
#include <Fonts/FreeSansBold9pt7b.h>
#include <Fonts/FreeSansBold12pt7b.h>
#include <Fonts/FreeSansBold18pt7b.h>
#include <Fonts/FreeSansBold24pt7b.h>

int16_t  OY = 0;
DateTime frameTime((uint32_t)0);
bool     backlightPending = false;
uint32_t bootUntil = 0;
const char* bootMsg = nullptr;

enum Align : uint8_t { AL_LEFT = 0, AL_CENTER = 1, AL_RIGHT = 2 };

// Touch targets (shared by drawing and tap handling)
const Rect BTN_CANCEL   = { 40, 222, 160, 44 };
const Rect BTN_LEFT     = { 20, 200, 96, 48 };
const Rect BTN_RIGHT    = { 124, 200, 96, 48 };
const Rect BTN_SNOOZE   = { 40, 140, 160, 44 };
const Rect BTN_DISMISS  = { 40, 196, 160, 44 };
const Rect BTN_ALARM_ON = { 40, 210, 160, 44 };
const Rect BTN_H_UP     = { 30, 52, 84, 38 };
const Rect BTN_M_UP     = { 136, 52, 84, 38 };
const Rect BTN_H_DOWN   = { 30, 166, 84, 38 };
const Rect BTN_M_DOWN   = { 136, 166, 84, 38 };
const Rect TILE_HR      = { 16, 190, 100, 60 };
const Rect TILE_STEPS   = { 124, 190, 100, 60 };
const uint16_t TIMER_PRESETS[4] = { 1, 3, 5, 10 };   // minutes
Rect chipRect(uint8_t i) { Rect r = { (int16_t)(12 + i * 56), 140, 48, 36 }; return r; }

// ---------------------------------------------------------------------
// Drawing helpers (screen coordinates)
// ---------------------------------------------------------------------
bool visible(int16_t y, int16_t h) { return y + h >= OY && y <= OY + STRIP_H; }

void fillR(int16_t x, int16_t y, int16_t w, int16_t h, uint16_t c) {
  if (visible(y, h)) strip.fillRect(x, y - OY, w, h, c);
}
void fillRR(int16_t x, int16_t y, int16_t w, int16_t h, int16_t r, uint16_t c) {
  if (visible(y, h)) strip.fillRoundRect(x, y - OY, w, h, r, c);
}
void drawRR(int16_t x, int16_t y, int16_t w, int16_t h, int16_t r, uint16_t c) {
  if (visible(y, h)) strip.drawRoundRect(x, y - OY, w, h, r, c);
}
void fillC(int16_t x, int16_t y, int16_t r, uint16_t c) {
  if (visible(y - r, 2 * r)) strip.fillCircle(x, y - OY, r, c);
}
void fillTri(int16_t x0, int16_t y0, int16_t x1, int16_t y1, int16_t x2, int16_t y2, uint16_t c) {
  int16_t top = y0, bot = y0;
  if (y1 < top) top = y1;
  if (y2 < top) top = y2;
  if (y1 > bot) bot = y1;
  if (y2 > bot) bot = y2;
  if (visible(top, bot - top)) strip.fillTriangle(x0, y0 - OY, x1, y1 - OY, x2, y2 - OY, c);
}

// y is the text baseline for the FreeSans fonts
void text(const char* s, int16_t x, int16_t y, const GFXfont* f, uint16_t c, uint8_t align) {
  strip.setFont(f);
  strip.setTextWrap(false);
  strip.setTextSize(1);
  strip.setTextColor(c);
  int16_t x1, y1;
  uint16_t w, h;
  strip.getTextBounds(s, 0, 0, &x1, &y1, &w, &h);
  if (!visible(y + y1, h)) return;
  int16_t cx = (align == AL_LEFT) ? x - x1 : (align == AL_CENTER) ? x - (int16_t)w / 2 - x1 : x - (int16_t)w - x1;
  strip.setCursor(cx, y - OY);
  strip.print(s);
}

void button(const Rect& r, const char* label, uint16_t bg, uint16_t fg) {
  fillRR(r.x, r.y, r.w, r.h, 14, bg);
  text(label, r.x + r.w / 2, r.y + r.h / 2 + 6, &FreeSansBold12pt7b, fg, AL_CENTER);
}

// Seven-segment digits: crisp at any size, like a real digital watch
const uint8_t SEG[10] = { 0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F };   // bits a..g
const uint16_t C_SEG_OFF = RGB565(16, 17, 21);

void segDigit(int16_t x, int16_t y, int16_t w, int16_t h, int16_t t, int8_t d, uint16_t on) {
  uint8_t m = (d < 0 || d > 9) ? 0 : SEG[d];
  const int16_t g = 2, hh = h / 2, r = t / 2;
  const int16_t hw = w - 2 * t - 2 * g, vh = hh - t / 2 - 2 * g;
  fillRR(x + t + g, y,              hw, t, r, (m & 0x01) ? on : C_SEG_OFF);   // a
  fillRR(x + w - t, y + t / 2 + g,  t, vh, r, (m & 0x02) ? on : C_SEG_OFF);   // b
  fillRR(x + w - t, y + hh + g,     t, vh, r, (m & 0x04) ? on : C_SEG_OFF);   // c
  fillRR(x + t + g, y + h - t,      hw, t, r, (m & 0x08) ? on : C_SEG_OFF);   // d
  fillRR(x,         y + hh + g,     t, vh, r, (m & 0x10) ? on : C_SEG_OFF);   // e
  fillRR(x,         y + t / 2 + g,  t, vh, r, (m & 0x20) ? on : C_SEG_OFF);   // f
  fillRR(x + t + g, y + hh - t / 2, hw, t, r, (m & 0x40) ? on : C_SEG_OFF);   // g
}

void segColon(int16_t cx, int16_t y, int16_t h, int16_t t, uint16_t c) {
  fillRR(cx - t / 2, y + h * 3 / 10, t, t, t / 3, c);
  fillRR(cx - t / 2, y + h * 6 / 10, t, t, t / 3, c);
}

// Four digits with a colon: x0 = left edge, w = digit width, gap between digits
void segClock(int16_t x0, int16_t y, int16_t w, int16_t h, int16_t t, int16_t gap, int8_t a, int8_t b,
              int8_t c, int8_t d, bool colon, uint16_t col) {
  int16_t colonW = t + 2 * gap;
  segDigit(x0, y, w, h, t, a, col);
  segDigit(x0 + w + gap, y, w, h, t, b, col);
  if (colon) segColon(x0 + 2 * w + gap + colonW / 2 + gap / 2, y, h, t, col);
  segDigit(x0 + 2 * w + 2 * gap + colonW, y, w, h, t, c, col);
  segDigit(x0 + 3 * w + 3 * gap + colonW, y, w, h, t, d, col);
}
int16_t segClockWidth(int16_t w, int16_t t, int16_t gap) { return 4 * w + 3 * gap + t + 2 * gap; }

void ringArc(int16_t cx, int16_t cy, int16_t R, int16_t t, float frac, uint16_t c) {
  if (frac <= 0) return;
  if (frac > 1) frac = 1;
  if (!visible(cy - R - t, 2 * (R + t))) return;
  int16_t n = (int16_t)(frac * 180.0f);
  for (int16_t i = 0; i <= n; i++) {
    float a = -1.5707963f + i * 0.0349066f;    // 2 degrees per dot, starting at 12 o'clock
    fillC(cx + (int16_t)(R * cosf(a)), cy + (int16_t)(R * sinf(a)), t / 2, c);
  }
}

void heartIcon(int16_t cx, int16_t cy, int16_t s, uint16_t c) {
  int16_t r = s / 2;
  fillC(cx - r, cy - r / 2, r, c);
  fillC(cx + r, cy - r / 2, r, c);
  fillTri(cx - 2 * r, cy - r / 4, cx + 2 * r, cy - r / 4, cx, cy + (r * 8) / 5, c);
}

void batteryIcon(int16_t xr, int16_t y) {      // xr = right edge
  char b[8];
  if (batteryPct == 255) { text("USB", xr, y + 11, &FreeSansBold9pt7b, C_MUTED, AL_RIGHT); return; }
  uint16_t col = batteryPct < 20 ? C_REDTXT : C_INK;
  fillR(xr - 3, y + 3, 3, 6, col);
  drawRR(xr - 27, y, 24, 12, 3, col);
  fillR(xr - 25, y + 2, (20 * batteryPct) / 100, 8, col);
  snprintf(b, sizeof(b), "%u%%", batteryPct);
  text(b, xr - 32, y + 11, &FreeSansBold9pt7b, col, AL_RIGHT);
}

void title(const char* s) { text(s, 120, 40, &FreeSansBold12pt7b, C_INK, AL_CENTER); }

void thousands(char* out, size_t n, uint32_t v) {
  if (v >= 1000000UL) snprintf(out, n, "%lu,%03lu,%03lu", (unsigned long)(v / 1000000UL), (unsigned long)(v / 1000UL % 1000UL), (unsigned long)(v % 1000UL));
  else if (v >= 1000UL) snprintf(out, n, "%lu,%03lu", (unsigned long)(v / 1000UL), (unsigned long)(v % 1000UL));
  else snprintf(out, n, "%lu", (unsigned long)v);
}

uint8_t displayHour(uint8_t h) {
  if (cfg.clock24) return h;
  uint8_t h12 = h % 12;
  return h12 == 0 ? 12 : h12;
}

// ---------------------------------------------------------------------
// Screens
// ---------------------------------------------------------------------
void drawBootScreen() {
  char b[32];
  text("QuakeBand", 120, 110, &FreeSansBold18pt7b, C_RED, AL_CENTER);
  snprintf(b, sizeof(b), "Watch v%s", QB_FW_VERSION);
  text(b, 120, 136, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  if (bootMsg) { text(bootMsg, 120, 180, &FreeSans9pt7b, C_INK, AL_CENTER); return; }
  snprintf(b, sizeof(b), "Touch %s   Accel %s", touchOk ? "OK" : "--", adxlOk ? "OK" : "--");
  text(b, 120, 176, &FreeSans9pt7b, C_INK, AL_CENTER);
  snprintf(b, sizeof(b), "Pulse %s   Clock %s", maxOk ? "OK" : "--", rtcOk ? "OK" : "--");
  text(b, 120, 198, &FreeSans9pt7b, C_INK, AL_CENTER);
  text(bleName, 120, 230, &FreeSans9pt7b, C_MUTED, AL_CENTER);
}

void drawFaceDigital() {
  char b[24];
  text("QuakeBand", 30, 36, &FreeSans9pt7b, C_REDTXT, AL_LEFT);
  batteryIcon(210, 25);

  if (rtcOk) {
    const DateTime& t = frameTime;
    uint8_t h = displayHour(t.hour());
    const int16_t w = 42, hgt = 78, th = 10, gap = 6;
    int16_t x0 = (LCD_W - segClockWidth(w, th, gap)) / 2;
    segClock(x0, 68, w, hgt, th, gap, h >= 10 ? h / 10 : -1, h % 10, t.minute() / 10, t.minute() % 10,
             (t.second() % 2) == 0, C_INK);
    if (!cfg.clock24) text(t.hour() < 12 ? "AM" : "PM", 224, 60, &FreeSansBold9pt7b, C_MUTED, AL_RIGHT);
    snprintf(b, sizeof(b), "%s, %u %s", DOW[t.dayOfTheWeek()], t.day(), MON[(t.month() + 11) % 12]);
    text(b, 120, 176, &FreeSans12pt7b, C_MUTED, AL_CENTER);
  } else {
    text("Clock not found", 120, 120, &FreeSansBold12pt7b, C_REDTXT, AL_CENTER);
  }

  // tiles
  fillRR(TILE_HR.x, TILE_HR.y, TILE_HR.w, TILE_HR.h, 14, C_SURF);
  fillRR(TILE_STEPS.x, TILE_STEPS.y, TILE_STEPS.w, TILE_STEPS.h, 14, C_SURF);
  heartIcon(TILE_HR.x + 80, TILE_HR.y + 38, 12, beatRecent() ? C_RED : C_REDTXT);
  text("Pulse", TILE_HR.x + 14, TILE_HR.y + 25, &FreeSans9pt7b, C_MUTED, AL_LEFT);
  if (hr) snprintf(b, sizeof(b), "%u", hr); else snprintf(b, sizeof(b), "--");
  text(b, TILE_HR.x + 14, TILE_HR.y + 50, &FreeSansBold12pt7b, C_INK, AL_LEFT);
#if ENABLE_STEPS
  text("Steps", TILE_STEPS.x + 14, TILE_STEPS.y + 25, &FreeSans9pt7b, C_MUTED, AL_LEFT);
  thousands(b, sizeof(b), steps);
  text(b, TILE_STEPS.x + 14, TILE_STEPS.y + 50, &FreeSansBold12pt7b, C_INK, AL_LEFT);
#endif
  fillTri(112, 270, 128, 270, 120, 262, C_LINE);   // hint: swipe up for apps
}

// ---------------------------------------------------------------------
// v2.2 watch faces: analog and minimal (digital is drawFaceDigital above)
// ---------------------------------------------------------------------
// A thick straight line as two triangles (the canvas only draws 1 px lines).
void thickLine(float x0, float y0, float x1, float y1, float w, uint16_t c) {
  float dx = x1 - x0, dy = y1 - y0, len = sqrtf(dx * dx + dy * dy);
  if (len < 1) return;
  float nx = -dy / len * w / 2, ny = dx / len * w / 2;
  fillTri((int16_t)(x0 + nx), (int16_t)(y0 + ny), (int16_t)(x0 - nx), (int16_t)(y0 - ny), (int16_t)(x1 + nx), (int16_t)(y1 + ny), c);
  fillTri((int16_t)(x0 - nx), (int16_t)(y0 - ny), (int16_t)(x1 - nx), (int16_t)(y1 - ny), (int16_t)(x1 + nx), (int16_t)(y1 + ny), c);
}

void hand(int16_t cx, int16_t cy, float turns, int16_t len, int16_t tail, float w, uint16_t c) {
  float a = turns * 6.2831853f - 1.5707963f;      // 0 turns = 12 o'clock
  float ca = cosf(a), sa = sinf(a);
  thickLine(cx - ca * tail, cy - sa * tail, cx + ca * len, cy + sa * len, w, c);
}

void drawFaceAnalog() {
  char b[24];
  const int16_t cx = 120, cy = 130, R = 96;
  batteryIcon(210, 14);
  for (uint8_t i = 0; i < 60; i++) {
    float a = i * 0.10471976f;                     // 6 degrees per minute mark
    bool hourMark = (i % 5) == 0, quarter = (i % 15) == 0;
    int16_t inner = quarter ? R - 16 : hourMark ? R - 11 : R - 4;
    thickLine(cx + sinf(a) * inner, cy - cosf(a) * inner, cx + sinf(a) * R, cy - cosf(a) * R,
              quarter ? 4 : hourMark ? 3 : 1, hourMark ? C_INK : C_LINE);
  }
  if (rtcOk) {
    const DateTime& t = frameTime;
    snprintf(b, sizeof(b), "%s %u", DOW[t.dayOfTheWeek()], t.day());
    text(b, cx, cy + 46, &FreeSansBold9pt7b, C_MUTED, AL_CENTER);
    float fSec = t.second() / 60.0f;
    float fMin = (t.minute() + fSec) / 60.0f;
    float fHour = ((t.hour() % 12) + fMin) / 12.0f;
    hand(cx, cy, fHour, 50, 10, 7, C_INK);
    hand(cx, cy, fMin, 76, 12, 4, C_INK);
    hand(cx, cy, fSec, 84, 18, 2, C_RED);
    fillC(cx, cy, 6, C_RED);
    fillC(cx, cy, 2, C_BG);
  } else {
    text("Clock not found", cx, cy, &FreeSansBold12pt7b, C_REDTXT, AL_CENTER);
  }
  fillTri(112, 270, 128, 270, 120, 262, C_LINE);   // hint: swipe up for apps
}

void drawFaceMinimal() {
  char b[24];
  batteryIcon(210, 14);
  if (rtcOk) {
    const DateTime& t = frameTime;
    uint8_t h = displayHour(t.hour());
    const int16_t w = 46, hgt = 104, th = 6, gap = 6;   // thin, tall digits
    int16_t x0 = (LCD_W - segClockWidth(w, th, gap)) / 2;
    segClock(x0, 74, w, hgt, th, gap, h >= 10 ? h / 10 : -1, h % 10, t.minute() / 10, t.minute() % 10, true, C_INK);
    if (!cfg.clock24) text(t.hour() < 12 ? "AM" : "PM", 224, 66, &FreeSansBold9pt7b, C_MUTED, AL_RIGHT);
    snprintf(b, sizeof(b), "%s, %u %s", DOW[t.dayOfTheWeek()], t.day(), MON[(t.month() + 11) % 12]);
    text(b, 120, 214, &FreeSans12pt7b, C_MUTED, AL_CENTER);
  } else {
    text("Clock not found", 120, 130, &FreeSansBold12pt7b, C_REDTXT, AL_CENTER);
  }
  fillTri(112, 270, 128, 270, 120, 262, C_LINE);   // hint: swipe up for apps
}

void drawFace() {
  if (cfg.faceStyle == FACE_ANALOG)       drawFaceAnalog();
  else if (cfg.faceStyle == FACE_MINIMAL) drawFaceMinimal();
  else                                    drawFaceDigital();
}

void drawHeart() {
  char b[32];
  title("Heart rate");
  bool beat = beatRecent();
  heartIcon(120, 88, beat ? 30 : 26, beat ? C_RED : C_REDTXT);
  if (!maxOk) {
    text("Pulse sensor", 120, 170, &FreeSansBold12pt7b, C_MUTED, AL_CENTER);
    text("not found", 120, 196, &FreeSansBold12pt7b, C_MUTED, AL_CENTER);
  } else if (hr) {
    snprintf(b, sizeof(b), "%u", hr);
    text(b, 120, 182, &FreeSansBold24pt7b, C_INK, AL_CENTER);
    text("bpm", 120, 206, &FreeSans12pt7b, C_MUTED, AL_CENTER);
  } else {
    text("--", 120, 182, &FreeSansBold24pt7b, C_LINE, AL_CENTER);
    text(lastIR < FINGER_IR_MIN ? "Wear the watch snugly" : "Measuring...", 120, 206, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  }
  if (cfg.hrLow) snprintf(b, sizeof(b), "Today  %u - %u bpm", cfg.hrLow, cfg.hrHigh);
  else snprintf(b, sizeof(b), "Today  --");
  text(b, 120, 234, &FreeSans9pt7b, C_INK, AL_CENTER);
  text("Not a medical reading", 120, 252, &FreeSans9pt7b, C_LINE, AL_CENTER);
}

void drawSteps() {
  char b[32], n[16];
  title("Steps");
  float frac = cfg.stepGoal ? (float)steps / cfg.stepGoal : 0;
  ringArc(120, 142, 76, 14, 1.0f, C_SURF);
  ringArc(120, 142, 76, 14, frac, frac >= 1.0f ? C_GREEN : C_RED);
  thousands(n, sizeof(n), steps);
  text(n, 120, 148, &FreeSansBold18pt7b, C_INK, AL_CENTER);
  char g[16];
  thousands(g, sizeof(g), cfg.stepGoal);
  snprintf(b, sizeof(b), "of %s", g);
  text(b, 120, 172, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  uint32_t m = steps * 7 / 10;                  // about 0.7 m per step
  snprintf(b, sizeof(b), "About %lu.%lu km", (unsigned long)(m / 1000), (unsigned long)(m % 1000 / 100));
  text(b, 120, 248, &FreeSans9pt7b, C_MUTED, AL_CENTER);
}

void drawStopwatch() {
  char b[16];
  title("Stopwatch");
  uint32_t ms = stopwatchMs();
  uint32_t totalS = ms / 1000;
  uint8_t mm = (totalS / 60) % 100, ss = totalS % 60;
  const int16_t w = 36, h = 66, th = 9, gap = 5;
  segClock((LCD_W - segClockWidth(w, th, gap)) / 2, 70, w, h, th, gap, mm / 10, mm % 10, ss / 10, ss % 10, true,
           swRunning ? C_INK : C_MUTED);
  snprintf(b, sizeof(b), ".%02lu", (unsigned long)((ms % 1000) / 10));
  text(b, 120, 180, &FreeSansBold18pt7b, swRunning ? C_INK : C_MUTED, AL_CENTER);
  button(BTN_LEFT, swRunning ? "Pause" : "Start", swRunning ? C_RAISE : C_RED, C_INK);
  button(BTN_RIGHT, "Reset", C_RAISE, C_INK);
}

void drawTimer() {
  char b[8];
  title("Timer");
  uint32_t left = timerRemaining();
  uint32_t s = (left + 999) / 1000;
  uint8_t mm = (s / 60) % 100, ss = s % 60;
  const int16_t w = 36, h = 66, th = 9, gap = 5;
  segClock((LCD_W - segClockWidth(w, th, gap)) / 2, 60, w, h, th, gap, mm / 10, mm % 10, ss / 10, ss % 10, true,
           timerRunning ? C_INK : C_MUTED);
  for (uint8_t i = 0; i < 4; i++) {
    Rect r = chipRect(i);
    bool sel = !timerRunning && timerSetMs == TIMER_PRESETS[i] * 60000UL;
    fillRR(r.x, r.y, r.w, r.h, 12, sel ? C_REDBG : C_SURF);
    if (sel) drawRR(r.x, r.y, r.w, r.h, 12, C_RED);
    snprintf(b, sizeof(b), "%um", TIMER_PRESETS[i]);
    text(b, r.x + r.w / 2, r.y + 24, &FreeSansBold9pt7b, timerRunning ? C_LINE : C_INK, AL_CENTER);
  }
  button(BTN_LEFT, timerRunning ? "Pause" : "Start", timerRunning ? C_RAISE : C_RED, C_INK);
  button(BTN_RIGHT, "Reset", C_RAISE, C_INK);
}

void arrow(const Rect& r, bool up) {
  fillRR(r.x, r.y, r.w, r.h, 12, C_SURF);
  int16_t cx = r.x + r.w / 2, cy = r.y + r.h / 2;
  if (up) fillTri(cx - 10, cy + 5, cx + 10, cy + 5, cx, cy - 7, C_INK);
  else    fillTri(cx - 10, cy - 5, cx + 10, cy - 5, cx, cy + 7, C_INK);
}

void drawAlarm() {
  title("Alarm");
  arrow(BTN_H_UP, true);  arrow(BTN_M_UP, true);
  arrow(BTN_H_DOWN, false); arrow(BTN_M_DOWN, false);
  uint8_t h = displayHour(cfg.alarmH);
  const int16_t w = 36, hh = 62, th = 9, gap = 6;
  segClock(34, 98, w, hh, th, gap, h / 10, h % 10, cfg.alarmM / 10, cfg.alarmM % 10, true, cfg.alarmOn ? C_INK : C_MUTED);
  if (!cfg.clock24) text(cfg.alarmH < 12 ? "AM" : "PM", 226, 96, &FreeSansBold9pt7b, C_MUTED, AL_RIGHT);
  button(BTN_ALARM_ON, cfg.alarmOn ? "Alarm ON" : "Alarm OFF", cfg.alarmOn ? C_REDBG : C_RAISE, cfg.alarmOn ? C_REDTXT : C_MUTED);
}

void drawInfo() {
  char b[40];
  title("Watch info");
  text("Pair code", 120, 70, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  text(bleName + 13, 120, 102, &FreeSansBold18pt7b, C_INK, AL_CENTER);
  text("Watch ID", 120, 128, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  text(bleName, 120, 148, &FreeSans9pt7b, C_INK, AL_CENTER);
  snprintf(b, sizeof(b), "Touch %s   Accel %s", touchOk ? "OK" : "--", adxlOk ? "OK" : "--");
  text(b, 120, 178, &FreeSans9pt7b, C_INK, AL_CENTER);
  snprintf(b, sizeof(b), "Pulse %s   Clock %s", maxOk ? "OK" : "--", rtcOk ? "OK" : "--");
  text(b, 120, 200, &FreeSans9pt7b, C_INK, AL_CENTER);
  if (batteryPct == 255) snprintf(b, sizeof(b), "Battery --   v%s", QB_FW_VERSION);
  else snprintf(b, sizeof(b), "Battery %u%%   v%s", batteryPct, QB_FW_VERSION);
  text(b, 120, 222, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  text("Hold button 3 s for SOS", 120, 246, &FreeSans9pt7b, C_REDTXT, AL_CENTER);
}

// ---------------------------------------------------------------------
// v2.1 smartwatch screens: Apps, Controls, Settings, Flashlight
// ---------------------------------------------------------------------
struct AppItem { uint8_t page; const char* label; uint16_t color; };
const AppItem APPS[] = {
  { PG_HEART,     "Heart",      C_RED },
#if ENABLE_STEPS
  { PG_STEPS,     "Steps",      C_GREEN },
#endif
  { PG_STOPWATCH, "Stopwatch",  C_AMBER },
  { PG_TIMER,     "Timer",      C_AMBER },
  { PG_ALARM,     "Alarm",      C_AMBER },
  { PG_FLASH,     "Flashlight", C_INK },
  { PG_SETTINGS,  "Settings",   C_MUTED },
  { PG_INFO,      "Watch info", C_MUTED },
};
const uint8_t APP_COUNT = sizeof(APPS) / sizeof(APPS[0]);
Rect appRect(uint8_t i) { Rect r = { (int16_t)(12 + (i % 2) * 112), (int16_t)(52 + (i / 2) * 52), 104, 46 }; return r; }

const Rect PNL_BR_DOWN = { 16, 116, 56, 44 };
const Rect PNL_BR_UP   = { 168, 116, 56, 44 };
const Rect PNL_FLASH   = { 16, 176, 100, 48 };
const Rect PNL_VIBE    = { 124, 176, 100, 48 };

const uint8_t SET_ROWS = 6;
Rect settingRow(uint8_t i) { Rect r = { 12, (int16_t)(50 + i * 36), 216, 32 }; return r; }

void buttonSm(const Rect& r, const char* label, uint16_t bg, uint16_t fg) {
  fillRR(r.x, r.y, r.w, r.h, 12, bg);
  text(label, r.x + r.w / 2, r.y + r.h / 2 + 6, &FreeSansBold9pt7b, fg, AL_CENTER);
}

void drawApps() {
  title("Apps");
  for (uint8_t i = 0; i < APP_COUNT; i++) {
    Rect r = appRect(i);
    fillRR(r.x, r.y, r.w, r.h, 12, C_SURF);
    text(APPS[i].label, r.x + r.w / 2, r.y + 27, &FreeSansBold9pt7b, C_INK, AL_CENTER);
    fillRR(r.x + 32, r.y + 37, 40, 3, 1, APPS[i].color);
  }
}

void drawPanel() {
  char b[32];
  title("Controls");
  if (batteryPct == 255) snprintf(b, sizeof(b), "On USB power");
  else snprintf(b, sizeof(b), "Battery %u%%", batteryPct);
  text(b, 120, 68, &FreeSansBold12pt7b, batteryPct != 255 && batteryPct < 20 ? C_REDTXT : C_INK, AL_CENTER);
  text("SOS ready: hold button 3 s", 120, 90, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  text("Brightness", 120, 110, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  buttonSm(PNL_BR_DOWN, "-", C_RAISE, C_INK);
  buttonSm(PNL_BR_UP, "+", C_RAISE, C_INK);
  for (uint8_t i = 0; i < 3; i++) fillRR(84 + i * 26, 128, 20, 20, 5, i <= cfg.brightness ? C_INK : C_LINE);
  buttonSm(PNL_FLASH, "Flashlight", C_RAISE, C_INK);
  buttonSm(PNL_VIBE, cfg.tapVibe ? "Vibrate On" : "Vibrate Off", cfg.tapVibe ? C_REDBG : C_RAISE, cfg.tapVibe ? C_REDTXT : C_MUTED);
  text("Swipe up to close", 120, 254, &FreeSans9pt7b, C_LINE, AL_CENTER);
}

void drawSettings() {
  static const char* LABELS[SET_ROWS] = { "Brightness", "Screen off", "Raise to wake", "Clock", "Step goal", "Tap vibration" };
  static const char* BRIGHT[3] = { "Low", "Medium", "High" };
  char v[16];
  title("Settings");
  for (uint8_t i = 0; i < SET_ROWS; i++) {
    Rect r = settingRow(i);
    fillRR(r.x, r.y, r.w, r.h, 10, C_SURF);
    text(LABELS[i], r.x + 12, r.y + 21, &FreeSans9pt7b, C_INK, AL_LEFT);
    switch (i) {
      case 0: snprintf(v, sizeof(v), "%s", BRIGHT[cfg.brightness < 3 ? cfg.brightness : 1]); break;
      case 1: snprintf(v, sizeof(v), "%u s", TIMEOUT_S[cfg.timeoutIdx < 4 ? cfg.timeoutIdx : 1]); break;
      case 2: snprintf(v, sizeof(v), "%s", cfg.raiseWake ? "On" : "Off"); break;
      case 3: snprintf(v, sizeof(v), "%s", cfg.clock24 ? "24-hour" : "12-hour"); break;
      case 4: thousands(v, sizeof(v), cfg.stepGoal); break;
      default: snprintf(v, sizeof(v), "%s", cfg.tapVibe ? "On" : "Off"); break;
    }
    text(v, r.x + r.w - 12, r.y + 21, &FreeSansBold9pt7b, C_REDTXT, AL_RIGHT);
  }
}

void drawFlash() {
  text("Tap to turn off", 120, 250, &FreeSans9pt7b, RGB565(110, 110, 110), AL_CENTER);
}

// ---------------------------------------------------------------------
// v2.2: watch face picker (long press the face) and widget cards (swipe on the face)
// ---------------------------------------------------------------------
Rect faceRow(uint8_t i) { Rect r = { 16, (int16_t)(58 + i * 64), 208, 56 }; return r; }

void drawFaces() {
  static const char* NAMES[FACE_COUNT] = { "Digital", "Analog", "Minimal" };
  static const char* NOTES[FACE_COUNT] = { "Time, date, pulse, steps", "Clock hands and date", "Large time and date" };
  title("Watch face");
  for (uint8_t i = 0; i < FACE_COUNT; i++) {
    Rect r = faceRow(i);
    bool sel = cfg.faceStyle == i;
    fillRR(r.x, r.y, r.w, r.h, 14, sel ? C_REDBG : C_SURF);
    if (sel) drawRR(r.x, r.y, r.w, r.h, 14, C_RED);
    text(NAMES[i], r.x + 16, r.y + 24, &FreeSansBold12pt7b, sel ? C_REDTXT : C_INK, AL_LEFT);
    text(NOTES[i], r.x + 16, r.y + 44, &FreeSans9pt7b, C_MUTED, AL_LEFT);
  }
  text("Tap to choose", 120, 260, &FreeSans9pt7b, C_LINE, AL_CENTER);
}

void widgetDots() {
  for (uint8_t i = 0; i < WIDGET_COUNT; i++) fillC(108 + i * 12, 262, i == widgetIdx ? 4 : 2, i == widgetIdx ? C_RED : C_LINE);
}

void drawWidget() {
  char b[32], n[16];
  fillRR(16, 40, 208, 200, 22, C_SURF);
  if (widgetIdx == 0) {                            // heart rate
    text("Heart rate", 120, 72, &FreeSansBold12pt7b, C_INK, AL_CENTER);
    bool beat = beatRecent();
    heartIcon(120, 108, beat ? 22 : 18, beat ? C_RED : C_REDTXT);
    if (!maxOk) snprintf(b, sizeof(b), "--");
    else if (hr) snprintf(b, sizeof(b), "%u", hr);
    else snprintf(b, sizeof(b), "--");
    text(b, 120, 182, &FreeSansBold24pt7b, hr ? C_INK : C_LINE, AL_CENTER);
    text("bpm", 120, 204, &FreeSans9pt7b, C_MUTED, AL_CENTER);
    text("Not a medical reading", 120, 226, &FreeSans9pt7b, C_LINE, AL_CENTER);
  } else if (widgetIdx == 1) {                     // steps
    text("Steps", 120, 72, &FreeSansBold12pt7b, C_INK, AL_CENTER);
    float frac = cfg.stepGoal ? (float)steps / cfg.stepGoal : 0;
    ringArc(120, 146, 52, 10, 1.0f, C_RAISE);
    ringArc(120, 146, 52, 10, frac, frac >= 1.0f ? C_GREEN : C_RED);
    thousands(n, sizeof(n), steps);
    text(n, 120, 154, &FreeSansBold12pt7b, C_INK, AL_CENTER);
    thousands(b, sizeof(b), cfg.stepGoal);
    char g[24];
    snprintf(g, sizeof(g), "Goal %s", b);
    text(g, 120, 226, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  } else {                                         // battery
    text("Battery", 120, 72, &FreeSansBold12pt7b, C_INK, AL_CENTER);
    if (batteryPct == 255) {
      text("USB", 120, 150, &FreeSansBold24pt7b, C_INK, AL_CENTER);
      text("On USB power", 120, 180, &FreeSans9pt7b, C_MUTED, AL_CENTER);
    } else {
      uint16_t col = batteryPct < 20 ? C_REDTXT : C_INK;
      snprintf(b, sizeof(b), "%u%%", batteryPct);
      text(b, 120, 150, &FreeSansBold24pt7b, col, AL_CENTER);
      fillRR(60, 166, 120, 14, 5, C_RAISE);
      fillRR(60, 166, (int16_t)(120 * batteryPct / 100), 14, 5, batteryPct < 20 ? C_RED : C_GREEN);
    }
    text("SOS ready: hold button 3 s", 120, 214, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  }
  widgetDots();
}

void drawPrealert(uint32_t now) {
  char b[24];
  uint32_t el = now - prealertStart;
  if (el > prealertLen) el = prealertLen;
  uint32_t left = (prealertLen - el + 999) / 1000;
  ringArc(120, 112, 70, 12, 1.0f, C_REDBG);
  ringArc(120, 112, 70, 12, 1.0f - (float)el / prealertLen, C_RED);
  text("SOS in", 120, 88, &FreeSans9pt7b, C_MUTED, AL_CENTER);
  snprintf(b, sizeof(b), "%lu", (unsigned long)left);
  text(b, 120, 132, &FreeSansBold24pt7b, C_INK, AL_CENTER);
  text(reasonText(reason), 120, 210, &FreeSansBold12pt7b, C_REDTXT, AL_CENTER);
  button(BTN_CANCEL, "CANCEL", C_RAISE, C_INK);
}

void drawAlert() {
  char b[32];
  uint16_t fg = C_INK;
  text("SOS ACTIVE", 120, 70, &FreeSansBold18pt7b, fg, AL_CENTER);
  text(reasonText(reason), 120, 104, &FreeSansBold12pt7b, fg, AL_CENTER);
  if (alertStartUnix) {
    DateTime at(alertStartUnix);
    snprintf(b, sizeof(b), "Since %u:%02u:%02u", displayHour(at.hour()), at.minute(), at.second());
    text(b, 120, 136, &FreeSans12pt7b, fg, AL_CENTER);
  }
  text(bleAdvOn ? "Beacon ON" : "Beacon starting", 120, 168, &FreeSansBold12pt7b, fg, AL_CENTER);
  if (hr) snprintf(b, sizeof(b), "Pulse %u bpm", hr); else snprintf(b, sizeof(b), "Pulse --");
  text(b, 120, 194, &FreeSans12pt7b, fg, AL_CENTER);
  text("Hold button 3 s to stop", 120, 242, &FreeSans9pt7b, fg, AL_CENTER);
}

void drawHold(uint32_t now) {
  char b[8];
  uint32_t need = holdForStop ? STOP_HOLD_MS : SOS_HOLD_MS;
  uint32_t held = now - holdStart;
  if (held > need) held = need;
  ringArc(120, 120, 70, 12, 1.0f, C_SURF);
  ringArc(120, 120, 70, 12, (float)held / need, holdForStop ? C_AMBER : C_RED);
  snprintf(b, sizeof(b), "%lu", (unsigned long)((need - held + 999) / 1000));
  text(b, 120, 138, &FreeSansBold24pt7b, C_INK, AL_CENTER);
  text(holdForStop ? "Keep holding to stop SOS" : "Keep holding for SOS", 120, 226, &FreeSansBold9pt7b, C_INK, AL_CENTER);
  text("Release to cancel", 120, 248, &FreeSans9pt7b, C_MUTED, AL_CENTER);
}

void drawRing() {
  char b[16];
  if (ringKind == RING_ALARM) {
    text("Alarm", 120, 52, &FreeSans12pt7b, C_MUTED, AL_CENTER);
    snprintf(b, sizeof(b), "%u:%02u", displayHour(cfg.alarmH), cfg.alarmM);
    text(b, 120, 112, &FreeSansBold24pt7b, C_INK, AL_CENTER);
    button(BTN_SNOOZE, "Snooze 5m", C_RAISE, C_INK);
  } else {
    text("Timer", 120, 52, &FreeSans12pt7b, C_MUTED, AL_CENTER);
    text("Time's up!", 120, 112, &FreeSansBold18pt7b, C_INK, AL_CENTER);
  }
  button(BTN_DISMISS, "Dismiss", C_RED, C_INK);
}

uint16_t sceneBackground(uint32_t now) {
  if (millis() < bootUntil) return C_BG;
  if (state == ST_ALERT && overlay != OV_HOLD) return ((now / 500) % 2 == 0) ? C_RED : C_REDBG;
  if (state == ST_STANDBY && overlay == OV_NONE && page == PG_FLASH) return 0xFFFF;
  return C_BG;
}

void drawScene(uint32_t now) {
  if (millis() < bootUntil)                  drawBootScreen();
  else if (state == ST_PREALERT)             drawPrealert(now);
  else if (overlay == OV_HOLD)               drawHold(now);
  else if (state == ST_ALERT)                drawAlert();
  else if (overlay == OV_RING)               drawRing();
  else switch (page) {
    case PG_HEART:     drawHeart();     break;
    case PG_STEPS:     drawSteps();     break;
    case PG_STOPWATCH: drawStopwatch(); break;
    case PG_TIMER:     drawTimer();     break;
    case PG_ALARM:     drawAlarm();     break;
    case PG_INFO:      drawInfo();      break;
    case PG_APPS:      drawApps();      break;
    case PG_PANEL:     drawPanel();     break;
    case PG_SETTINGS:  drawSettings();  break;
    case PG_FLASH:     drawFlash();     break;
    case PG_FACES:     drawFaces();     break;
    case PG_WIDGET:    drawWidget();    break;
    default:           drawFace();      break;
  }
}

// Draw the strips that cover rows y0..y1
void renderRange(int16_t y0, int16_t y1, uint32_t now) {
  if (rtcOk) frameTime = rtc.now();              // one RTC read per frame
  uint16_t bg = sceneBackground(now);
  for (int16_t oy = (y0 / STRIP_H) * STRIP_H; oy < y1 && oy < LCD_H; oy += STRIP_H) {
    OY = oy;
    strip.fillScreen(bg);
    drawScene(now);
    tft.drawRGBBitmap(0, oy, strip.getBuffer(), LCD_W, STRIP_H);
  }
}

// ---------------------------------------------------------------------
// Power
// ---------------------------------------------------------------------
uint8_t backlightValue() {
  if (page == PG_FLASH && state == ST_STANDBY) return 255;   // flashlight: full brightness
  return BRIGHT_LEVELS[cfg.brightness < 3 ? cfg.brightness : 1];
}
void applyBacklight() {
  if (lcdOk && screenOn && !backlightPending) analogWrite(PIN_LCD_BL, backlightValue());
}
uint32_t screenTimeoutMs() { return (uint32_t)TIMEOUT_S[cfg.timeoutIdx < 4 ? cfg.timeoutIdx : 1] * 1000UL; }

void lcdInit() {
  pinMode(PIN_LCD_BL, OUTPUT);
  analogWrite(PIN_LCD_BL, 0);
  if (!strip.getBuffer()) { dbg("Not enough RAM for the frame strip"); return; }
  tft.init(LCD_W, LCD_H, LCD_SPI_MODE);          // pulses RST (also resets the touch chip)
  tft.setSPISpeed(LCD_SPI_HZ);
  tft.setRotation(0);
  tft.fillScreen(C_BG);
  analogWrite(PIN_LCD_BL, LCD_BRIGHTNESS);
  lcdOk = true;                                   // the ST7789 cannot be read back; check the screen
  screenOn = true;
}

void drawBoot(const char* msg) {
  if (!lcdOk) return;
  bootMsg = msg;
  bootUntil = millis() + (msg ? 60000UL : 1500UL);  // the status screen stays 1.5 s, without blocking
  renderRange(0, LCD_H, millis());
}

void wakeScreen() {
  lastInteraction = millis();
  if (screenOn || !lcdOk) return;
  SPI.begin();
  tft.enableSleep(false);
  delay(6);                                       // ST7789 needs 5 ms after sleep-out
  screenOn = true;
  needFull = true;
  backlightPending = true;                        // light up after the first frame is drawn
}

void sleepScreen() {
  if (!screenOn || !lcdOk) return;
  analogWrite(PIN_LCD_BL, 0);
  tft.enableSleep(true);
  SPI.end();                                      // SPIM3 keeps drawing current while enabled
  screenOn = false;
  page = PG_FACE;                                 // next wake shows the watch face
}

// ---------------------------------------------------------------------
// Frame scheduling
// ---------------------------------------------------------------------
void updateDisplay(uint32_t now) {
  if (!lcdOk) return;

  if (screenOn) {
    bool keepOn = state == ST_PREALERT || overlay != OV_NONE || ringKind != RING_NONE || millis() < bootUntil;
    if (state == ST_ALERT) {
      uint32_t since = max(alertStartMs, lastInteraction);
      if (!keepOn && now - since > ALERT_SCREEN_MS) sleepScreen();
    } else if (!keepOn && now - lastInteraction > screenTimeoutMs()) sleepScreen();
  }
  if (!screenOn) return;

  static uint32_t lastFrame = 0;
  uint32_t period = 1000;
  int16_t y0 = 0, y1 = LCD_H;
  if (state == ST_PREALERT || overlay == OV_HOLD)            period = 100;
  else if (state == ST_ALERT)                                period = 500;
  else if (overlay == OV_NONE && page == PG_STOPWATCH && swRunning) { period = 100; y0 = 60; y1 = 200; }
  else if (overlay == OV_NONE && page == PG_HEART)           { period = 200; y0 = 40; y1 = 240; }
  else if (overlay == OV_NONE && page == PG_FACE)            { period = 500; }   // colon blink + live pulse
  else if (overlay == OV_NONE && page == PG_WIDGET && widgetIdx == 0) { period = 300; }   // live pulse

  if (needFull) { y0 = 0; y1 = LCD_H; }
  else if (now - lastFrame < period) return;

  needFull = false;
  lastFrame = now;
  renderRange(y0, y1, now);
  if (backlightPending) { backlightPending = false; analogWrite(PIN_LCD_BL, backlightValue()); }
}

// ---------------------------------------------------------------------
// Touch handling
// ---------------------------------------------------------------------
void tapFeedback() {
  if (cfg.tapVibe) vibStart(PAT_CLICK, PAT_LEN(PAT_CLICK), false);
  needFull = true;
}

// Navigation (v2.1)
void setPage(uint8_t p) {
  page = (p < PG_COUNT) ? p : PG_FACE;
  needFull = true;
  applyBacklight();                                // flashlight on/off, or the normal level
}
void openPage(uint8_t p, uint8_t from) { backPage = from; setPage(p); }

void pageTap(int16_t x, int16_t y) {
  switch (page) {
    case PG_FACE:
      if (cfg.faceStyle != FACE_DIGITAL) break;     // only the digital face has tiles
      if (inRect(TILE_HR, x, y)) { openPage(PG_HEART, PG_FACE); tapFeedback(); }
#if ENABLE_STEPS
      else if (inRect(TILE_STEPS, x, y)) { openPage(PG_STEPS, PG_FACE); tapFeedback(); }
#endif
      break;
    case PG_FACES:
      for (uint8_t i = 0; i < FACE_COUNT; i++)
        if (inRect(faceRow(i), x, y)) { cfg.faceStyle = i; markDirty(); tapFeedback(); setPage(PG_FACE); return; }
      break;
    case PG_WIDGET:
      if (widgetIdx == 0)      openPage(PG_HEART, PG_WIDGET);
#if ENABLE_STEPS
      else if (widgetIdx == 1) openPage(PG_STEPS, PG_WIDGET);
#endif
      else if (widgetIdx == 2) openPage(PG_PANEL, PG_WIDGET);
      tapFeedback();
      break;
    case PG_APPS:
      for (uint8_t i = 0; i < APP_COUNT; i++)
        if (inRect(appRect(i), x, y)) { openPage(APPS[i].page, PG_APPS); tapFeedback(); return; }
      break;
    case PG_PANEL:
      if (inRect(PNL_BR_DOWN, x, y))    { if (cfg.brightness > 0) cfg.brightness--; markDirty(); applyBacklight(); tapFeedback(); }
      else if (inRect(PNL_BR_UP, x, y)) { if (cfg.brightness < 2) cfg.brightness++; markDirty(); applyBacklight(); tapFeedback(); }
      else if (inRect(PNL_FLASH, x, y)) { openPage(PG_FLASH, PG_PANEL); tapFeedback(); }
      else if (inRect(PNL_VIBE, x, y))  { cfg.tapVibe = !cfg.tapVibe; markDirty(); tapFeedback(); }
      break;
    case PG_SETTINGS:
      for (uint8_t i = 0; i < SET_ROWS; i++) {
        if (!inRect(settingRow(i), x, y)) continue;
        if (i == 0)      { cfg.brightness = (cfg.brightness + 1) % 3; applyBacklight(); }
        else if (i == 1) cfg.timeoutIdx = (cfg.timeoutIdx + 1) % 4;
        else if (i == 2) cfg.raiseWake = !cfg.raiseWake;
        else if (i == 3) cfg.clock24 = !cfg.clock24;
        else if (i == 4) {
          uint8_t k = 0;
          while (k < 4 && GOAL_CHOICES[k] != cfg.stepGoal) k++;
          cfg.stepGoal = GOAL_CHOICES[(k + 1) % 4];  // a custom goal (Serial G command) moves to 4,000
        }
        else cfg.tapVibe = !cfg.tapVibe;
        markDirty();
        tapFeedback();
        break;
      }
      break;
    case PG_STOPWATCH:
      if (inRect(BTN_LEFT, x, y)) { stopwatchToggle(); tapFeedback(); }
      else if (inRect(BTN_RIGHT, x, y)) { stopwatchReset(); tapFeedback(); }
      break;
    case PG_TIMER:
      for (uint8_t i = 0; i < 4; i++)
        if (inRect(chipRect(i), x, y) && !timerRunning) { timerSet(TIMER_PRESETS[i] * 60000UL); tapFeedback(); }
      if (inRect(BTN_LEFT, x, y)) { timerToggle(); tapFeedback(); }
      else if (inRect(BTN_RIGHT, x, y)) { timerReset(); tapFeedback(); }
      break;
    case PG_ALARM:
      if (inRect(BTN_H_UP, x, y))        { cfg.alarmH = (cfg.alarmH + 1) % 24; markDirty(); tapFeedback(); }
      else if (inRect(BTN_H_DOWN, x, y)) { cfg.alarmH = (cfg.alarmH + 23) % 24; markDirty(); tapFeedback(); }
      else if (inRect(BTN_M_UP, x, y))   { cfg.alarmM = (cfg.alarmM + 1) % 60; markDirty(); tapFeedback(); }
      else if (inRect(BTN_M_DOWN, x, y)) { cfg.alarmM = (cfg.alarmM + 59) % 60; markDirty(); tapFeedback(); }
      else if (inRect(BTN_ALARM_ON, x, y)) { cfg.alarmOn = !cfg.alarmOn; snoozeUnix = 0; markDirty(); tapFeedback(); }
      break;
    default:
      break;
  }
}

void showWidget(uint8_t i) { widgetIdx = i; setPage(PG_WIDGET); }

void onGesture(uint8_t g, int16_t x, int16_t y) {
  if (g == G_LONG && !(state == ST_STANDBY && overlay == OV_NONE && page == PG_FACE)) g = G_TAP;
  if (millis() < bootUntil) { bootUntil = 0; needFull = true; return; }   // tap skips the boot screen
  if (state == ST_PREALERT) {
    if (g == G_TAP && inRect(BTN_CANCEL, x, y)) cancelPrealert();
    return;
  }
  if (state == ST_ALERT || overlay == OV_HOLD) return;        // SOS stops only with the button
  if (overlay == OV_RING) {
    if (g != G_TAP) return;
    if (ringKind == RING_ALARM && inRect(BTN_SNOOZE, x, y)) snoozeAlarm();
    else if (inRect(BTN_DISMISS, x, y)) stopRing();
    return;
  }
  switch (page) {
    case PG_FACE:                                    // home
      if (g == G_UP)        openPage(PG_APPS, PG_FACE);
      else if (g == G_DOWN) openPage(PG_PANEL, PG_FACE);
      else if (g == G_LEFT)  showWidget(0);              // widget cards: heart, steps, battery
      else if (g == G_RIGHT) showWidget(WIDGET_COUNT - 1);
      else if (g == G_LONG)  { openPage(PG_FACES, PG_FACE); tapFeedback(); }
      else if (g == G_TAP)   pageTap(x, y);
      break;
    case PG_WIDGET:                                  // face <-> heart <-> steps <-> battery <-> face
      if (g == G_LEFT)       { if (widgetIdx + 1 < WIDGET_COUNT) showWidget(widgetIdx + 1); else setPage(PG_FACE); }
      else if (g == G_RIGHT) { if (widgetIdx > 0) showWidget(widgetIdx - 1); else setPage(PG_FACE); }
      else if (g == G_TAP)   pageTap(x, y);
      break;
    case PG_FACES:
      if (g == G_RIGHT) setPage(PG_FACE);
      else if (g == G_TAP) pageTap(x, y);
      break;
    case PG_APPS:
      if (g == G_DOWN || g == G_RIGHT) setPage(PG_FACE);
      else if (g == G_TAP) pageTap(x, y);
      break;
    case PG_PANEL:
      if (g == G_UP || g == G_RIGHT) setPage(PG_FACE);
      else if (g == G_TAP) pageTap(x, y);
      break;
    case PG_FLASH:                                   // any touch turns the flashlight off
      setPage(backPage);
      break;
    default:                                         // inside an app
      if (g == G_RIGHT)     setPage(backPage);
      else if (g == G_TAP)  pageTap(x, y);
      break;
  }
}
