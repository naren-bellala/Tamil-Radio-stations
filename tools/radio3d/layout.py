"""Where everything sits on the radio, and where the camera puts it.

Sizes are the 3D model's own millimetres. Rects are (x, y, w, h) on the cabinet's front, measured
from its top-left corner. `export` turns them into "stage pixels" (`px` of them to a millimetre),
the size each set is drawn at before it's scaled to a screen.
"""

import math

STATIONS = 5
# Each station's own button colour (Mirchi, Suryan, Radio City, Big FM, Hello): dim when off, lit when picked.
KEY_COLOURS = [0xc8281e, 0xeea018, 0x2468c0, 0xe08a1c, 0xb060b8]

FULL = ["SCHEDULE", "TAPES", "SLEEP", "CAST", "SHARE", "WRONG"]


def grid(xs, ys):
    return [(x, y) for y in ys for x in xs]


# The tall set, for upright phones: the model's parts, stacked.
PHONE = dict(
    px=2, stage=(202, 310), front=(184, 264), origin=(2, 34), depth=95, radius=(14, 9),
    cam=(-35, 700, 115), light=1,
    creams=[(6.6, 6.6, 170.8, 62), (6.6, 71, 170.8, 158.5)], sages=[(6.6, 232, 170.8, 25.4)],
    walnuts=[(6, 68.9, 172, 1.8), (6, 229.8, 172, 1.9)], heads=[],
    lamp=(16, 14), onair=(6.5, 18.6, 19, 4), name=(30, 9.5, 76, 13), clock=(112, 10, 44, 12), cog=(167, 16),
    bezel=(9, 25.5, 166, 42), meters=[(12, 28.5, 78.6, 15.6), (93.4, 28.5, 78.6, 15.6)], dial=(12, 47.4, 160, 17.4),
    nowp=(9, 73.5, 166, 62), display=(13.5, 79, 157, 51), logo=(18, 83.5, 42, 42), screen=(61, 79, 109.5, 51),
    ctlp=(9, 138, 166, 44), capy=145.4, play=(13, 153.8, 36, 16), rec=(53, 153.8, 27, 16), count=(88.5, 153.8, 30, 12),
    knob=(150.6, 161.3), kscale=1.2, volume=(88.5, 169.6, 30, 10), grille=(87, 186, 85.5, 38.5),
    names=FULL, toggles=grid((21.5, 46.5, 71.5), (191.5, 213)), cell=24.5, bat=1,
    keys=[dict(button=(12.1 + i * 33.2, 237.2, 27, 13.6), row=None) for i in range(STATIONS)],   # just the buttons, side by side
    handle=(104, .70), aerial=(21, 167, .72), side=104, sider=22, sideout=17.3, tag=(69, -12, 70, 9))

# The wide set, for tablets, laptops and phones on their side: the model as it was designed.
WIDE = dict(
    px=3, stage=(391, 299), front=(360, 252), origin=(8, 40), depth=107, radius=(14, 9),
    cam=(-60, 950, 130), light=1.35,
    creams=[(6, 5.8, 348, 53.4), (181.7, 62.3, 172.3, 184.3)], sages=[(6, 62.3, 172.3, 184.3)],
    walnuts=[(6, 59.3, 348, 2.9), (178.4, 62, 3.2, 185)],
    heads=[("STATION PRESET SELECTOR", (30, 65.5, 124, 8)), ("ON AIR NOW", (62, 73.5, 60, 6)), ("NOW PLAYING", (218, 65, 100, 8))],
    lamp=(336, 14), onair=(324, 18.8, 24, 4), name=(122, 9, 116, 14.5), clock=(248, 10, 66, 12.6), cog=(22, 16),
    bezel=(12.7, 26.1, 334.6, 29.1), meters=[(17, 30.1, 38.6, 21.3), (60.2, 30.1, 38.6, 21.3)], dial=(104.4, 30.1, 238.4, 21.3),
    nowp=(186.9, 74.4, 161.8, 73.1), display=(192.4, 80.5, 150.8, 61), logo=(198.4, 86.5, 49, 49), screen=(249, 80.5, 94.2, 61),
    ctlp=(186.9, 151.2, 161.8, 42), capy=157.4, play=(192, 165.8, 36, 16), rec=(234, 165.8, 26, 16), count=(267, 165.8, 30, 12),
    knob=(326, 173.6), kscale=1.12, volume=(267, 181.2, 30, 9.3), grille=(259, 197.5, 87, 43.5),
    names=FULL, toggles=grid((199, 222, 245), (204, 226)), cell=22, bat=1,
    keys=[dict(button=(17.2, y - 7.2, 20.5, 14.5), row=(46.1, y - 13.1, 122.9, 26.2)) for y in (97.5, 129.2, 160.9, 192.6, 224.3)],
    handle=(180, 1), aerial=(40, 320, 1), side=65.6, sider=20, sideout=24, tag=(145, -13, 70, 8.5))

