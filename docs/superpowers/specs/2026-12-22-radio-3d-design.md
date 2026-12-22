# The Radio look as a 3D object: design

**Why:** the Radio look read as flat panels. The user wants a retro set with real depth, seen whole.

**Approved:** the rendered mockups (phone and wide), for Android and web, with one change: the aerial
sits partly folded, low along the top, so there's little empty space above the radio.

**Second version (3.2, approved from a preview):** a stitched leather handle, sage painted case, walnut top
and dividers, cream panels, gold logo frame, larger key lamps, and the aerial on the left. No screws, and
no switches for things the app can't do.

## Goals
- The whole radio in view on every screen: walnut cabinet with its top visible, chrome aerial, table. No scrolling.
- Real depth from a 3D render, not drawn shadows. Controls still move and work as before.
- Same look on Android and the web player.

## Not changing
Actions, sounds, haptics, Settings, clock choice, TalkBack labels, the Modern look, the schedule and tape drawers.

## Approaches
1. **Pre-rendered set, live parts on top (picked).** Small, fast, works the same everywhere.
2. Live 3D (Filament / three.js): heavier, battery cost, harder to match across platforms.
3. More gradients and shadows on the existing panels: this is what looked flat.

## How
- `tools/radio3d/` holds the layout and a Blender script. It renders each set twice: *off* (switches down,
  keys up, lamps dark) and *on*. A control shows its state by drawing its piece of the *on* picture.
  It also renders the thumbwheel's frames and the room (wall, table, the radio's shadow).
- The camera looks straight ahead from above with a shifted lens, so the front stays a true rectangle and
  the renderer can export exactly where each control lands (`radio_stage.json`, `stage.js`).
- Lettering, needles, the knob's mark, logos and show details are drawn live over the picture.
- Two layouts, phone and wide; whichever reads larger is used, scaled to fit.
- The web set has no RECORD, TAPES or CAST.

## Moved
- Presets are five station keys. What's on at every station heads the Schedule sheet.
- Tablets: the built-in tape deck becomes the TAPES switch and drawer.
- The recording counter shows on the display's bottom line.
