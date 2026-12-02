/*
  QuakeBand watch case v2 "slim" - parametric (OpenSCAD 2021+)
  =====================================================================
  Changes from v1 (22.6 mm thick):
    - Only TWO layers under the LCD instead of three:
        board layer : XIAO, ADXL345, R1/Q1/Df, vibration motor, button
        lower layer : LiPo (402030) beside the MAX30102 and the DS3231
    - Modules without header pins (wires soldered straight to the pads)
    - Thinner LiPo: 402030 = 4 x 20 x 30 mm
  Result with the default numbers: about 42.7 x 45.7 mm, 17.1 mm thick.

  PART = "body" | "back" | "assembled" | "exploded" | "section"
  Export: set PART to "body" or "back", F6 (Render), File > Export > STL.

  !!! MEASURE YOUR PARTS FIRST - these are datasheet / typical values !!!
  =====================================================================
*/

PART = "assembled";

// ---------------- MEASURE (mm) ----------------
lcd_w      = 33.2;        // LCD module width  (Waveshare touch module: 33.13)
lcd_h      = 41.2;        // LCD module height (Waveshare touch module: 41.13)
lcd_t      = 4.5;         // LCD module thickness incl. the connector on its back  <- biggest unknown
view_w     = 28.4;        // visible screen (display 27.97 x 32.63 + margin)
view_h     = 33.0;
view_r     = 5.0;
view_dy    = 0.0;

boards_t   = 4.0;         // board layer: XIAO without headers (3.5 incl. USB-C), ADXL345, motor (2.7)
low_t      = 5.0;         // lower layer: tallest of LiPo (4.0), DS3231 with coin cell, MAX30102 (2.5)
batt_w     = 30.0;        // 402030 LiPo, lying across the case
batt_h     = 20.0;
max_pcb_w  = 14.0;        // MAX30102 board
max_pcb_h  = 17.0;
max_win_w  = 9.0;         // hole for the sensor (chip about 5.6 x 3.3)
max_win_h  = 7.0;
ds_w       = 13.0;        // DS3231 mini board
ds_h       = 14.0;
motor_d    = 10.5;

usb_w      = 9.6;  usb_h = 4.0;
usb_y      = 8.0;         // USB-C centre from the top (12 o'clock) edge of the cavity
usb_z      = 2.0;         // USB-C centre above the bottom of the board layer
btn_d      = 4.2;
btn_y      = 0.0;

strap_w    = 20.0;
springbar_d= 1.5;

// ---------------- CASE ----------------
wall       = 2.0;
top_t      = 1.6;
back_t     = 2.0;
lip_h      = 1.4;
fit        = 0.25;
side_extra = 5.0;         // extra inner width so the battery, sensors and screw posts fit side by side
corner_r   = 7.0;
screw_d    = 1.8;  screw_head = 3.8;  boss_d = 4.6;
$fn = 64;

// ---------------- derived ----------------
pk_w   = lcd_w + 2 * fit;            // LCD pocket
pk_h   = lcd_h + 2 * fit;
in_w   = pk_w + side_extra;          // cavity below the LCD
in_h   = pk_h;
out_w  = in_w + 2 * wall;
out_h  = in_h + 2 * wall;
cav_t  = low_t + boards_t + lcd_t;
body_t = top_t + cav_t;
z_low = 0; z_brd = low_t; z_lcd = low_t + boards_t;
bx = in_w / 2 - boss_d / 2 + 0.4;
by = in_h / 2 - boss_d / 2 + 0.4;
max_x = -in_w / 2 + 5 + max_pcb_w / 2;      // MAX30102 bottom-left, clear of the screw post
max_y = -in_h / 2 + 2.5 + max_pcb_h / 2;

module rrect(w, h, r) { offset(r) offset(-r) square([w, h], center = true); }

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
          translate([-1.6, -s * 4, 0]) cube([3.2, 1, 6]);
          translate([0, s * 3.2, 3.0]) rotate([0, 90, 0]) cylinder(d = 6, h = 3.2, center = true);
        }
        translate([0, s * 3.2, 3.0]) rotate([0, 90, 0]) cylinder(d = springbar_d + 0.2, h = 10, center = true);
      }
}

module body() {
  difference() {
    union() { shell_outer(); lugs(); }
    translate([0, 0, -0.01]) linear_extrude(z_lcd + 0.01) rrect(in_w, in_h, 3);          // lower + board layers
    translate([0, 0, z_lcd - 0.01]) linear_extrude(lcd_t + 0.02) rrect(pk_w, pk_h, 3);    // LCD pocket
    translate([0, view_dy, cav_t - 0.1]) linear_extrude(top_t + 1) rrect(view_w, view_h, view_r);
    translate([-out_w / 2 - 1, in_h / 2 - usb_y, z_brd + usb_z])
      rotate([0, 90, 0]) linear_extrude(wall + 3) rrect(usb_h, usb_w, 1.2);
    translate([out_w / 2 - wall - 1, btn_y, z_brd + boards_t / 2])
      rotate([0, 90, 0]) cylinder(d = btn_d, h = wall + 3);
  }
  for (sx = [-1, 1], sy = [-1, 1]) translate([sx * bx, sy * by, 0])
    difference() { cylinder(d = boss_d, h = low_t); translate([0, 0, -1]) cylinder(d = screw_d, h = low_t); }
}

