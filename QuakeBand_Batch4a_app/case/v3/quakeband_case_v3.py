"""QuakeBand watch case v3: a 3-piece FDM case around the final soldered component block.

Pieces: top shell (body + integrated 20 mm lugs), back cover, button cap.
Frame (assembled): block centred in X/Y, block back on z = 0, screen up (+Z).
  +X = right side (button), -X = left side (USB-C), +Y = 12 o'clock.

Process: FDM, 0.4 mm nozzle, 0.2 mm layers, PLA (or PETG), no supports.
Check:  cad model dfm "$ID" --process printing --technology fdm --material pla
        --build-volume 220x220x250 --nozzle 0.4 --layer-height 0.2
Print the *_print models: top shell screen-face down, back cover inner-face down, cap flange down.
"""
import math

import build123d as bd
from cad import model

# ---------------------------------------------------------------- MEASURE (edit these)
BLOCK_W = model.param("block_w", 39.69, unit="mm")        # X, left-right
BLOCK_H = model.param("block_h", 42.9, unit="mm")         # Y, 12 to 6 o'clock
BLOCK_T = model.param("block_t", 27.0, unit="mm")         # Z, back to screen
FIT = model.param("fit", 0.25, min=0.1, max=0.6, unit="mm")  # gap block -> case, each side

VIEW_W = model.param("view_w", 27.97, unit="mm")          # screen visible area (ST7789V2 1.69in)
VIEW_H = model.param("view_h", 32.63, unit="mm")
VIEW_R = model.param("view_r", 2.5, unit="mm")            # window corner radius (assumed)
VIEW_DX = model.param("view_dx", 0.0, unit="mm")          # window offset from centre (0 = centred)
VIEW_DY = model.param("view_dy", 0.0, unit="mm")

USB_Z = model.param("usb_z", 15.9, unit="mm")             # USB-C centre above block bottom
USB_Y = model.param("usb_y", 0.0, unit="mm")              # 0 = centred along the left side
USB_W = model.param("usb_w", 9.6, unit="mm")
USB_H = model.param("usb_h", 4.0, unit="mm")

BTN_Z = model.param("btn_z", 13.5, unit="mm")             # button centre above block bottom (assumed mid)
BTN_Y = model.param("btn_y", 0.0, unit="mm")

SENSOR_W = model.param("sensor_w", 9.0, unit="mm")        # MAX30102 back window
SENSOR_H = model.param("sensor_h", 7.0, unit="mm")

# ---------------------------------------------------------------- STYLE / PRINT
WALL = model.param("wall", 2.6, min=1.6, max=4, unit="mm")       # side wall
TOP_T = model.param("top_t", 1.6, min=1.2, max=3, unit="mm")     # skin over the screen
BACK_T = model.param("back_t", 2.0, min=1.6, max=3, unit="mm")   # back cover
CORNER_R = model.param("corner_r", 5.0, min=2, max=6, unit="mm")
TOP_FILLET = 2.5
BEZEL_CHAMFER = 0.8
STRAP_W = model.param("strap_w", 22.0, unit="mm")
HORN_W = 5.8
HORN_LEN = 7.0          # beyond the body
HORN_ROOT_Z = 13.0
HORN_TIP_Z = 5.5
SPRINGBAR_D = 1.2       # hole for spring-bar tips
SPRINGBAR_Z = 3.0
SCREW_PILOT = 1.6       # M2 self-tapping into PLA
SCREW_CLEAR = 2.3
SCREW_HEAD_D = 3.9
SCREW_HEAD_DEPTH = 1.0
SCREW_DEPTH = 6.0

# derived
CAV_W = BLOCK_W + 2 * FIT
CAV_H = BLOCK_H + 2 * FIT
CAV_T = BLOCK_T + FIT
OUT_W = CAV_W + 2 * WALL
OUT_H = CAV_H + 2 * WALL
BODY_T = CAV_T + TOP_T
HORN_X = STRAP_W / 2 + HORN_W / 2
HORN_Y0 = OUT_H / 2 - 2.3                 # horn starts inside the wall
HORN_Y1 = OUT_H / 2 + HORN_LEN
SCREW_Y = OUT_H / 2 + 1.9
SPRINGBAR_Y = HORN_Y1 - 2.3

PLA = "#1d1f22"


def _material(part):
    try:
        from bd_materials import plastics
        from bd_materials.processes import fdm
        part.material = plastics.pla(process=fdm(layer_height_mm=0.2))
    except Exception:
        pass
    part.color = PLA
    return part


