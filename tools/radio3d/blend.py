"""Saves the set render.py has built as a Blender file for editing by hand: grouped by control, named, in millimetres."""
import os
from mathutils import Vector

STATIONS = ["Radio Mirchi", "Suryan FM", "Radio City", "Big FM", "Hello FM"]
NOTES = """TAMIL RADIO: {name} radio

Each control is a collection in the Outliner (top right). Sizes are real millimetres.
F12 renders the picture the app uses. Numpad 0 looks through its camera.

FREE TO CHANGE: shapes, colours, materials, textures. Add or remove pieces as you like.

TELL CLAUDE IF YOU MOVE OR RESIZE A CONTROL: its touch area and lettering in the app have to move too.

NOT IN THIS FILE, because the app draws them live: lettering, logos, needles, the marks round the volume
knob and its pointer, the dial's scale.

This shows everything switched off. The lit station buttons, the pressed keys and the switches in their
other position are made from these when the pictures are rebuilt.

The camera, lights, table and wall can't be clicked by accident. To change them, turn on the
Selectable arrow beside them in the Outliner's filter menu.
"""


def save(bpy, L, U, H, out):
    sc = bpy.context.scene; W = L["front"][0]; bpy.context.view_layer.update()

    def mm(o):
        q = [o.matrix_world @ Vector(c) for c in o.bound_box]; xs = [v.x / U + W / 2 for v in q]; ys = [H - v.z / U for v in q]
        return min(xs), min(ys), max(xs), max(ys)
    around = lambda p, r: (p[0] - r, p[1] - r, 2 * r, 2 * r)
    places = [("Volume knob", around(L["knob"], 17.5 * L["kscale"])), ("Settings knob", around(L["cog"], 9)), ("On Air lamp", around(L["lamp"], 5)),
              ("Name plate", L["name"]), ("Clock", L["clock"]), ("Stop-Play button", L["play"]), ("Sleep button", L["sleep"]), ("Sleep timer window", L["timer"]), ("Volume window", L["volume"]),
              ("Speaker", L["grille"]), ("Display", L["display"]), ("Stream meter", L["meters"][0]), ("Volume meter", L["meters"][1]), ("Tuning dial", L["dial"])]
    places += [("Switch " + n.title(), (x - 9.5, y - 7, 19, 17)) for n, (x, y) in zip(L["names"], L["toggles"])]
    places += [("Station " + n, (k["button"][0], k["row"][1], k["row"][0] + k["row"][2] - k["button"][0], k["row"][3]) if k["row"] else k["button"]) for n, k in zip(STATIONS, L["keys"])]

    def group(o):
        if o.type in ("LIGHT", "CAMERA"): return "Camera and lights"
        if o.name.startswith("Plane"): return "Room"
        if o.name.startswith("drum"): return "Tuning knob"
        x0, y0, x1, y1 = mm(o)
        if y1 < 1.5: return "Aerial" if o.name.startswith("aerial") else "Case" if o.name.startswith("top") else "Handle"
        for name, (x, y, w, h) in places:
            if x0 >= x - 5 and y0 >= y - 5 and x1 <= x + w + 5 and y1 <= y + h + 5: return name
        return "Case"

    groups = {}
    for o in list(sc.collection.objects): groups.setdefault(group(o), []).append(o)

    def join(objs):
        bpy.ops.object.select_all(action="DESELECT")
        for o in objs: o.select_set(True)
        bpy.context.view_layer.objects.active = objs[0]; bpy.ops.object.join(); return objs[0]
    # The speaker's wires and the handle's stitches are one piece each, not dozens.
    material = lambda o: o.data.materials[0].name
    for name, m in (("Speaker", "mesh"), ("Handle", "thread")):
        many = [o for o in groups[name] if o.type == "MESH" and material(o) == m]; rest = [o for o in groups[name] if o not in many]
        groups[name] = rest + [join(many)]
    for i, n in enumerate(STATIONS): bpy.data.materials[f"key{i}"].name = n + " button colour"
    plain = {"glass": "black glass", "steel": "frame", "groove": "dark groove", "turned": "turned lines", "spun": "cap", "volume": "base and ribbed ring", "drum": "ribbed drum", "mesh": "wires", "thread": "stitches"}
    for name in sorted(groups):
        c = bpy.data.collections.new(name); sc.collection.children.link(c); fixed = name in ("Camera and lights", "Room")
        for o in groups[name]:
            for old in list(o.users_collection): old.objects.unlink(o)
            c.objects.link(o); o.hide_select = fixed
            if fixed: continue
            # Turn and scale about the piece's own middle. (The case keeps its origin: its paint and grain follow it.)
            if name != "Case" and o.location.length == 0:
                o.select_set(False); mid = sum((Vector(v) for v in o.bound_box), Vector()) / 8
                for v in o.data.vertices: v.co -= mid
                o.location = mid
            m = material(o); o.name = f"{name}: " + ("coloured button" if "button colour" in m else plain.get(o.name.split(".")[0], plain.get(m.split(".")[0], m.split(".")[0])))
    for o in groups["Tuning knob"]: o.visible_camera = True
    sc.unit_settings.system = "METRIC"; sc.unit_settings.scale_length = .001 / U; sc.unit_settings.length_unit = "MILLIMETERS"
    kind = "wide" if L["front"][0] > L["front"][1] else "tall"
    bpy.data.texts.new("READ ME").write(NOTES.format(name=kind)); sc.name = f"Tamil Radio ({kind})"; sc.render.filepath = "//radio.png"
    for win in getattr(bpy.context.window_manager, "windows", []):
        for a in win.screen.areas:
            if a.type == "VIEW_3D": a.spaces[0].region_3d.view_perspective = "CAMERA"; a.spaces[0].shading.type = "MATERIAL"
    bpy.ops.object.select_all(action="DESELECT")
    bpy.ops.wm.save_as_mainfile(filepath=os.path.abspath(out), compress=True)
