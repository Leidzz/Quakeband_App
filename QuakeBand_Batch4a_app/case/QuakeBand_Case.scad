/*
  QuakeBand watch case - parametric (OpenSCAD 2021+)
  =====================================================================
  Two printed parts:
    PART = "body"  -> top shell with the screen window, strap lugs,
                      USB-C opening (left) and button hole (right)
    PART = "back"  -> back cover with the MAX30102 window and motor pocket
    PART = "both"  -> preview of both, exploded
  Export: set PART, press F6 (Render), then File > Export > STL.

  !!! MEASURE YOUR PARTS FIRST !!!
  Defaults are from datasheets and typical modules. The LCD values come
  from the Waveshare 1.69" Touch LCD (module 33.13 x 41.13 mm, display
  27.97 x 32.63 mm). An AliExpress clone can differ by 1-2 mm. Change the
  numbers in "MEASURE" below, render, print, test-fit.

  Layer stack inside (top -> bottom):
    LCD module | boards (XIAO, DS3231, ADXL345, R1/Q1/Df) | LiPo | MAX30102 + motor | back cover
  =====================================================================
*/

PART = "both";            // "body", "back" or "both"

// ---------------- MEASURE (mm) ----------------
lcd_w      = 33.2;        // LCD module width  (Waveshare: 33.13)
lcd_h      = 41.2;        // LCD module height (Waveshare: 41.13)
lcd_t      = 4.5;         // LCD module thickness incl. the connector on its back
view_w     = 28.4;        // visible screen width  (display 27.97 + margin)
view_h     = 33.0;        // visible screen height (display 32.63 + margin)
view_r     = 5.0;         // round corners of the visible area
view_dy    = 0.0;         // move the window up (+) / down (-) if the display is not centred on the module

boards_t   = 6.0;         // tallest board in the board layer (DS3231 with its coin cell is the usual winner)
batt_t     = 5.5;         // LiPo thickness (502030 = 5 mm; 402030 = 4 mm)
bottom_t   = 3.0;         // MAX30102 module / vibration motor height
max_win_w  = 9.0;         // hole for the MAX30102 sensor (chip is about 5.6 x 3.3)
max_win_h  = 7.0;
max_pcb_w  = 14.0;        // MAX30102 board, recessed into the back cover
max_pcb_h  = 17.0;
motor_d    = 10.5;        // coin vibration motor diameter

usb_w      = 9.6;         // USB-C plug opening (plug shell is about 8.4 x 2.6)
usb_h      = 4.0;
usb_y      = 8.0;         // USB-C centre, measured from the top edge of the cavity (12 o'clock side)
usb_z      = 2.2;         // USB-C centre above the bottom of the board layer
btn_d      = 4.2;         // button hole (tactile switch actuator)
btn_y      = 0.0;         // button position along the right side, 0 = centre

strap_w    = 20.0;        // strap width (20 or 22 mm) - uses standard spring bars
springbar_d= 1.5;

// ---------------- CASE ----------------
wall       = 2.0;
top_t      = 1.6;         // thickness above the LCD
back_t     = 2.0;
lip_h      = 1.6;         // back cover lip that slides into the body
fit        = 0.25;        // clearance (increase if parts are too tight)
corner_r   = 7.0;         // outer corner radius
screw_d    = 1.8;         // M2 self-tapping pilot hole
screw_head = 3.8;
boss_d     = 5.2;
$fn = 64;

// ---------------- derived ----------------
in_w   = lcd_w + 2 * fit;
in_h   = lcd_h + 2 * fit;
out_w  = in_w + 2 * wall;
out_h  = in_h + 2 * wall;
cav_t  = lcd_t + boards_t + batt_t + bottom_t;   // inner depth
body_t = top_t + cav_t;
boss_t = bottom_t + batt_t;                        // bosses stop below the board layer
bx = in_w / 2 - boss_d / 2 + 0.6;
by = in_h / 2 - boss_d / 2 + 0.6;

