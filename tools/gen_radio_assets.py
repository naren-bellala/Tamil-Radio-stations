#!/usr/bin/env python3
"""Crops the Android app's radio artwork into the web player's Radio look images.

Run from the repository root: python3 tools/gen_radio_assets.py
Writes docs/radio/*.png. Rects are copied from RadioHardware.kt (Part and Finish).
"""
from PIL import Image

SRC = "app/src/main/res/drawable-nodpi/radio_hardware.webp"
OUT = "docs/radio/"

PARTS = {   # name: (left, top, right, bottom)
    "knob": (1093, 1248, 1249, 1404),
    "selected": (123, 1129, 264, 1270),
    "lamp-red": (123, 659, 263, 767),
    "lamp-amber": (123, 822, 263, 930),
    "lamp-blue": (123, 982, 263, 1090),
    "lamp-violet": (123, 1309, 263, 1417),
    "switch": (1307, 1239, 1360, 1292),
    "screw": (94, 544, 121, 571),
    "cloth": (1517, 1216, 1753, 1436),
}

# 9-slice finishes: x and y are [edge start, edge end, middle start, middle end, edge start, edge end].
FINISHES = {
    "glass": ((294, 321, 775, 790, 941, 967), (640, 665, 681, 742, 762, 786)),
    "gold": ((294, 321, 779, 794, 941, 967), (1126, 1151, 1170, 1220, 1248, 1272)),
    "key": ((1096, 1112, 1120, 1148, 1231, 1247), (1055, 1071, 1075, 1126, 1132, 1148)),
    "metal": ((1060, 1071, 1403, 1428, 1934, 1946), (1009, 1021, 1049, 1150, 1165, 1178)),
    "plate": ((1047, 1052, 1047, 1052, 1047, 1052), (245, 257, 258, 293, 296, 307)),
}


def nine(img, xs, ys):
    """Edges and middle joined into one small image, for CSS border-image."""
    cols = [(xs[0], xs[1]), (xs[2], xs[3]), (xs[4], xs[5])]
    rows = [(ys[0], ys[1]), (ys[2], ys[3]), (ys[4], ys[5])]
    w = sum(b - a for a, b in cols)
    h = sum(b - a for a, b in rows)
    out = Image.new("RGBA", (w, h))
    y = 0
    for r0, r1 in rows:
        x = 0
        for c0, c1 in cols:
            out.paste(img.crop((c0, r0, c1, r1)), (x, y))
            x += c1 - c0
        y += r1 - r0
    return out, (rows[0][1] - rows[0][0], cols[2][1] - cols[2][0], rows[2][1] - rows[2][0], cols[0][1] - cols[0][0])


def main():
    img = Image.open(SRC).convert("RGBA")
    for name, rect in PARTS.items():
        part = img.crop(rect)
        if name == "cloth":   # opaque and busy: much smaller as a JPEG
            part.convert("RGB").save(f"{OUT}{name}.jpg", quality=82, optimize=True)
        else:
            part.save(f"{OUT}{name}.png", optimize=True)
    for name, (xs, ys) in FINISHES.items():
        tile, slices = nine(img, xs, ys)
        tile.save(f"{OUT}{name}.png", optimize=True)
        print(name, tile.size, "slice (top right bottom left):", *slices)


if __name__ == "__main__":
    main()
