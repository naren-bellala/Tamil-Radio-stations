# Radio Skin Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a switchable "Radio" look to the Android app. It has a dial, a moving needle, knobs, push buttons, bat switches, presets, and a tape drawer on phones or a tape deck on tablets. It changes no features.

**Architecture:**
- MainActivity keeps all state and actions, and keeps building the Modern views as today.
- A new `RadioSkin` (a FrameLayout built in code) receives one `RadioState` from MainActivity's existing refresh paths, and calls back through a `RadioSkin.Actions` interface that MainActivity implements with its existing functions.
- Changing the look swaps the content view between the two roots. Nothing is recreated.

**Tech Stack:** Kotlin, Android views built in code, Canvas, ValueAnimator. No new libraries. JUnit 4 for the pure logic.

**Spec:** `docs/superpowers/specs/2026-12-20-radio-skin-design.md`

**Deviation from the spec (builder's call):**
- The spec moves Modern's view code into a `ModernSkin` class. This plan leaves it in MainActivity, and adds a single `render()` fan-out instead.
- The property the spec asks for still holds: one implementation of every feature, with both looks fed from the same refresh.
- The plan avoids rewriting about 400 lines of working UI for no visible gain.

## Global Constraints

- minSdk 26, targetSdk 35. Views are built in code: no XML layouts and no new dependencies.
- Every control has a `contentDescription`. Knobs also step on tap and with the accessibility actions `ACTION_SCROLL_FORWARD/BACKWARD`.
- When `ValueAnimator.areAnimatorsEnabled()` is false, the needle jumps, there is no static, and the reels don't spin.
- The needle glides over 650 ms with a cubic ease in and out. Static lasts about 500 ms. Bat levers move in about 120 ms, rotating ±30°.
- The tuning knob moves one station for every 40° of turn, with a haptic `CLOCK_TICK` at each step.
- Push buttons and switches give haptic `KEYBOARD_TAP` feedback.
- Palette (from the mockups):
  - wood `#7A4A2A` / `#4E2C17`;
  - sage `#A9BCAE` / `#8FA596` / `#6F8676`;
  - cream `#EFE6CF` / `#D9CBA8`;
  - ink `#2B2118`;
  - brass `#C9A55A` / `#8A6A2C`;
  - amber `#FFB23F`;
  - red `#E2402F`;
  - screen `#241B14`.
- The dial is in frequency order: CITY 91.1, BIG 92.7, SURYAN 93.5, MIRCHI 98.3, HELLO 106.4. The scale reads 87.5 to 108. The five stops are evenly spaced.
- The Look preference lives in prefs "radio", key "look", as "modern" or "radio". The default is modern.
- Commit as Naren Bellala <narenz@me.com>, with the session trailer.

## Review Focus

1. **The station changes from outside the screen** (Android Auto, the notification, a Cast fallback). The needle and presets must follow it on the next refresh. *Test:* in `RadioMathTest`, the dial position comes from the station index alone, and RadioSkin.render animates only when the index changes.
2. **Switching looks while recording or casting.** There must be no restart and no lost state. *Test:* the Robolectric run (Task 5) switches looks while the state says recording, and checks that the REC lamp is on.
3. **A small phone (360×640 dp).** The controls must not overlap. The column scrolls, and the presets may scroll off.
4. **No recordings, or no storage permission on Android 9.** The drawer and deck show the empty or "Allow" state from `Recordings.list()` returning null or empty.
5. **The volume knob while casting.** It must use the speaker's 0–100 scale. *Test:* in `RadioMathTest`, `volumeFromAngle` and `angleFromVolume` round-trip for max 15 and max 100.

---

### Task 1: Radio maths (pure, tested)

**Files:**
- Create: `app/src/main/java/com/example/mirchiradio/RadioMath.kt`
- Test: `app/src/test/java/com/example/mirchiradio/RadioMathTest.kt`

**Interfaces (produces):**
- `object RadioMath`, containing:
  - `fun frequency(title: String): Float?`: the last number in the title, so "Suryan 93.5 FM" gives 93.5.
  - `fun dialOrder(titles: List<String>): List<Int>`: station indexes sorted by frequency.
  - `fun stopFraction(slot: Int, count: Int): Float`: 0..1 across the scale; stop i is at (i+1)/(count+1).
  - `fun tuneSteps(totalDegrees: Float): Int`: whole 40° detents, toward zero.
  - `fun step(order: List<Int>, current: Int, steps: Int): Int`: a station index, clamped at the ends (no wrap).
  - `fun angleFromVolume(v: Int, max: Int): Float` and `fun volumeFromAngle(a: Float, max: Int): Int`: the knob sweeps -135°..+135°.
  - `const val DETENT = 40f`, `const val SWEEP = 270f`.

- [ ] Write tests:
  - `frequency("Radio Mirchi 98.3") == 98.3f`; `frequency("Suryan 93.5 FM") == 93.5f`; `frequency("x") == null`.
  - `dialOrder` of Stations' five titles in app order equals `[2, 3, 1, 0, 4]`.
  - `stopFraction(0,5) == 1/6f`.
  - `tuneSteps(39f) == 0`, `tuneSteps(80f) == 2`, `tuneSteps(-41f) == -1`.
  - `step(order, 3, -1) == 2` (BIG to CITY); `step(order, 2, -1) == 2`; `step(order, 4, 1) == 4`.
  - Volume round-trip for every v in 0..15 (max 15) and 0..100 (max 100). `angleFromVolume(0,15) == -135f`, and at max it is 135f.
- [ ] Run `./gradlew -q testReleaseUnitTest --tests '*RadioMathTest*'`. It should FAIL (unresolved).
- [ ] Implement RadioMath.
- [ ] Run again. It should PASS.
- [ ] Commit "Radio skin: dial and knob maths".

### Task 2: Radio controls (custom views)

**Files:**
- Create: `app/src/main/java/com/example/mirchiradio/RadioParts.kt`

**Interfaces (produces), all `View` subclasses taking `Context`:**
- `PushButton(ctx, kind: Kind)`, where `enum Kind { PLAY_STOP, RECORD, PRESET }`.
  - Properties: `var latched: Boolean` (it stays down), `var lit: Boolean`, `var lampColor: Int`, `var glyph: Glyph` (PLAY, STOP, DOT, NONE).
  - It draws the keycap with a bottom ledge of 6 dp, which becomes 1 dp while pressed or latched.
  - Clicks go through the normal `setOnClickListener`.
- `BatSwitch(ctx, label: String, momentary: Boolean)`.
  - Properties: `var on: Boolean` (animated), `var sub: String?` (a small line under the label, e.g. "25m"), `var onFlip: (() -> Unit)?`.
  - If momentary, it flips up on a tap and springs back after 250 ms.
  - The LED is amber when on.
- `Knob(ctx, label: String)`.
  - Properties: `var angle: Float`, `var onTurn: ((deltaDegrees: Float) -> Unit)?`, `var onTap: ((side: Int) -> Unit)?`. The side is -1 for the left half and +1 for the right.
  - It draws a knurled skirt with tick marks and a pointer.
  - Angular drag is measured around the centre.
  - It supports scroll actions for accessibility.
- `Dial(ctx, names: List<String>, freqs: List<String>)`.
  - `fun moveTo(slot: Int, animate: Boolean)`. The red pointer and the amber glow follow it, and a short flicker plays on arrival.
  - `var meter: Meter?`, where `enum Meter { STOPPED, BUFFERING, PLAYING }`; null hides the meter (phone).
- `StaticNoise(ctx)`: an overlay. `fun burst()` draws random grey pixels for 500 ms, then invalidates to clear.
- `Reels(ctx)`: two reels in a window. `var spinning: Boolean`.
- `RadioPaint` object: the palette constants, plus helpers `cream(dp)`, `screen(dp)` and `brass(dp)` returning GradientDrawables.

- [ ] Implement. No unit tests; these are drawing classes. The behaviour that matters is covered by Task 1's maths and the Task 5 run.
- [ ] Run `./gradlew -q assembleRelease`. It should succeed.
- [ ] Commit "Radio skin: push buttons, bat switches, knobs, dial".

### Task 3: RadioSkin layout (phone) and wiring in MainActivity

**Files:**
- Create: `app/src/main/java/com/example/mirchiradio/RadioSkin.kt`
- Modify: `app/src/main/java/com/example/mirchiradio/MainActivity.kt`

**Interfaces:**
- `data class RadioState(...)`, built in `refresh()` from the values it already computes:
  - `selected: Int`, `playing: Boolean`, `live: Boolean`;
  - `title: String`, `subtitle: String`, `next: String?`, `status: String`;
  - `casting: Boolean`, `playEnabled: Boolean`.
- `class RadioSkin(activity: Activity, wide: Boolean, actions: Actions) : FrameLayout`, with:
  - `interface Actions`:
    - `pick(i)`, `togglePlay()`, `record()`, `openSaved()`;
    - `sleep()`, `cast()`, `share()`, `wrongShow()`;
    - `editSchedule(i, day, show)`, `setVolume(v)`;
    - `openRecording(item)`, `shareRecording(item)`, `deleteRecording(item)`, `allowStorage()`;
    - `useModern()`, `openUpdate()`.
  - Functions:
    - `render(s: RadioState)`;
    - `renderRecording()` (reads `Recorder`);
    - `renderSleep()` (reads `SleepTimer`);
    - `setVolume(v: Int, max: Int)`;
    - `setRecordings(items: List<Recordings.Item>?)`;
    - `showUpdate(version: String)`;
    - `setInsets(l, t, r, b)`;
    - `fun closePanels(): Boolean`, which returns true if a panel was open; it's used by Back.
- In MainActivity:
  - `look` is read from prefs.
  - `radio: RadioSkin?` is built lazily.
  - `setLook(radio: Boolean)` saves the choice, calls `setContentView`, and calls every render.
  - In Modern, a third round button, "Radio look" (the `ic_radio` drawable, a new vector), sits before Cast.
  - `refresh()`, `updateButtons()`, `updateRecording()`, `updateSleep()`, `readVolume()`, `checkForUpdate()` and the recordings updates also feed `radio` when it exists.
  - The status text set elsewhere goes through `setStatus()`.
  - `onBackPressed`: if `radio?.closePanels()` returns true, do nothing more.
- Phone layout, top to bottom, in a ScrollView:
  - the header (ON AIR lamp, plaque, IST clock, MODERN switch, brass update tag when one exists);
  - the dial;
  - now playing (logo in a brass bezel, the dark display with static);
  - controls (REC, PLAY/STOP, TUNING, VOLUME);
  - the counter strip;
  - six switches;
  - presets.
- Panels slide up over the bottom 75 % with a 450 ms overshoot:
  - SCHEDULE holds a new `ScheduleView` (same callback);
  - TAPES holds the cassettes.
  - A panel closes on a tap outside it, on the switch, on Back, or on a downward fling.

- [ ] Implement RadioSkin, the ic_radio vector and the MainActivity wiring.
- [ ] Run `./gradlew -q test assembleRelease lintRelease`. Expected: all tests pass and 0 lint errors.
- [ ] Commit "Radio skin: phone layout, look switch".

### Task 4: Tablet layout with the built-in deck

**Files:**
- Modify: `RadioSkin.kt` (wide branch)

- When `wide` is true, use two columns.
- **Left column:** the presets, then the deck. The deck is a cassette window with spinning reels while recording, plus the list of recordings, each with PLAY, SHARE and ERASE.
- **Right column:**
  - the dial with the meter;
  - now playing;
  - the controls;
  - five switches (no TAPES);
  - a speaker grille filling the remaining height.
- Each column scrolls separately. The split is 1 : 1.2.

- [ ] Implement.
- [ ] Run the full check.
- [ ] Commit "Radio skin: tablet layout with tape deck".

### Task 5: Verify on screen, README

- [ ] Temporary Robolectric run (not committed). Back up `app/build.gradle.kts` and `settings.gradle.kts`, then:
  - launch MainActivity at 411×891 dp and at 1280×800 dp;
  - set the look to radio, and save screenshots;
  - check that clicking each switch and button reaches its action;
  - switch looks with `Recorder` in a recording state;
  - restore both files.
- [ ] Compare the screenshots with the mockups and fix any gaps.
- [ ] README: a "Radio look" section with a phone screenshot at `docs/screenshots/android-radio.jpg`.
- [ ] Run the full check.
- [ ] Commit, `git pull --rebase`, and push.
