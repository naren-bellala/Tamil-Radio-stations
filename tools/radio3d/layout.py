"""Where everything sits on the radio, and where the camera puts it.

Units are "stage pixels": the set is drawn on a stage W x H of them and scaled to fit a screen.
Rects are (x, y, w, h) on the cabinet's front, measured from its top-left corner.
"""

STATIONS = 5
AMBER, RED, BLUE, VIOLET = (1, .62, .13), (1, .12, .04), (.1, .45, 1), (.6, .25, 1)
KEY_LAMPS = [RED, AMBER, BLUE, AMBER, VIOLET]        # in the app's station order

FULL = ["SCHEDULE", "TAPES", "SLEEP", "CAST", "SHARE", "WRONG"]
WEB = ["SCHEDULE", "SLEEP", "SHARE", "WRONG"]

PHONE = dict(
    stage=(390, 752), front=(346, 650), origin=(22, 88), frame=13, radius=34, depth=1.9, slats=6,
    cam=(-.9, 14, 2.3), aerial=(.12, 66, .95), handle=(.56, 2.0, .60, .17), light=1.4,
    plate=(16, 16, 314, 44), lamp=(35, 32), name=(56, 21, 146, 34), clock=(208, 25, 80, 26), cog=(309, 38, 14),
    dialp=(16, 66, 314, 122), meters=[(24, 73, 144, 48), (178, 73, 144, 48)], dial=(24, 128, 298, 53),
    nowp=(16, 194, 314, 122), logo=(25, 211, 88, 88), screen=(123, 202, 199, 106),
    ctlp=(16, 322, 314, 74), play=(26, 347, 80, 40), rec=(116, 347, 62, 40), wheel=(196, 351, 124, 32),
    volp=(16, 402, 314, 104), knob=(72, 440, 32), grille=(132, 412, 188, 84),
    swp=(16, 512, 314, 64), keys=[(21 + i * 61.7, 582, 57.2, 50) for i in range(STATIONS)], names=FULL)

WIDE = dict(
    stage=(1140, 648), front=(1080, 512), origin=(30, 120), frame=18, radius=44, depth=3.0, slats=6,
    cam=(-1.5, 19, 2.6), aerial=(.1, 76, 2.5), handle=(.5, 4.7, .86, .26), light=2.2,
    plate=(22, 22, 1036, 46), lamp=(50, 38), name=(400, 26, 300, 38), clock=(880, 30, 122, 30), cog=(1032, 45, 16),
    dialp=(22, 76, 1036, 100), meters=[(32, 85, 134, 82), (176, 85, 134, 82)], dial=(322, 86, 726, 80),
    nowp=(22, 184, 520, 154), logo=(35, 198, 126, 126), screen=(178, 197, 352, 128),
    ctlp=(554, 184, 504, 88), play=(568, 212, 104, 48), rec=(688, 212, 84, 48), wheel=(794, 216, 248, 40),
    volp=(554, 280, 504, 126), bat=1.35, knob=(628, 332, 40), grille=(712, 292, 334, 102),
    swp=(554, 414, 504, 78), keys=[(25 + i * 105, 349, 96, 140) for i in range(STATIONS)], names=FULL)

LAYOUTS = {
    "phone": PHONE, "wide": WIDE,
    # The web player can't record or cast: no RECORD, TAPES or CAST.
    "web_phone": dict(PHONE, rec=None, play=(26, 347, 104, 40), wheel=(150, 351, 170, 32), names=WEB),
    "web_wide": dict(WIDE, rec=None, play=(568, 212, 150, 48), wheel=(742, 216, 300, 40), names=WEB),
}

# How far each surface stands out from the front (1 = 100 stage pixels).
PLATE, METAL, CREAM = .06, .07, .06
KEY_UP, KEY_DOWN = .19, .10
BUTTON_UP, BUTTON_DOWN = METAL + .16, METAL + .07
KNOB_CAP = CREAM + .25
RIB = .05                  # one rib of the thumbwheel
WHEEL_FRAMES = 5
ROOM = (2.4, 1.9)          # the room picture, in stage widths and heights


def switches(L):
    x, y, w, h = L["swp"]
    n = len(L["names"])
    return [(x + w * (i + .5) / n, y + h * .37) for i in range(n)]


