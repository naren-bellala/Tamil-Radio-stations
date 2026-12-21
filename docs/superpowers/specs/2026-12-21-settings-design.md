# Settings sheet: radio sounds and theme (design)

## Why
Preferences are growing. Radio sounds always play (the Touch sounds rule was dropped on
purpose), so people need a way to turn them off. The theme choice should live in one place
that keeps working as more themes are added. Light and dark versions would be future
themes, not part of this change.

## Goals
- A **Settings** pop-up sheet with:
  - **Theme:** one choice per theme in the theme list, the current one checked. Picking
    one switches straight away.
  - **Radio sounds:** an on/off switch, on by default.
  - The app version as a footer.
- A theme list in code. Adding a theme later means adding one entry plus the theme itself,
  and it shows up in Settings automatically.

## Non-goals
- New themes (light, dark or anything else).
- A separate settings screen.
- Changes to the web player.

## Anti-goals
- Playback, recording or casting stopping or restarting when the theme changes.
- Losing the theme people have already chosen.

## Approaches
1. **Theme list (picked).** A `Themes` list of entries, each with an id, a label and how
   the theme is shown. Settings is built from the list. MainActivity switches by id.
2. **Fixed Modern/Radio toggle.** Quickest, but has to be redone when a third theme
   arrives.
3. **One shared skin interface for every theme, Modern included.** Cleanest for many full
   skins, but rebuilds the main screen now for themes that don't exist yet. Option 1 can
   grow into this later.

The user picked option 1 and a pop-up sheet, so the radio stays in view.

## Design
- **Theme list.** `Themes.kt`:
  - `Theme(id, label)` with `Themes.all = [modern "Modern", radio "Radio"]`.
  - `Themes.saved(ctx)` / `Themes.save(ctx, id)` use the existing prefs ("radio" / "look").
  - Unknown or missing ids fall back to modern.
- **Switching.** `setLook(radio: Boolean)` becomes `setTheme(id: String)`. It shows each
  theme the way it does today: Modern is `modernRoot`, Radio is `RadioSkin`.
- **Sounds setting.**
  - `RadioSounds.enabled` is stored in prefs "radio" / "sounds" (default true).
  - It is read once in `init` and kept in memory.
  - `play()` returns early when it's off.
- **Opening Settings.**
  - A gear button in the Modern top bar.
  - A "⚙ SETTINGS" tag on the Radio name plate, next to "◐ MODERN LOOK".
  - Both open the same sheet.
  - The existing look shortcuts stay.
- **The sheet.**
  - An `AlertDialog` built in code, matching the Sleep and Speaker dialogs.
  - Theme choices are a radio-button group built from `Themes.all`.
  - A `Switch` for "Radio sounds".
  - A "Close" button.
  - The sheet closes when a theme is picked.
- **Tests.**
  - Unit tests for `Themes` (labels and ids, fallback).
  - Unit tests for the sounds toggle (off → play does nothing, setting saved).

## Left to the builder
- The gear icon drawable.
- Exact spacing.
- Whether the theme choice plays a KEY sound.
