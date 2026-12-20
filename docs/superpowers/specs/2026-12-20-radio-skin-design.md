# Radio skin — design

Date: 2026-12-20 · Status: awaiting approval

## Intent

Give the Android app a second look, **Radio**: a retro radio set with a tuning
dial, a moving needle, knobs, push buttons and bat toggle switches. Every
control behaves like the real thing. Users choose between the current look
(**Modern**) and **Radio**. This is a re-skin, not a feature release.

Why: the owner wants the app to feel like a physical radio while keeping
everything it already does.

## Goals

- A Look setting, Modern or Radio. The app remembers the choice. You can switch
  from either look.
- Every feature that Modern has is reachable in Radio, and works the same way.
- The controls feel physical:
  - push buttons press down and come back up;
  - bat switches flip, and the momentary ones spring back;
  - knobs turn with your finger;
  - the dial needle glides to the station's frequency (about 0.65 s, eased).
- Recordings:
  - **phones**: a tape drawer slides up from the bottom;
  - **tablets and wide screens**: a built-in tape deck sits beside the presets.
- The design follows the approved mockups in `radio-skin/` (`mock-1-radio.png`,
  `mock-2-tapes.png`, `mock-3-tablet.png`).

## Non-goals

- No new features. The mockup-only controls are not built: bass, treble, HD,
  favourites, live chat and the fake VU meter.
- No Radio look for the web player yet. It may follow later as a separate piece
  of work.
- No changes to Android Auto, the relay, schedules, recording, Cast or DLNA
  behaviour.
- No sound effects, such as tuning static or clicks. Static is visual only.

## Anti-goals (a failure even if it works)

- A feature that works in one look but is broken or missing in the other.
- Switching looks stops playback, a recording, or a Cast session.
- The controls feel like flat buttons with a radio picture behind them.
- A meter or display that shows made-up numbers.

## Constraints

- Kotlin, with views built in code (the app has no XML layouts). minSdk 26,
  targetSdk 35.
- No new libraries. Drawing uses Canvas, GradientDrawable and ValueAnimator.
- Accessibility:
  - every control has a content description and works with TalkBack;
  - knobs also respond to taps and accessibility actions, not only drags;
  - animations respect the system "remove animations" setting.
- Must not slow the 30-second refresh loop, or make the APK much bigger. Wood
  and metal are drawn as gradients, not bitmaps.
- Station logos are reused from the app's existing assets.

## Approaches considered

1. **A second view tree in the same screen, sharing all logic (picked).** Both
   looks are views that MainActivity owns. Playback, recording, schedules, Cast,
   sleep, reports and update checks keep a single implementation. A switch swaps
   which tree is attached.
   - Trade-off: some upfront refactoring, so that both looks receive the same
     state updates.
2. **A separate RadioActivity.** It is fully isolated.
   - Trade-off: every feature is wired twice, so the two looks drift apart over
     time. Switching restarts the activity, which flickers.
3. **Restyle the existing views.** This is the cheapest.
   - Trade-off: it can't produce a dial, needle, knobs or tape drawer, so it
     misses the point of the request.

The owner chose approach 1.

## Design

### Structure

- MainActivity keeps all state and actions:
  - `selected`, the controller, `Speakers`, `Recorder`, sleep, the update
    check, and the dialogs (speaker, schedule edit, report, sleep, crash).
- A small `Skin` interface carries what a look needs to render:
  - `render(state)`;
  - `renderRecording()`;
  - `showUpdate(release)`;
  - `setRecordings(list)`.
- A plain `UiState` holds what refresh() works out today:
  - the selected station, playing or not, title, subtitle, next show, artwork;
  - live or not, the status line, cast state, the sleep remaining, volume.
- Refactoring step:
  - the existing view code moves out of MainActivity into `ModernSkin`;
  - refresh(), updateButtons() and updateRecording() compute `UiState` and call
    the active skin;
  - nothing visible changes in Modern, and its behaviour must be identical.
- `RadioSkin` is a new implementation. It may be split across several files,
  for example:
  - `RadioDial`, `RadioKnob`, `BatSwitch`, `PushButton`;
  - `TapeDrawer` / `TapeDeck`;
  - `RadioSkin` itself, which does the layout.
- Actions go back through one callback object that MainActivity provides:
  - `pickStation(i)`, `togglePlay()`, `onRecordTapped()`;
  - `showSleepDialog()`, `showSpeakerDialog()`, `shareApp()`;
  - `showReportDialog()`, `showScheduleDialog()`;
  - `openRecording`, `shareRecording`, `confirmDelete`;
  - `setVolume`, `setLook`.
- The saved Look preference ("look": "modern" | "radio") is read in onCreate.
  Switching calls `setLook`, which:
  - saves the choice;
  - swaps the content view to the other skin's root;
  - re-renders immediately.

  It does not recreate the activity, so playback, recording and Cast continue.

### Radio layout — phone

The cabinet is a green and wood body, filling the screen. From top to bottom:

1. **Header**
   - a brass plaque reading "TAMIL RADIO";
   - an IST clock;
   - an "ON AIR" lamp that is lit while playing live.
2. **Dial**
   - a cream scale with five evenly spaced stops and short names: CITY, BIG,
     SURYAN, MIRCHI, HELLO;
   - a red needle;
   - a soft back-light glow that flickers briefly when the needle arrives.
3. **Now playing panel**
   - the station logo in a brass bezel;
   - a dark display showing:
     - the show now, with its RJ;
     - a progress bar;
     - "till 9:00 PM";
     - the next show;
     - the status line (Playing live / Buffering / Playing on Q990F…);
   - static noise across the display while tuning, about 0.5 s.