def projector(L):
    """Front-of-cabinet point at depth f -> stage pixels, as the camera sees it."""
    W, H = L["front"]; ox, oy = L["origin"]; cx, D, up = L["cam"]
    px, py = W / 2 + cx * 100, -up * 100

    def at(x, y, f=0.0):
        k = D / (D - f)
        return ox + px + (x - px) * k, oy + py + (y - py) * k
    return at


def export(L):
    """What the apps need: stage size, and each part's place on it."""
    at = projector(L)

    def rect(r, f=0.0, grow=(0, 0, 0, 0)):
        x, y, w, h = r; l, t, rr, b = grow
        x0, y0 = at(x, y, f); x1, y1 = at(x + w, y + h, f)
        return [round(v, 2) for v in (x0 - l, y0 - t, x1 - x0 + l + rr, y1 - y0 + t + b)]

    kx, ky, kr = L["knob"]; gx, gy, gr = L["cog"]; lx, ly = L["lamp"]; sx, sy, sw, sh = L["swp"]
    cell = sw / len(L["names"])
    side = lambda k: min(k[2] - 10, k[3] - 13)          # logos are square
    key_logo = lambda k: (k[0] + (k[2] - side(k)) / 2, k[1] + 3.5, side(k), side(k))
    ctl = lambda r: rect(r, METAL, (6, 3, 6, 12))
    out = dict(
        w=L["stage"][0], h=L["stage"][1], room=list(ROOM), wheelFrames=WHEEL_FRAMES, wheelPitch=RIB * 100,
        name=rect(L["name"], PLATE), clock=rect(L["clock"], PLATE), lamp=rect((lx - 13, ly - 13, 26, 26), PLATE),
        onAir=rect((lx - 18, L["plate"][1] + L["plate"][3] - 14, 36, 11), PLATE),
        cog=rect((gx - gr - 5, gy - gr - 5, 2 * gr + 10, 2 * gr + 10), PLATE + .1),
        meters=[rect(m, METAL) for m in L["meters"]], dial=rect(L["dial"], METAL),
        logo=rect((L["logo"][0] + 3, L["logo"][1] + 3, L["logo"][2] - 6, L["logo"][3] - 6), METAL + .0875),
        screen=rect(L["screen"], METAL),
        play=ctl(L["play"]), playFace=[rect(L["play"], BUTTON_UP), rect(L["play"], BUTTON_DOWN)],
        playCap=rect((L["play"][0] - 10, L["ctlp"][1] + 5, L["play"][2] + 20, 14), METAL),
        wheel=rect(L["wheel"], METAL, (2, 2, 2, 2)),
        wheelCap=rect((L["wheel"][0], L["ctlp"][1] + 5, L["wheel"][2], 14), METAL),
        knob=rect((kx - kr - 9, ky - kr - 9, 2 * kr + 18, 2 * kr + 18), CREAM),
        knobCap=rect((kx - kr * .8, ky - kr * .8, kr * 1.6, kr * 1.6), KNOB_CAP), knobRadius=round(kr, 2),
        volumeCap=rect((kx - kr - 18, ky + kr + 6, 2 * kr + 36, 13), CREAM),
        switches=[dict(name=n, box=rect((sx + cell * i, sy, cell, sh), CREAM), art=rect((sx + cell * i, sy + 1, cell, sh - 2), CREAM),
                       label=rect((sx + cell * i, sy + sh * .69, cell, sh * .29), CREAM)) for i, n in enumerate(L["names"])],
        keys=[dict(box=rect(k, .07, (3, 3, 3, 5)), logo=[rect(key_logo(k), KEY_UP), rect(key_logo(k), KEY_DOWN)],
                   text=[rect((k[0], k[1] + k[3] - 48, k[2], 32), f) for f in (KEY_UP, KEY_DOWN)] if k[3] > 90 else None) for k in L["keys"]],
        tag=rect((L["front"][0] * L["handle"][0] - 61, -20, 122, 18)))
    if L["rec"]:
        r = L["rec"]
        cx, cy = r[0] + r[2] / 2, r[1] + r[3] / 2
        out.update(rec=ctl(r), recDot=rect((cx - 9, cy - 9, 18, 18), BUTTON_DOWN + .02), recCap=rect((r[0] - 6, L["ctlp"][1] + 5, r[2] + 12, 14), METAL))
    return out
