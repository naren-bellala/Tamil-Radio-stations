"""Packs the renders from build.sh: pictures for the Android app, and where things sit."""
import json, os, sys
from PIL import Image, ImageChops, ImageDraw, ImageFilter
import layout as G

work = sys.argv[1]
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
res = os.path.join(root, "app", "src", "main", "res")
os.makedirs(os.path.join(res, "raw"), exist_ok=True)


def pack(key, save):
    L = G.LAYOUTS[key]; E = G.export(L)
    shot = lambda p: Image.open(os.path.join(work, f"{key}-{p}.png")).convert("RGBA")
    off, on = shot("off"), shot("on"); s = off.width / E["w"]
    px = lambda r: tuple(round(v * s) for v in (r[0], r[1], r[0] + r[2], r[1] + r[3]))
    save("", off, 88)
    # Only the pieces that change are used from the "on" picture, so the rest is left empty.
    lit = Image.new("RGBA", on.size, (0, 0, 0, 0))
    # Each fades out at its edges, so a neighbour's shadow or glow isn't cut off in a line.
    for r in [E["lamp"], E["play"], *([E["rec"]] if "rec" in E else []), *(q["art"] for q in E["switches"]), *(q["box"] for q in E["keys"])]:
        x0, y0, x1, y1 = px(r); piece = on.crop((x0, y0, x1, y1)); soft = round(1.5 * s)
        fade = Image.new("L", piece.size, 0)
        ImageDraw.Draw(fade).rectangle([soft, soft, piece.width - soft, piece.height - soft], fill=255)
        piece.putalpha(ImageChops.multiply(piece.getchannel("A"), fade.filter(ImageFilter.GaussianBlur(soft / 2))))
        lit.paste(piece, (x0, y0))
    assert all(lit.crop(px(q["box"])).getchannel("A").getextrema()[1] for q in E["keys"]), "a station key has no lit picture"
    save("on", lit, 88)
    box = px(E["wheel"]); frames = [shot(f"wheel{i}").crop(box) for i in range(G.WHEEL_FRAMES)]
    # The knob's pictures overlap the case on their left; they fade in, so there's no line where they start.
    ramp = Image.new("L", frames[0].size, 255); edge = round(4 * s)
    for x in range(edge): ramp.paste(round(255 * x / edge), (x, 0, x + 1, ramp.height))
    for f in frames: f.putalpha(ImageChops.multiply(f.getchannel("A"), ramp))
    strip = Image.new("RGBA", (frames[0].width, frames[0].height * len(frames)))
    for i, f in enumerate(frames): strip.paste(f, (0, i * f.height))
    save("wheel", strip, 88)
    return E


def saver(folder, pattern):
    def save(part, image, quality):
        image.save(os.path.join(folder, pattern(part) + ".webp"), quality=quality, method=6)
    return save


app = {}
for form in ("phone", "wide"):
    app[form] = pack(form, saver(os.path.join(res, "drawable-nodpi"), lambda p, f=form: "radio_" + f + ("_" + p if p else "")))
    room = Image.open(os.path.join(work, form + "-room.png")).convert("RGB")
    room.save(os.path.join(res, "drawable-nodpi", f"radio_{form}_room.webp"), quality=92, method=6)
with open(os.path.join(res, "raw", "radio_stage.json"), "w") as f:
    json.dump(app, f, separators=(",", ":"))
