# The Radio look as a 3D object: design

**Why:** the Radio look read as flat panels. The user wants a retro set with real depth, seen whole.

**Approved:** the rendered mockups (phone and wide), for Android and web, with one change: the aerial
sits partly folded, low along the top, so there's little empty space above the radio.

**Second version (3.2, approved from a preview):** a stitched leather handle, sage painted case, walnut top
and dividers, cream panels, gold logo frame, larger key lamps, and the aerial on the left. No screws, and
no switches for things the app can't do.

**Third version (3.2, approved from previews):** the user's own CAD radio. The wide set follows its layout; the
tall one stacks the same parts for upright phones. The brass tube, knobs, switches, handle and aerial are the
CAD model's meshes (`parts.npz`); the case, panels, dial, keys and speaker are rebuilt to its sizes and colours.
Kept as it was, at the user's request: each station's coloured button is dim when off, and stays pressed in and
lit when picked. RECORD has a time counter.

**Android only from here (at the user's request; the web player keeps the look above):** tuning moves to the ribbed
knob on the right side, on both sets, and is rolled up and down. What shows it turns: its ribs move under the finger;
"▲ TUNE ▼" is on the case beside it, with the arrow lit the way it turns; and until it's been used once, it rolls a
little by itself when the radio opens. The volume knob takes the old tuning knob's place, the speaker is wider, and
Big FM's button is square like the rest. The brass tube is gone: the logo sits on the display, which now fills the panel.
Both knobs were too small for a finger, so they grew and the case got a little taller. The volume knob ignores taps and
brushes: it turns once a finger has moved 6 dp round it.
It looks like the CAD model's: a silver base, a dark ribbed ring, a cap with three turned lines and a dark pointer, and
41 marks round it.
The bigger knob had stretched STOP / PLAY and RECORD, so they went back to their old height. The tall set's station
rows gave way to one row of the coloured buttons, without names, to keep it short; the wide set keeps its rows.
The volume's percentage was small dark print on the plate; it's now lit in a window of its own under REC TIME.
The knobs vibrate (`KnobFeel.kt`): a click per station, a light tick per volume step, a bump at either end. Settings
has a switch for it, on by default and hidden on devices that can't vibrate.
The part-raised aerial looked stuck halfway, so it's now slid shut and folded flat behind the handle, its tip in a
clip. The wide set lost the empty space above it. Raising it by hand may come later.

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
  It also renders the room (wall, table, the radio's shadow).
- The camera looks straight ahead from above with a shifted lens, so the front stays a true rectangle and
  the renderer can export exactly where each control lands (`radio_stage.json`, `stage.js`).
- Lettering, needles, the knobs' marks, logos and show details are drawn live over the picture.
- Two layouts, phone and wide, scaled to fit. On Android a sideways screen gets the wide one and any other the
  tall one; on the web, whichever reads larger is used.
- The web set has no RECORD, TAPES or CAST.

## Moved
- Presets are five station rows with what's on. The Schedule sheet starts with the same, with progress bars.
- Tablets: the built-in tape deck becomes the TAPES switch and drawer.
- The recording counter shows on the display's bottom line.