4. **Controls row**
   - **PLAY/STOP** push button;
   - **REC** push button, with a red lamp that blinks while recording, plus the
     recorder counter (time · size);
   - **TUNING** knob: each 40° of turn moves one station;
   - **VOLUME** knob: drag to turn, mapped to the same volume as Modern's slider
     (phone or speaker volume).
5. **Six bat switches**
   - SCHEDULE, TAPES, SLEEP, CAST, SHARE, WRONG SHOW?;
   - SHARE and WRONG SHOW? are momentary and spring back;
   - SLEEP stays up while a timer is set, with the minutes left under it;
   - CAST stays up while connected to a speaker;
   - SCHEDULE and TAPES stay up while their panel is open.
6. **Five preset rows**
   - a lit square button, the logo, show · RJ, a mini progress bar and the
     "till" time;
   - tapping a preset tunes to it.

- **Tape drawer (phone)**
  - TAPES slides a drawer up over the bottom half.
  - Each recording is a cassette label: a stripe in the station's colour, the
    station, the date and time, the length and the size.
  - Each cassette has PLAY (which opens it, as Modern does), SHARE and ERASE
    (with the same confirmation).
  - The reels spin while the PLAY button is pressed, as a visual cue only.
  - The storage permission prompt ("Allow") appears inside the drawer, as it
    does in Modern's Recordings tab.
  - Closing: drag it down, tap outside it, or flip TAPES back.
- **Schedule panel**
  - SCHEDULE slides up a panel framed in the radio style.
  - It contains the existing ScheduleView, including edit/add, which opens the
    existing dialog.
- **Update available**
  - shown as a small brass tag on the plaque;
  - tapping it opens the same download page.

### Radio layout — tablet and wide screens

- Uses the existing "wide" test (≥ 600 dp and roughly landscape).
- **Left side**: the five presets, with the built-in tape deck under them. The
  deck is always visible: a cassette window, the recording list, and
  PLAY/SHARE/ERASE.
- **Right side**:
  - the dial with the signal meter;
  - the now playing panel;
  - the controls row;
  - five bat switches (TAPES isn't needed, because the deck is always visible);
  - a speaker grille to fill the space.
- The signal meter shows real information: buffering, playing or stopped. It is
  not a fake level.

### Switching looks

- **Modern → Radio**: a small "Radio look" button added beside Modern's share
  button.
- **Radio → Modern**: a switch on the plaque, labelled MODERN.
- Both have content descriptions ("Switch to Radio look" / "Switch to Modern
  look").

### Motion and feel

- **Needle**
  - glides with ValueAnimator (0.65 s, cubic ease in-out) whenever the station
    changes, from any source: presets, the knob, Android Auto, a notification,
    or a Cast fallback;
  - jumps instead of gliding when animations are off.
- **Push buttons**
  - drop 2–3 dp with a darker inner shadow while pressed;
  - give haptic feedback (a keyboard tap).
- **Bat switches**
  - the lever rotates about 30° over roughly 120 ms;
  - momentary ones return after release.
- **Knobs**
  - turn with angular dragging around the centre;
  - the tuning knob clicks in 40° detents, each with a haptic tick.
- **Display**
  - noise is drawn as random pixels for about 0.5 s after a station change, then
    clears.

### Feature map (Modern → Radio)

| Modern | Radio |
|---|---|
| Carousel swipe / station list tap | TUNING knob, presets |
| Play/Stop | PLAY/STOP button |
| Record button + status card | REC button + lamp + counter (tap the counter after saving to open the recording) |
| Volume slider | VOLUME knob |
| Sleep button + badge | SLEEP switch + minutes left |
| Cast button | CAST switch (opens the same speaker dialog) |
| Share app | SHARE switch |
| "Wrong show?" report | WRONG SHOW? switch |
| Schedule tab (view / edit / add) | SCHEDULE panel (same ScheduleView) |
| Recordings tab | tape drawer (phone) / deck (tablet) |
| Update available bar | brass tag on the plaque |
| Live badge | ON AIR lamp |
| Status line | line on the now playing display |
| Dialogs (sleep, speaker, schedule edit, report, crash) | unchanged, shared |

## Testing

- **Unit tests (JVM)**
  - frequency → needle position;
  - knob angle → station step and detent rounding;
  - volume knob angle ↔ volume level;
  - `UiState` building (title, status line and so on), checked against today's
    behaviour, so the refactor is safe.
- **Robolectric run (temporary, not committed, as usual)**
  - both skins inflate on phone and tablet sizes;
  - switching looks keeps the playback state;
  - every action in the feature map reaches its callback;
  - screenshots of both looks, to compare with the mockups.
- **Full check**: `./gradlew test assembleRelease lintRelease` with 0 lint
  errors; node tests untouched.

## Release

- Ships as the next version, after v2.9 is published. It might fold into v2.9
  if the soundbar test is delayed. The owner decides.
- README: a section on the Radio look with a screenshot.

## Left to the builder

- The exact colours, gradients and dimensions within the mockup's style.
- How the view classes are split into files.
- Animation durations within ±30 % of the values above.
- Drawer gesture details, such as the drag threshold.
- How to fit the phone layout on small screens: allow scrolling below the
  controls row, so the presets may scroll.

## Calls made without asking (owner to check)

- The Look switch sits beside Share (Modern) and on the plaque (Radio).
- The mockup's extra controls are replaced by existing functions, and none are
  added.
- On tablets there is no TAPES switch, because the deck is always visible.
- The Schedule panel reuses the existing schedule view rather than a radio
  redraw.
- Android only for now; the web comes later if wanted.
