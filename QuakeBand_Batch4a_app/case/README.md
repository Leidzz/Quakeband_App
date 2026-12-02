# QuakeBand watch case (3D print)

| File | What |
|---|---|
| `QuakeBand_Case_body.stl` | Top shell: screen window, strap lugs (20 mm spring bars), USB-C opening left, button hole right |
| `QuakeBand_Case_back.stl` | Back cover: MAX30102 window, motor pocket, 4 × M2 screws |
| `QuakeBand_Case.scad` | Editable source (OpenSCAD, free). Change the MEASURE numbers, then export new STLs. PART = "exploded" or "section" shows the parts inside |
| `QuakeBand_Case_preview.png` | Picture of both parts |
| `QuakeBand_Case_overview.png` | Exploded view, top and side views, cut through the middle, main sizes |

Outer size with defaults: about 38 × 46 mm, 22.6 mm thick (prototype; see notes to make it thinner).

## Before printing
1. Measure the real LCD module, LiPo and DS3231 (with coin cell). Put the numbers in the MEASURE section of the .scad.
2. Print the **body only** first as a test fit. Check: LCD drops in from the back, the window matches the screen, USB-C plug reaches the XIAO, button lines up.

## Print settings (PLA or PETG)
- 0.2 mm layers, 3 walls, 20 % infill, no supports needed if:
  - body: printed **upside down** (screen face on the bed)
  - back: printed flat, lip facing up
- Too tight? raise `fit` to 0.3–0.35. Too loose? lower it.

## Hardware
- 4 × M2 × 6 mm self-tapping screws (or M2 screws into heat-set inserts: widen `screw_d`)
- 2 × 20 mm watch spring bars + any 20 mm strap
- Clear window over the MAX30102 is optional; the sensor can touch the skin through the hole.

## v2 slim layout (recommended)
| File | What |
|---|---|
| `QuakeBand_Case_slim.scad` | Source. Two layers under the LCD: board layer (XIAO, ADXL345, R1/Q1/Df, motor, button) and lower layer (LiPo beside the MAX30102 and DS3231) |
| `QuakeBand_Case_slim_body.stl`, `QuakeBand_Case_slim_back.stl` | Printable parts |
| `QuakeBand_Case_v2_overview.png` | Exploded view, layer plans, v1 vs v2 thickness, cut view |

About 42.7 × 45.7 mm and 17.1 mm thick (v1: 22.6 mm). Needs: modules without header pins, a 402030 LiPo (4 × 20 × 30 mm), Q1 laid flat.