def _rrect_prism(w, h, r, z0, z1, cx=0.0, cy=0.0):
    face = bd.RectangleRounded(w, h, r)
    return bd.Pos(cx, cy, z0) * bd.extrude(face, amount=z1 - z0)


def _ear(z0, z1):
    """Footprint shared by the lug horns and the cover ears (rounded tab)."""
    length = HORN_Y1 - HORN_Y0
    return _rrect_prism(HORN_W, length, HORN_W / 2 - 0.4, z0, z1, 0, (HORN_Y0 + HORN_Y1) / 2)


def _mirror4(shape):
    a = shape
    b = a.mirror(bd.Plane.YZ)
    c = a.mirror(bd.Plane.XZ)
    d = b.mirror(bd.Plane.XZ)
    return [a, b, c, d]


def _horn():
    horn = _ear(0, HORN_ROOT_Z)
    # sloped top: line from (y = body face, z = root) to (y = tip, z = tip height)
    y_face = OUT_H / 2
    k = (HORN_ROOT_Z - HORN_TIP_Z) / HORN_LEN
    far = 30.0
    pts = [(y_face, HORN_ROOT_Z), (y_face + far, HORN_ROOT_Z - k * far), (y_face + far, 60), (y_face, 60)]
    cutter = bd.extrude(bd.Plane.YZ * bd.Polygon(*pts, align=None), amount=20, both=True)
    horn = horn - cutter
    # soften the visible edges of the horn (slope, tip and sides), keep the foot sharp
    slope = max(horn.faces(), key=lambda f: f.normal_at().Z if f.normal_at().Y > 0.3 else -1)
    soft = [e for e in slope.edges() if e.center().Y > OUT_H / 2 + 0.3]
    horn = horn.fillet(0.8, soft)
    # spring-bar hole (along X, through the horn)
    bar = bd.Pos(0, SPRINGBAR_Y, SPRINGBAR_Z) * bd.Rot(0, 90, 0) * bd.Cylinder(SPRINGBAR_D / 2, 30)
    pilot = bd.Pos(0, SCREW_Y, -0.1) * bd.Cylinder(SCREW_PILOT / 2, SCREW_DEPTH + 0.1,
                                                   align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))
    return bd.Pos(HORN_X, 0, 0) * (horn - bar - pilot)


def _stadium_x(x0, x1, w, h, y, z):
    """Stadium (slot) prism running along X from x0 to x1, long side along Y."""
    sk = bd.Plane.YZ.offset(x0) * bd.Pos(y, z) * bd.SlotOverall(w, h)
    return bd.extrude(sk, amount=x1 - x0)


def top_shell_body():
    body = _rrect_prism(OUT_W, OUT_H, CORNER_R, 0, BODY_T)
    body = body.fillet(TOP_FILLET, body.edges().group_by(bd.Axis.Z)[-1])
    body = body.chamfer(0.5, None, body.edges().group_by(bd.Axis.Z)[0])

    # cavity, open at the back
    body = body - bd.Pos(0, 0, -1) * bd.Box(CAV_W, CAV_H, CAV_T + 1,
                                            align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))

    # screen window with a 45 deg bezel chamfer
    wx, wy = VIEW_W + 0.2, VIEW_H + 0.2
    straight = _rrect_prism(wx, wy, VIEW_R, CAV_T - 0.5, BODY_T + 0.5, VIEW_DX, VIEW_DY)
    c = BEZEL_CHAMFER
    lo = bd.Plane.XY.offset(BODY_T - c) * bd.Pos(VIEW_DX, VIEW_DY) * bd.RectangleRounded(wx, wy, VIEW_R)
    hi = bd.Plane.XY.offset(BODY_T + 0.01) * bd.Pos(VIEW_DX, VIEW_DY) * bd.RectangleRounded(
        wx + 2 * (c + 0.01), wy + 2 * (c + 0.01), VIEW_R + c + 0.01)
    bevel = bd.loft([lo, hi], ruled=True)
    body = body - [straight, bevel]

    # lugs
    for h in _mirror4(_horn()):
        body = body + h

    # USB-C: through slot + outside recess so the plug reaches the port
    xo = -OUT_W / 2
    usb = _stadium_x(xo - 1, -CAV_W / 2 + 0.5, USB_W, USB_H, USB_Y, USB_Z)
    usb_recess = _stadium_x(xo - 1, xo + 1.2, USB_W + 2.8, USB_H + 2.8, USB_Y, USB_Z)
    usb_chamfer = _stadium_x(xo - 1, xo + 1.2 + 0.4, USB_W + 0.8, USB_H + 0.8, USB_Y, USB_Z)

    # button: stem hole + inside counterbore for the cap's flange
    xi = CAV_W / 2
    btn_hole = bd.Pos(xi - 0.5, BTN_Y, BTN_Z) * bd.Rot(0, 90, 0) * bd.Cylinder(
        1.8, WALL + 2, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))
    btn_bore = bd.Pos(xi - 0.5, BTN_Y, BTN_Z) * bd.Rot(0, 90, 0) * bd.Cylinder(
        3.1, 1.5, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))
    body = body - [usb, usb_recess, usb_chamfer, btn_hole, btn_bore]
    return body