module rrect(w, h, r) { offset(r) offset(-r) square([w, h], center = true); }

// outer shell with a soft top edge
module shell_outer() {
  hull() {
    linear_extrude(body_t - 1.2) rrect(out_w, out_h, corner_r);
    translate([0, 0, body_t - 1.2]) linear_extrude(1.2) rrect(out_w - 2, out_h - 2, corner_r - 1);
  }
}

module lugs() {
  for (s = [-1, 1]) translate([0, s * (out_h / 2), 0])
    for (side = [-1, 1]) translate([side * (strap_w / 2 + 0.4 + 1.6), s * 2.2, 0])
      difference() {
        hull() {
          translate([-1.6, -s * 4, 0]) cube([3.2, 1, 7]);
          translate([0, s * 3.2, 3.5]) rotate([0, 90, 0]) cylinder(d = 7, h = 3.2, center = true);
        }
        translate([0, s * 3.2, 3.5]) rotate([0, 90, 0]) cylinder(d = springbar_d + 0.2, h = 10, center = true);
      }
}

module body() {
  difference() {
    union() { shell_outer(); lugs(); }
    // cavity (open at the bottom)
    translate([0, 0, -0.01]) linear_extrude(cav_t + 0.01) rrect(in_w, in_h, 3);
    // screen window
    translate([0, view_dy, cav_t - 0.1]) linear_extrude(top_t + 1) rrect(view_w, view_h, view_r);
    // USB-C on the left wall, in the board layer
    translate([-out_w / 2 - 1, in_h / 2 - usb_y, bottom_t + batt_t + usb_z])
      rotate([0, 90, 0]) linear_extrude(wall + 3) rrect(usb_h, usb_w, 1.2);
    // button on the right wall, in the board layer
    translate([out_w / 2 - wall - 1, btn_y, bottom_t + batt_t + boards_t / 2])
      rotate([0, 90, 0]) cylinder(d = btn_d, h = wall + 3);
  }
  // corner bosses for the back cover screws (only in the battery/bottom layers)
  for (sx = [-1, 1], sy = [-1, 1]) translate([sx * bx, sy * by, 0])
    difference() {
      cylinder(d = boss_d, h = boss_t);
      translate([0, 0, -1]) cylinder(d = screw_d, h = boss_t);
    }
}

module back() {
  difference() {
    union() {
      linear_extrude(back_t) rrect(out_w, out_h, corner_r);
      // lip that fits inside the cavity
      translate([0, 0, back_t]) linear_extrude(lip_h) difference() {
        rrect(in_w - 2 * fit, in_h - 2 * fit, 3);
        rrect(in_w - 2 * fit - 2.4, in_h - 2 * fit - 2.4, 2);
      }
    }
    // screw holes with countersink (screws enter from the wrist side)
    for (sx = [-1, 1], sy = [-1, 1]) translate([sx * bx, sy * by, -0.01]) {
      cylinder(d = 2.3, h = 10);
      cylinder(d1 = screw_head, d2 = 2.3, h = 1.2);
    }
    // clear the lip where the bosses are
    for (sx = [-1, 1], sy = [-1, 1]) translate([sx * bx, sy * by, back_t]) cylinder(d = boss_d + 0.8, h = lip_h + 1);
    // MAX30102 window and board recess
    translate([0, -4, -0.01]) linear_extrude(back_t + 1) rrect(max_win_w, max_win_h, 2);
    translate([0, -4, back_t - 0.8]) linear_extrude(1) square([max_pcb_w + 0.4, max_pcb_h + 0.4], center = true);
    // motor pocket
    translate([0, 12, back_t - 0.8]) cylinder(d = motor_d + 0.4, h = 1);
  }
}

if (PART == "body") body();
else if (PART == "back") back();
else {
  color("#2b2f36") body();
  color("#c8252b") translate([0, 0, -18]) back();
}