LAYOUTS = {"phone": PHONE, "wide": WIDE}

# How far each surface stands out from the front, in mm.
PLATE, WINDOW, LABEL = 2, 1.3, 1.1
KEY_UP, KEY_DOWN = 7, 2.6          # a station's button, and STOP / PLAY and RECORD
# The volume knob in the CAD model, before kscale: how high its cap stands, the radius of its base, cap and scale.
# It's drawn flatter than the model (KNOB_FLAT), so its base and ribbed ring show all round the cap.
KNOB_CAP, KNOB_R, KNOB_CAP_R, KNOB_SCALE_R, KNOB_FLAT = 18.6, 15.5, 12.3, 19.4, .38
# The tuning knob on the right-hand side: how far back it sits, and its ribs.
SIDE_BACK, SIDE_RIBS = 34, 26
WHEEL_FRAMES = 6                   # pictures of it turning through one rib
ROOM = (2.4, 1.9)                  # the room picture, in stage widths and heights


def projector(L):
    """Front-of-cabinet point (mm) at depth f -> stage pixels, as the camera sees it."""
    W, H = L["front"]; ox, oy = L["origin"]; cx, D, up = L["cam"]
    px, py = W / 2 + cx, -up

    def at(x, y, f=0.0):
        k = D / (D - f)
        return (ox + px + (x - px) * k) * L["px"], (oy + py + (y - py) * k) * L["px"]
    return at


def side_box(L):
    """The part of the picture the side knob covers, out to the stage's edge."""
    at = projector(L); W = L["front"][0]; y = L["side"]; r = L["sider"] + 2
    x0, y0 = at(W, y - r, -SIDE_BACK + r); x1, y1 = at(W, y + r, -SIDE_BACK - r)
    y0 = min(y0, at(W, y - r, -SIDE_BACK - r)[1]); y1 = max(y1, at(W, y + r, -SIDE_BACK + r)[1]); x0 = at(W - 11, y)[0]   # a little of the case, to blend into
    return [round(v, 2) for v in (x0, y0, L["stage"][0] * L["px"] - x0, y1 - y0)]


