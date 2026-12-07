import build123d as bd
def overlap_volume(a, b):
    r = a & b
    return sum(s.volume for s in r.solids()) if r is not None else 0.0
import quakeband_case_v3 as q

shell = q.top_shell().shape
cover = q.back_cover().shape
cap = q._cap_assembled()
block = bd.Box(q.BLOCK_W, q.BLOCK_H, q.BLOCK_T, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))
pairs = {"shell/cover": (shell, cover), "shell/cap": (shell, cap), "shell/block": (shell, block),
         "cover/block": (cover, block), "cap/block": (cap, block)}
for k, (a, b) in pairs.items():
    print(k, "overlap mm3 =", round(overlap_volume(a, b), 4), "| min gap mm =", round(a.distance_to(b), 3))
# planted fault: block 1 mm wider must collide with shell
fat = bd.Box(q.BLOCK_W + 1.0, q.BLOCK_H, q.BLOCK_T, align=(bd.Align.CENTER, bd.Align.CENTER, bd.Align.MIN))
print("planted fault shell/fat-block overlap mm3 =", round(overlap_volume(shell, fat), 3))
bb = shell.bounding_box(); print("shell bounds", [round(v, 2) for v in (bb.size.X, bb.size.Y, bb.size.Z)])
print("total height with cover", round(q.BODY_T + q.BACK_T, 2), "+1.0 sensor pad")
print("volumes cm3: shell", round(shell.volume/1000, 2), "cover", round(cover.volume/1000, 2), "cap", round(q.button_cap().shape.volume/1000, 3))
