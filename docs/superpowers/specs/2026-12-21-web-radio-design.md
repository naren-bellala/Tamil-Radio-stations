# Web player: Radio look and Settings (design)

## Why
iPhone and laptop listeners use the web player. They should get the same Radio look
(சென்னை வானொலி in its wooden cabinet) and the same Settings as Android users.

## Goals
- A **Settings** sheet, opened from a gear in the Modern top bar and from the radio's cog
  knob. It holds:
  - **Theme:** Modern or Radio.
  - **Radio clock:** India time or Your local time.
  - **Radio sounds:** on or off.
- The browser remembers each choice. Modern stays the default.
- **Radio look on phones:** stacked as on the Android phone, inside the rounded wooden bezel
  on a dark wall:
  - the name plate (lamp, சென்னை வானொலி, clock, cog);
  - the STREAM and VOLUME meters and the dial with a gliding needle;
  - the logo with now playing and next;
  - Stop/Play and the FINE TUNE wheel;
  - the volume knob and grille;
  - bat switches for Schedule, Sleep, Share and Wrong show?;
  - the presets with what's on now.
- **Radio look on wide screens (≥ 900px):** presets on the left; controls and now playing
  on the right.
- **Controls:**
  - the dial, presets and wheel change station; the knob sets the volume;
  - on iPhone/iPad, where pages can't set the volume, the knob shows the level and says so;
  - clicks follow the app's sounds (WebAudio), and Radio sounds turns them off.
- Switching looks never stops playback.

## Non-goals
- Recording, tapes or casting on the web.
- Changes to the Modern look beyond the gear.
- New stations or data.

## Anti-goals
- Playback stopping or restarting when the look changes.
- The Modern look getting slower or changing for people who never open Settings.

## Approaches
1. **A second view over the same player (picked).** The radio is its own DOM view
   (`radio.js` and `radio.css`) driven by the same state and actions as the Modern view in
   `app.js`. Its hardware images are crops of the app's artwork.
2. **A separate page (`radio.html`).** Duplicates the player and makes switching reload
   the page, which stops playback.
3. **A canvas drawing.** Hard to make accessible and to lay out on every screen size.

## Design
- **Logic:** `logic.js` gains radio maths (frequency, dial order, stop spacing, steps,
  knob angles), theme and clock lookups, volume ticks and sound synthesis, so Node can test
  them.
- **Hardware images:** `tools/gen_radio_assets.py` crops the app's `radio_hardware.webp`
  into `docs/radio/`:
  - glass, metal, plaque and gold 9-slice tiles, used with CSS `border-image`;
  - the knob, switch, lamps, selected lamp, screw and cloth.
- **Settings:** a `<dialog>` built from the theme list, like the app's sheet. It saves
  `tr.theme`, `tr.clock` and `tr.sounds` in localStorage.
- **Switching:** `app.js` calls the radio view after every render with the same values the
  Modern view shows. The theme class on `<body>` shows one view and hides the other.
- **Schedule:** the radio's Schedule switch opens a sheet holding the existing schedule
  panel, which is moved there and back.
- **Volume:** the radio's volume knob reuses the Modern view's volume handling.
