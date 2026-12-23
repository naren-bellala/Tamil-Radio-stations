# The radio's pictures

The Radio look is a real 3D model, rendered once and used by both apps.

- `layout.py`: where every part sits, for the phone and wide sets in the model's millimetres (the web player's have no RECORD, TAPES or CAST).
- `render.py`: builds the set in Blender and renders it (`off`, `on` and the room).
- `parts.npz`: the brass tube, knobs, switch, handle and aerial, taken from the owner's CAD model of the radio.
- `pack.py`: writes `docs/radio/*.webp` + `stage.js`, and the app's `drawable-nodpi/radio_*.webp` + `raw/radio_stage.json`.
- `build.sh`: does all of it (about 10 minutes on 4 cores).

```sh
pip install bpy pillow      # Blender as a Python module; needs the Python version its wheel is built for
tools/radio3d/build.sh /tmp/radio3d
```

Lettering, needles, the knobs' marks, logos and show details aren't in the pictures: the apps draw them on top.
The set has five station rows; a sixth station needs a new one in `layout.py` (and its button colour) and a rebuild.
