/*
  QuakeBand Watch v2 - settings, pins, thresholds and shared types.
  Hardware source of truth: QuakeBand_Circuit_v7_TouchLCD.svg
*/
#pragma once
#include <Arduino.h>
#include <SPI.h>

#define QB_FW_VERSION "2.2.1"

// ---------------------------------------------------------------------
// Feature switches (1 = on). Core SOS and beacon code is always on.
// ---------------------------------------------------------------------
#define BLE_ADVERTISE_IN_STANDBY  1   // 1 = slow standby advert, every 1 s: the owner's app reads the battery,
                                      //     responders see a grey dot. 0 = silent until SOS (saves a little battery).
#define ENABLE_QUAKE_WATCH        1   // shaking followed by no movement
#define ENABLE_STEPS              1   // extra: step counter
#define ENABLE_RAISE_TO_WAKE      1   // extra: lift the wrist to turn the screen on
#define DEMO_TIMING               0   // 1 = short quake timer for classroom demos
#define SERIAL_DEBUG              1   // 1 = status line every second on Serial
#define CLOCK_12H                 1   // default clock format (changeable in Settings): 1 = 12-hour, 0 = 24-hour

// ---------------------------------------------------------------------
// Pins (circuit v7)
// ---------------------------------------------------------------------
const uint8_t PIN_MOTOR    = D0;   // 1 k -> 2N2222 base
const uint8_t PIN_TOUCH_INT = D1;  // CST816T IRQ
const uint8_t PIN_LCD_RST  = D2;   // LCD RST and touch RST joined
const uint8_t PIN_BUTTON   = D3;   // to GND, internal pull-up
// D4 SDA / D5 SCL: shared I2C (touch 0x15, ADXL345 0x53 or 0x1D, MAX30102 0x57, DS3231 0x68)
const uint8_t PIN_LCD_DC   = D6;
const uint8_t PIN_LCD_BL   = D7;   // backlight (PWM)
// D8 SCK -> LCD CLK, D10 MOSI -> LCD DIN. LCD CS is tied to GND.

// ADXL345: 0x53 when SDO is tied to GND, 0x1D when SDO is high or floating.
// adxlInit() tries ADXL_ADDR first, then ADXL_ADDR_ALT, and keeps the one that answers.
const uint8_t ADXL_ADDR     = 0x53;
const uint8_t ADXL_ADDR_ALT = 0x1D;
const uint8_t TOUCH_ADDR = 0x15;

// ---------------------------------------------------------------------
// LCD
// ---------------------------------------------------------------------
const int16_t  LCD_W = 240;
const int16_t  LCD_H = 280;
const uint8_t  LCD_SPI_MODE   = SPI_MODE3;   // CS is tied to GND. If the screen stays blank try SPI_MODE0 or SPI_MODE2.
const uint32_t LCD_SPI_HZ     = 32000000UL;
const uint8_t  LCD_BRIGHTNESS = 190;         // 0-255, boot screen only; Settings > Brightness after that
const int16_t  STRIP_H        = 40;          // frame is drawn in 7 strips of 240x40 (19 KB RAM)

// Touch orientation fixes (change if taps land in the wrong place)
#define TOUCH_SWAP_XY 0
#define TOUCH_FLIP_X  0
#define TOUCH_FLIP_Y  0

// ---------------------------------------------------------------------
// Timing
// ---------------------------------------------------------------------
const uint32_t PREALERT_AUTO_MS   = 10000;   // fall or quake: time to cancel
const uint32_t PREALERT_MANUAL_MS = 5000;    // manual SOS: short cancel window (proposal)
const uint32_t SOS_HOLD_MS        = 3000;    // proposal: 3-5 s press and hold
const uint32_t STOP_HOLD_MS       = 3000;
const uint32_t HOLD_SHOW_MS       = 600;     // show the hold progress after this
const uint32_t DEBOUNCE_MS        = 30;
const uint32_t ALERT_SCREEN_MS    = 60000;   // SOS screen turns off after this to save the beacon battery
const uint32_t REMINDER_BUZZ_MS   = 15000;
const uint32_t BLE_REFRESH_MS     = 2000;    // SOS: new heart rate / battery in the advert every 2 s
const uint32_t BLE_STANDBY_REFRESH_MS = 10000;   // standby: every 10 s is enough for the battery
const uint32_t BATTERY_PERIOD_MS  = 60000;
const uint32_t RING_MAX_MS        = 60000;   // timer / alarm stops ringing after this
const uint32_t SNOOZE_S           = 300;
const uint32_t SAVE_PERIOD_MS     = 600000;  // save steps every 10 min
const uint32_t HR_BG_PERIOD_MS    = 600000;  // background pulse check every 10 min
const uint32_t HR_BG_WINDOW_MS    = 30000;   // for 30 s

// ---------------------------------------------------------------------
// Fall detection (g) - unchanged from v1, tune with QB_ADXL_Test
// ---------------------------------------------------------------------
const float    FREEFALL_G           = 0.50f;
const uint8_t  FREEFALL_MIN_SAMPLES = 6;
const float    IMPACT_G             = 2.5f;
const float    HARD_IMPACT_G        = 4.0f;
const uint32_t IMPACT_WINDOW_MS     = 700;
const uint32_t SETTLE_MS            = 1500;
const uint32_t STILL_CONFIRM_MS     = 4000;
const float    STILL_DEV_G          = 0.20f;