@model
def top_shell():
    body = top_shell_body()
    body.label = "top_shell"
    return _material(body)


def back_cover_body():
    plate = _rrect_prism(OUT_W, OUT_H, CORNER_R, -BACK_T, 0)
    plate = plate.fillet(0.8, plate.edges().group_by(bd.Axis.Z)[0])
    ear = _ear(-BACK_T, 0)
    ear = ear.fillet(0.8, ear.edges().group_by(bd.Axis.Z)[0])
    for e in _mirror4(bd.Pos(HORN_X, 0, 0) * ear):
        plate = plate + e

    # sensor pad: raised ring on the skin side, window through
    ring = bd.Pos(0, 0, -BACK_T - 1.0) * bd.Cylinder(8.0, 1.01, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))
    ring = ring.fillet(0.6, ring.edges().group_by(bd.Axis.Z)[0])
    plate = plate + ring
    window = bd.Pos(0, 0, -BACK_T - 2) * bd.extrude(bd.RectangleRounded(SENSOR_W, SENSOR_H, 1.5), amount=BACK_T + 3)
    plate = plate - window

    # 4 screw holes with head recesses (skin side)
    cuts = []
    for sx in (-1, 1):
        for sy in (-1, 1):
            p = (sx * HORN_X, sy * SCREW_Y)
            cuts.append(bd.Pos(*p, -BACK_T - 0.1) * bd.Cylinder(
                SCREW_CLEAR / 2, BACK_T + 0.2, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN)))
            cuts.append(bd.Pos(*p, -BACK_T - 0.1) * bd.Cylinder(
                SCREW_HEAD_D / 2, SCREW_HEAD_DEPTH + 0.1, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN)))
    plate = plate - cuts

    return plate


@model
def back_cover():
    plate = back_cover_body()
    plate.label = "back_cover"
    return _material(plate)


def button_cap_body():
    """Cap built along +Z: flange (inside), stem out through the wall."""
    flange = bd.Cylinder(2.85, 0.9, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))
    stem_len = (WALL - 1.0) + 0.8          # wall left after the counterbore + 0.8 mm proud
    stem = bd.Pos(0, 0, 0.9) * bd.Cylinder(1.55, stem_len, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))
    cap = flange + stem
    cap = cap.fillet(0.5, cap.edges().group_by(bd.Axis.Z)[-1])
    return cap


@model
def button_cap():
    cap = button_cap_body()
    cap.label = "button_cap"
    return _material(cap)


def _cap_assembled():
    # flange sits in the counterbore: inner face 0.1 mm proud of the cavity wall
    return bd.Pos(CAV_W / 2 + 0.1, BTN_Y, BTN_Z) * bd.Rot(0, 90, 0) * button_cap().shape


@model
def assembly():
    shell = top_shell().shape
    cover = back_cover().shape
    cap = _cap_assembled()
    block = bd.Box(BLOCK_W, BLOCK_H, BLOCK_T, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))
    block.label = "component_block"
    block.color = "#3d8a5a80"
    cap.label = "button_cap"
    cap.color = "#c8332b"
    shell.label, cover.label = "top_shell", "back_cover"
    return bd.Compound(children=[shell, cover, cap, block])


# ---- print orientation (what to load into the slicer)
@model
def top_shell_print():
    s = bd.Rot(180, 0, 0) * top_shell().shape
    s = bd.Pos(0, 0, -s.bounding_box().min.Z) * s
    s.label = "top_shell"
    return _material(s)


@model
def back_cover_print():
    s = bd.Rot(180, 0, 0) * back_cover().shape
    s = bd.Pos(0, 0, -s.bounding_box().min.Z) * s
    s.label = "back_cover"
    return _material(s)


if __name__ == "__main__":
    top_shell()
    back_cover()
    button_cap()
    assembly()
    top_shell_print()
    back_cover_print()
