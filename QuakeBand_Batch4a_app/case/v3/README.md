# QuakeBand watch case v3

A 3-piece FDM case built around the final soldered component block (39.69 × 42.9 × 27 mm).

| Piece | File | Print it |
| --- | --- | --- |
| Top shell (body + 22 mm lugs) | `STL/QB_v3_top_shell.stl` | Screen face **down** on the bed |
| Back cover | `STL/QB_v3_back_cover.stl` | Inner (flat) face **down**, sensor ring up |
| Button cap | `STL/QB_v3_button_cap.stl` | Flange **down** |
| Whole assembly (CAD) | `STEP/QB_v3_assembly.step` | For viewing or editing in other CAD tools |
| Source (editable) | `quakeband_case_v3.py` | All sizes at the top, under `MEASURE` |

## Size

- Outside: 45.4 × 48.6 mm body; 62.6 mm from lug tip to lug tip. Lug gap 22 mm (for the Redmi Watch 5 Active strap).
- Height: 30.85 mm (shell 28.85 + cover 2.0), plus a 1 mm sensor ring on the back.
- Inside: the block plus 0.25 mm on every side (top gap 0.25 mm).
- Walls: 2.6 mm on the sides, 1.6 mm over the screen, 2.0 mm back cover.

## Features

- Screen window 28.17 × 32.83 mm (the visible area 27.97 × 32.63 + 0.1 mm each side), centred, with a 0.8 mm 45° bezel chamfer.
- USB-C on the left: 9.6 × 4.0 mm slot, centred, 15.9 mm above the block bottom. There is a 1.2 mm outside recess so the plug reaches the port through the 2.6 mm wall.
- Button on the right, centred: separate cap (Ø3.1 stem, Ø5.7 flange). The flange sits in a pocket on the inside of the wall. Put the cap in **before** the block.
- MAX30102 window 9 × 7 mm in the centre of the back, inside a raised 16 mm ring so the sensor stays against the skin.
- 22 mm lugs (the Redmi Watch 5 Active strap is 22 mm, quick-release) with 1.5 mm spring bars (Ø1.2 holes for the spring-bar tips, through the lugs).
- Back cover held by **4 × M2 × 6 self-tapping screws** that go into the lug roots (heads sink into the cover).

## Print settings (0.4 mm nozzle)

| Setting | Value |
| --- | --- |
| Material | PLA (or PETG for heat and sweat) |
| Layer height | 0.2 mm |
| Walls / perimeters | 3 (1.2 mm) |
| Top / bottom layers | 5 / 4 |
| Infill | 25–30% gyroid |
| Supports | **None** |
| Brim | 3–5 mm on the top shell (small footprint on the screen face) |
| Elephant-foot compensation | 0.15 mm if your slicer has it |

Estimated (check in your slicer): top shell about 1 h 40 min and 15 g; back cover about 35 min and 5 g; button cap about 5 min. About 20 g of filament in total.

## Assembly

1. Push the button cap into the right-side hole from the inside (flange inside).
2. Slide the block into the shell from the back, screen first. The USB-C must line up with the left slot and the switch with the cap.
3. Put on the back cover (sensor window over the MAX30102) and drive the 4 M2 × 6 screws. Snug only: PLA strips if you overtighten.
4. Fit the 22 mm strap (its quick-release spring bars go into the Ø1.2 lug holes).

## Checks done

- Fit (exact geometry): no overlap between the block, the shell, the cover and the cap. The block has 0.25 mm all around; the cap has 0.35 mm before it touches the switch. A block 1 mm too wide was planted as a test and the check caught it.
- Printability (`cad model dfm`, FDM, PLA, 0.4 mm nozzle, 220 × 220 × 250 bed): all three pieces **OK**, no supports. Thinnest wall 0.8 mm (bezel lip and around the screw heads).
- Remaining warnings: the flat top of the USB-C slot is a 5.6 mm bridge (most printers bridge this without trouble), and the base of the top fillet sits on the bed (a brim helps).

## Assumptions (measure and change in `MEASURE` if different)

- The screen's visible area is centred on the block (`view_dx`, `view_dy` = 0). Window corner radius 2.5 mm.
- The button is at the middle of the side height (13.5 mm above the block bottom) and centred left to right (`btn_z`, `btn_y`).
- USB-C is centred along the left side (`usb_y` = 0); 15.9 mm is measured from the block bottom (`usb_z`).
- The block has square corners, which is why the outer corners are R5 and the side walls 2.6 mm (R5 still leaves 1.6 mm at the corners).
- The tactile switch is flush with the block's side face. If it sticks out, the cap may need to be shorter.
- First test print: print the back cover first (35 min) and check the screw holes and the sensor window against the block.