// Quake detection
const float    QUAKE_SHAKE_DEV_G    = 0.35f;
const float    QUAKE_SHAKE_NEEDED   = 300.0f;
const float    QUAKE_MOVE_DEV_G     = 0.12f;
const uint32_t QUAKE_ARM_TIMEOUT_MS = 600000UL;
#if DEMO_TIMING
const uint32_t QUAKE_STILL_MS       = 15000;
#else
const uint32_t QUAKE_STILL_MS       = 60000;
#endif

// Step counter (extra)
const float    STEP_HIGH_G   = 0.12f;   // peak above 1 g + this
const float    STEP_LOW_G    = 0.02f;   // back below 1 g + this ends the peak
const uint32_t STEP_MIN_MS   = 280;
const uint32_t STEP_MAX_MS   = 2000;
const uint8_t  STEP_COMMIT   = 6;       // need 6 steps in rhythm before counting (ignores random arm moves)
const uint16_t STEP_GOAL_DEFAULT = 6000;

// Raise to wake (extra). Axis that points out of the watch face: 0 = X, 1 = Y, 2 = Z.
const uint8_t  RAISE_AXIS = 2;
const float    RAISE_SIGN = 1.0f;       // -1 if the sensor is mounted upside down
const float    RAISE_LOW  = 0.40f;
const float    RAISE_HIGH = 0.75f;

// Pulse sensor
const uint32_t FINGER_IR_MIN = 30000;
const uint8_t  RATE_SIZE     = 4;

// Battery (XIAO built-in divider)
#ifndef VBAT_ENABLE
#define VBAT_ENABLE 14
#endif
#ifndef VBAT_DIVIDER
#define VBAT_DIVIDER 2.961f
#endif

// ---------------------------------------------------------------------
// Colours (RGB565), dark theme like the app
// ---------------------------------------------------------------------
#define RGB565(r, g, b) ((uint16_t)((((r) & 0xF8) << 8) | (((g) & 0xFC) << 3) | ((b) >> 3)))
const uint16_t C_BG     = 0x0000;
const uint16_t C_SURF   = RGB565(27, 30, 36);
const uint16_t C_RAISE  = RGB565(36, 40, 48);
const uint16_t C_LINE   = RGB565(58, 64, 75);
const uint16_t C_INK    = RGB565(236, 238, 242);
const uint16_t C_MUTED  = RGB565(163, 169, 181);
const uint16_t C_RED    = RGB565(200, 37, 43);
const uint16_t C_REDTXT = RGB565(255, 106, 111);
const uint16_t C_REDBG  = RGB565(60, 14, 16);
const uint16_t C_GREEN  = RGB565(134, 239, 172);
const uint16_t C_AMBER  = RGB565(245, 180, 60);

// ---------------------------------------------------------------------
// Types
// ---------------------------------------------------------------------
enum DeviceState : uint8_t { ST_STANDBY = 0, ST_PREALERT = 1, ST_ALERT = 2 };
enum AlertReason : uint8_t { RS_NONE = 0, RS_MANUAL = 1, RS_FALL = 2, RS_QUAKE = 3 };
enum FallPhase   : uint8_t { FP_IDLE = 0, FP_WAIT_IMPACT, FP_SETTLE, FP_STILL };
enum Page        : uint8_t { PG_FACE = 0, PG_HEART, PG_STEPS, PG_STOPWATCH, PG_TIMER, PG_ALARM, PG_INFO,
                             PG_APPS, PG_PANEL, PG_SETTINGS, PG_FLASH, PG_FACES, PG_WIDGET, PG_COUNT };
enum Overlay     : uint8_t { OV_NONE = 0, OV_HOLD, OV_RING };
enum RingKind    : uint8_t { RING_NONE = 0, RING_TIMER, RING_ALARM };
enum Gesture     : uint8_t { G_NONE = 0, G_TAP, G_LEFT, G_RIGHT, G_UP, G_DOWN, G_LONG };
enum FaceStyle   : uint8_t { FACE_DIGITAL = 0, FACE_ANALOG, FACE_MINIMAL, FACE_COUNT };
const uint8_t  WIDGET_COUNT = 3;             // heart, steps, battery
const uint32_t LONG_PRESS_MS = 700;          // finger held still this long on the face = choose a watch face

struct Rect { int16_t x, y, w, h; };

// Saved in flash (InternalFS)
struct Settings {
  uint32_t magic;
  uint8_t  version;
  uint8_t  alarmH, alarmM, alarmOn;
  uint16_t stepGoal;
  uint8_t  hrLow, hrHigh;
  uint32_t day;        // yyyymmdd the steps and HR range belong to
  uint32_t steps;
  // v2.1 smartwatch settings (Settings app / Controls)
  uint8_t  brightness; // index into BRIGHT_LEVELS
  uint8_t  timeoutIdx; // index into TIMEOUT_S
  uint8_t  raiseWake;  // 1 = lift the wrist to wake the screen
  uint8_t  clock24;    // 1 = 24-hour clock
  uint8_t  tapVibe;    // 1 = short buzz on taps (never affects SOS, pre-alert or alarms)
  uint8_t  faceStyle;  // v2.2: FaceStyle chosen by long-pressing the watch face
  uint32_t check;
};
const uint32_t SETTINGS_MAGIC = 0x51425732;   // "QBW2"

// Choices in the Settings app
const uint8_t  BRIGHT_LEVELS[3] = { 70, 170, 255 };       // Low, Medium, High (backlight PWM)
const uint8_t  TIMEOUT_S[4]     = { 10, 15, 30, 60 };     // screen off after (seconds)
const uint16_t GOAL_CHOICES[4]  = { 4000, 6000, 8000, 10000 };