def export(L):
    """What the apps need: stage size, and each part's place on it."""
    at = projector(L)

    def rect(r, f=0.0, grow=0):
        x, y, w, h = r
        x0, y0 = at(x - grow, y - grow, f); x1, y1 = at(x + w + grow, y + h + grow, f)
        return [round(v, 2) for v in (x0, y0, x1 - x0, y1 - y0)]
    around = lambda p, r: (p[0] - r, p[1] - r, 2 * r, 2 * r)

    def key(k):
        b, r = k["button"], k["row"]
        if not r: return dict(box=rect((b[0] - 3.1, b[1] - 3, b[2] + 6.2, b[3] + 8)), button=rect(b, KEY_UP))
        tall = r[3] > 20
        side = r[3] - (8 if tall else 5); lx = r[0] + (r[3] - side) / 2 + .3; tx = lx + side + 3.5
        end = 30 if tall else 27; right = r[0] + r[2] - 4
        line = lambda y, h, w: rect((tx, r[1] + r[3] * y, w, r[3] * h), LABEL)
        x0, y0 = min(b[0], r[0]) - 3.4, min(b[1], r[1]) - 1.2
        return dict(box=rect((x0, y0, r[0] + r[2] + 1.2 - x0, max(b[1] + b[3], r[1] + r[3]) + (2.2 if tall else 1.4) - y0)), button=rect(b, KEY_UP),
                    logo=rect((lx, r[1] + (r[3] - side) / 2, side, side), LABEL),
                    title=line(.15, .40, right - tx - end), show=line(.545, .36, right - tx - end), till=rect((right - end + 1, r[1] + r[3] * .2, end - 1, r[3] * .6), LABEL))

    lx, ly = L["lamp"]; cell = L["cell"]; cap = lambda r, g=6: rect((r[0] - g, L["capy"], r[2] + 2 * g, 4.5), PLATE)
    ks = L["kscale"]; knob = around(L["knob"], KNOB_SCALE_R * ks + .3); W = L["front"][0]; k = 1 / (1 + SIDE_BACK / L["cam"][1])
    wx, wy, ww, wh = side_box(L); mid = wy + wh / 2; reach = (2 * L["sider"] + 21) * L["px"]; mark = (2 * L["sider"] + 7) * L["px"]; mx, _, mw, _ = rect((W - 6.2, 0, 4.8, 1), 3)
    out = dict(
        w=L["stage"][0] * L["px"], h=L["stage"][1] * L["px"], room=list(ROOM),
        name=rect(L["name"], 1.5), clock=rect(L["clock"], .6), lamp=rect(around(L["lamp"], 5)), onAir=rect(L["onair"]),
        cog=rect(around(L["cog"], 8.6), 5), heads=[dict(text=t, box=rect(r)) for t, r in L["heads"]],
        meters=[rect(m, WINDOW) for m in L["meters"]], dial=rect(L["dial"], WINDOW),
        display=rect(L["display"], 2.2), logo=rect(L["logo"], 2.2), screen=rect(L["screen"], 2.2),
        play=rect(L["play"], PLATE, 2.6), playFace=[rect(L["play"], KEY_UP), rect(L["play"], KEY_DOWN + 1)], playCap=cap(L["play"]),
        # The side knob: its pictures, where a finger can roll it, and the strip of case that says so.
        wheel=side_box(L), wheelHit=[wx, round(mid - reach / 2, 2), ww, reach], tuneMark=[mx, round(mid - mark / 2, 2), mw, mark],
        wheelFrames=WHEEL_FRAMES, wheelPitch=round(2 * math.pi * L["sider"] / SIDE_RIBS * k * L["px"], 3),
        knob=rect(knob, PLATE), knobCap=rect(around(L["knob"], KNOB_CAP_R * ks), PLATE + KNOB_CAP * ks * KNOB_FLAT), knobRadius=round(KNOB_R * ks * L["px"], 2),
        volumeText=rect(L["volume"], 2.4),
        switches=[dict(name=n, box=rect((x - cell / 2, y - 7, cell, 22)), art=rect((x - 9.5, y - 7, 19, 17.6)),
                       label=rect((x - cell / 2, y + 11, cell, 4.4))) for n, (x, y) in zip(L["names"], L["toggles"])],
        keys=[key(k) for k in L["keys"]], tag=rect(L["tag"]))
    if L["rec"]:
        r = L["rec"]; mid = (r[0] + r[2] / 2, r[1] + r[3] / 2)
        out.update(rec=rect(r, PLATE, 2.6), recDot=rect(around(mid, 3.3), KEY_DOWN + 1.5), recCap=cap(r, 4), count=rect(L["count"], 2.4), countCap=cap(L["count"], 1))
    return out
