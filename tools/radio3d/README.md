# The radio's pictures

The Radio look is a real 3D model, rendered once and drawn by the Android app.
The web player keeps its own earlier pictures in `docs/radio/`; commit `be44e49` has the version of these scripts that made them.
Their RECORD button was added later: in that version's `layout.py`, `web_phone` has `rec=(80, 146, 31, 14.5), play=(13, 146, 62, 14.5)`
and `web_wide` has `rec=(257, 161.5, 31, 15), play=(192, 161.5, 60, 15)`, and the counter window is skipped when `count` is None.

- `layout.py`: where every part sits, for the phone and wide sets in the model's millimetres.
- `render.py`: builds the set in Blender and renders it (`off`, `on`, the side knob's six positions, and the room).
- `parts.npz`: the knobs, switch and handle, taken from the owner's CAD model of the radio. (Its raised aerial is in there too,
  but unused: `render.py` draws one folded flat.)
- `pack.py`: writes the app's `drawable-nodpi/radio_*.webp` + `raw/radio_stage.json`.
- `blend.py`: saves a set as a Blender file to edit by hand, grouped and named by control, in millimetres:
  `python render.py phone off 3 28 radio.blend` (or `wide off 2 28`). `build.sh` doesn't read an edited file back in.
- `cad.py`: turns that Blender file into 3MF and OBJ for CAD programs, one closed, coloured object per control:
  `python cad.py radio.blend radio`.
- `build.sh`: does all of it (about 10 minutes on 4 cores).

```sh
pip install bpy pillow      # Blender as a Python module; needs the Python version its wheel is built for
tools/radio3d/build.sh /tmp/radio3d
```

Lettering, needles, the knobs' marks, logos and show details aren't in the pictures: the app draws them on top.
The set has five station rows; a sixth station needs a new one in `layout.py` (and its button colour) and a rebuild.
