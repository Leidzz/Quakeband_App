# QuakeBand watch firmware

| Folder | What it is | Hardware |
|---|---|---|
| `QB_ADXL_Test` | Test and calibration for the ADXL345 (fall, quake, steps, axis) | Current breadboard with the 0.96" OLED |
| `QuakeBand_Watch_v2` | Full watch firmware: SOS beacon + smartwatch pages | Circuit v7 with the 1.69" touch LCD |

## Arduino IDE setup (once)

1. Board: **Seeed nRF52 Boards** → **Seeed XIAO nRF52840** (not the "mbed-enabled" one).
2. Libraries (Library Manager):
   - Adafruit GFX Library
   - Adafruit ST7735 and ST7789 Library
   - Adafruit BusIO
   - RTClib (Adafruit)
   - SparkFun MAX3010x Pulse and Proximity Sensor Library
   - Adafruit SSD1306 (only for `QB_ADXL_Test`)
3. Open the `.ino` that has the same name as its folder. The other tabs open with it.

## Wiring change when the LCD arrives (circuit v7)

The OLED breadboard plan used D1 for ADXL345 INT1 and D2 for MAX30102 INT.
On circuit v7 those pins belong to the LCD, so **remove those two wires**.
The firmware reads both sensors by polling, so the INT pins are not needed.

| LCD pin | XIAO |
|---|---|
| CLK | D8 |
| DIN | D10 |
| DC | D6 |
| BL | D7 |
| RST (LCD + touch, joined) | D2 |
| IRQ (touch) | D1 |
| CS | GND |
| SDA / SCL (touch) | D4 / D5 |
| VCC / GND | 3V3 / GND |

Expected I2C scan with the LCD: 0x15 (touch), 0x53, 0x57, 0x68.

## Watch navigation (v2.2)

| Gesture | Where | Does |
|---|---|---|
| Swipe up | Watch face | Apps: Heart, Steps, Stopwatch, Timer, Alarm, Flashlight, Settings, Watch info |
| Swipe down | Watch face | Controls: brightness, flashlight, tap vibration, battery |
| Swipe left / right | Watch face | Widget cards: heart rate, steps, battery (tap a card to open it) |
| Long press (hold 0.7 s) | Watch face | Choose the watch face: Digital, Analog or Minimal |
| Swipe right | Inside an app | Back |
| Short press | Anywhere | Back to the watch face (or screen off on the face) |
| Hold 3 s | Anywhere, even screen off | Manual SOS (5 s to cancel) |

Settings (brightness, screen off time, raise to wake, 12/24-hour clock, step goal, tap vibration) and the chosen watch face are saved in flash.
No setting can turn off fall/quake detection, the button SOS, the pre-alert or the beacon.
Updating from an older version resets the saved settings once (alarm, step goal and today's steps).

## Serial commands (115200 baud)

`T2026-11-15 21:30:00` set the clock · `A06:30` set the alarm · `G8000` step goal ·
`f` fake fall · `q` fake quake · `s` manual SOS · `x` cancel/stop · `?` help