module back() {
  difference() {
    union() {
      linear_extrude(back_t) rrect(out_w, out_h, corner_r);
      translate([0, 0, back_t]) linear_extrude(lip_h) difference() {
        rrect(in_w - 2 * fit, in_h - 2 * fit, 3);
        rrect(in_w - 2 * fit - 2.4, in_h - 2 * fit - 2.4, 2);
      }
    }
    for (sx = [-1, 1], sy = [-1, 1]) translate([sx * bx, sy * by, -0.01]) {
      cylinder(d = 2.3, h = 10);
      cylinder(d1 = screw_head, d2 = 2.3, h = 1.2);
    }
    for (sx = [-1, 1], sy = [-1, 1]) translate([sx * bx, sy * by, back_t]) cylinder(d = boss_d + 0.8, h = lip_h + 1);
    translate([max_x, max_y, -0.01]) linear_extrude(back_t + 1) rrect(max_win_w, max_win_h, 2);
    translate([max_x, max_y, back_t - 0.8]) linear_extrude(1) square([max_pcb_w + 0.4, max_pcb_h + 0.4], center = true);
  }
}

// ---------------- dummy parts (previews only) ----------------
module parts(gap = 0, only = "") {
  if (only == "") translate([0, 0, z_lcd + 2 * gap]) {
    color("#1d2733") translate([-lcd_w / 2, -lcd_h / 2, 0]) cube([lcd_w, lcd_h, lcd_t - 1]);
    color("#0b0e12") translate([0, view_dy, lcd_t - 1]) linear_extrude(1) rrect(view_w - 0.4, view_h - 0.4, view_r);
  }
  if (only == "" || only == "boards") translate([0, 0, z_brd + gap]) {
    color("#2f7d44") translate([-in_w / 2 + 0.3, in_h / 2 - 17.8, 0]) cube([21, 17.5, 3.5]);               // XIAO
    color("#9aa3ad") translate([-in_w / 2 - 0.5, in_h / 2 - 17.8 + 5.3, 0.4]) cube([7.5, 9, 3.0]);          // USB-C
    color("#7a3fb0") translate([-in_w / 2 + 0.3, -in_h / 2 + 2, 0]) cube([20.3, 15.7, 2.5]);                // ADXL345
    color("#e9c46a") translate([in_w / 2 - 12, in_h / 2 - 12, 0]) cube([9, 9, 3.6]);                        // R1 Q1 Df (Q1 laid flat)
    color("#b8bec7") translate([in_w / 2 - 8, -in_h / 2 + 10, 0]) cylinder(d = motor_d, h = 2.7);           // motor
    color("#c8252b") translate([in_w / 2 - 4.5, btn_y - 3, 0.2]) cube([4.5, 6, 3.5]);                       // button
  }
  if (only == "" || only == "lower") translate([0, 0, z_low + 0.2]) {
    color("#f28fb0") translate([-batt_w / 2, in_h / 2 - batt_h - 1.5, 0]) cube([batt_w, batt_h, 4.0]);      // LiPo
    color("#6b2e8f") translate([max_x - max_pcb_w / 2, max_y - max_pcb_h / 2, 0]) cube([max_pcb_w, max_pcb_h, 2.5]);
    color("#245ea8") translate([max_x + max_pcb_w / 2 + 2, -in_h / 2 + 3, 0]) cube([ds_w, ds_h, low_t - 0.4]); // DS3231
  }
}

if (PART == "body") body();
else if (PART == "back") back();
else if (PART == "assembled") { color("#2b2f36") body(); color("#c8252b") translate([0, 0, -back_t]) back(); }
else if (PART == "exploded") {
  color("#2b2f36", 0.45) translate([0, 0, 48]) body();
  parts(9);
  color("#c8252b") translate([0, 0, -14]) back();
} else if (PART == "section") {
  difference() {
    union() { color("#2b2f36") body(); color("#c8252b") translate([0, 0, -back_t]) back(); }
    translate([-50, -4, -20]) cube([100, 100, 100]);
  }
  difference() { parts(0); translate([-50, -3.99, -20]) cube([100, 100, 100]); }
} else if (PART == "lower") {          // top view of the lower layer layout
  color("#2b2f36") difference() { linear_extrude(1) rrect(out_w, out_h, corner_r); translate([0,0,-1]) linear_extrude(3) rrect(in_w, in_h, 3); }
  parts(0, "lower");
} else if (PART == "boards") {
  color("#2b2f36") difference() { linear_extrude(1) rrect(out_w, out_h, corner_r); translate([0,0,-1]) linear_extrude(3) rrect(in_w, in_h, 3); }
  parts(0, "boards");
}
