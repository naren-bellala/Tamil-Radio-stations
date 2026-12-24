# Tamil Radio Stations Application for Android auto and mobile (Ad free).

A personal Android app for listening to Chennai FM stations on the phone and in
**Android Auto**: Radio Mirchi 98.3, Suryan 93.5, Radio City 91.1, Big FM 92.7 and Hello FM 106.4.

- Plays in the background with notification and lock-screen controls.
- Shows up in Android Auto as a media app; next/previous switches station; voice ("play Suryan FM").
- Shows each station's logo, the current program and RJ (from a built-in weekly schedule, kept up to date by
  listeners' corrections) and the next show.
- Phone screen: a carousel of station logos (swipe, or tap the blurred neighbour), a big Play/Stop button with
  previous/next, and a background that takes its colour from the station's logo.
- Tabs: **Live** (every station's current show, RJ and how far through it is), **Schedules** (each station's
  shows for any day of the week, with the one on air marked) and, in the Android app, **Recordings**
  (your past recordings: play, share or delete them).
- Sleep timer (15, 30 or 60 minutes, or the end of the current show) and a volume slider.
- Plays on Wi-Fi speakers: Google Cast (Nest, "Chromecast built-in") and DLNA/UPnP (Sonos, Denon/HEOS,
  Yamaha, Bose, smart TVs). The speaker streams by itself, so the phone can leave. (Not Amazon Echo or
  HomePod: they don't accept either.)
- Listeners can fix the schedule: report the show that's really on ("Wrong show?"), correct any show's
  name, RJ or times with the ✎ in the Schedules tab, or add a missing show. You check each report on the
  relay's review page and press Apply; the app (v2.8 and later) and the web page pick up the change within
  the hour, with no new release. See [`relay/README.md`](relay/README.md#schedule-reports-listeners-correct-the-show-name).
- Records a station to the phone's Music folder (up to an hour) with the red button next to Play, showing the
  time and file size as it goes.
- If a stream ever sends song titles, shows the song with cover art from the iTunes Search API.

## Screenshots

These show the Modern look; the [Radio look](#radio-look-android-app) is further down.

<table>
  <tr>
    <th>Android app</th>
    <th>Lock screen</th>
    <th>Web player</th>
  </tr>
  <tr>
    <td align="center" valign="top"><img width="260" alt="Android app: station logo carousel, LIVE badge, next show, record, previous, Play/Stop, next and sleep timer buttons, volume" src="screenshots/android-player.jpg" /></td>
    <td align="center" valign="top"><img width="260" alt="Lock screen media controls with the station logo" src="https://github.com/user-attachments/assets/14c03a6e-dad7-4706-a357-76777165ff97" /></td>
    <td align="center" valign="top"><img width="260" alt="Web player on a phone: logo carousel, LIVE badge, next show, Play/Stop, sleep timer and volume" src="screenshots/web-player.jpg" /></td>
  </tr>
  <tr>
    <td valign="top">Swipe the logos or use previous/next; record, Play/Stop and sleep timer; cast and share at the top.</td>
    <td valign="top">Notification and lock-screen controls; next/previous switches station.</td>
    <td valign="top">Same stations in any browser, for iPhone and laptop users.</td>
  </tr>
  <tr>
    <th>Live</th>
    <th>Schedules</th>
    <th>Recordings</th>
  </tr>
  <tr>
    <td align="center" valign="top"><img width="260" alt="Live tab: every station with its current show, RJ, end time and progress" src="screenshots/android-live.jpg" /></td>
    <td align="center" valign="top"><img width="260" alt="Schedules tab: pick a station and a day to see its shows, with a pencil on each show to correct it and an Add a missing show button" src="screenshots/android-schedules.jpg" /></td>
    <td align="center" valign="top"><img width="260" alt="Recordings tab: past recordings with station, show, date, length and size, and share and delete buttons" src="screenshots/android-recordings.jpg" /></td>
  </tr>
  <tr>
    <td valign="top">What's on every station now, and how far through the show it is. Tap one to play it.</td>
    <td valign="top">Any station's shows for any day of the week, with the one on air marked. Tap ✎ to correct a show, or add a missing one.</td>
    <td valign="top">Your recordings (Android app): tap to play, or share or delete.</td>
  </tr>
</table>

**Tablets and foldables:** on a wide screen, the tabs sit on the left
(each station's current show, how far through it is, and when it ends) and the player on the right.
Tap a row to play it, or swipe the logos. The Android app (unfolded foldable, tablet in landscape) and the web player
(820 px and wider) both do this.

<img width="820" alt="Wide layout: Live, Schedules and Recordings tabs on the left, logo carousel, Record and Play/Stop on the right" src="screenshots/wide-layout.jpg" />

### Radio look (Android app)

New installs open in the **Radio look** (from v3.3), and Settings switches to the Modern look in the screenshots
above. Phones that already had the app keep the look they had; to switch, tap the radio button at the top
(next to Cast). The radio is சென்னை வானொலி (Chennai Vanoli): a sage green radio with a walnut top, leather handle and folded aerial, always
shown whole. It has a tuning dial whose needle glides to the station, a TUNE knob on its right side (roll it
up or down, or tap its top or bottom half), a big VOLUME knob
(turn it round with a finger; taps don't count), push buttons for Record and Stop/Play, and bat switches
for Schedule, Tapes, Sleep, Cast, Share and "Wrong show?". Each station has its own coloured
button: dim until you pick it, then it stays pressed in and lit. Upright phones have the five in a row, in the order
Mirchi, Suryan, Radio City, Big FM, Hello; the wide set also shows each one's logo, name and current show.

The SCHEDULE switch opens a drawer with what's on now at every station (tap one to tune in) and each
day's shows. Your recordings are cassettes in the TAPES drawer. Tablets and phones held sideways get a
wide set, with the stations on the left and the controls on the right.

Everything works the same as in the Modern look; the cog knob beside the name plate opens Settings, where
you can switch back. The app remembers your choice; switching doesn't stop playback, a recording or a
speaker. The switches clack, the knobs tick and the buttons clunk (quietly, over the radio at its
volume; never recorded or sent to a speaker). On phones that can vibrate you feel the knobs too: a click for
each station, a light tick for each volume step and a firm bump at either end.

**Settings** (the gear at the top, or the cog knob on the radio) picks the theme
(Modern or Radio), sets the radio's clock to India time or your local time, and turns the Radio
sounds and the knob vibration on or off.

The STREAM meter shows stopped, buffering or live playback. VOLUME follows the output volume. While
recording, REC TIME counts up and the display's bottom line shows the size too; afterwards, tap it to play the recording.

**Android screenshots**

<table>
  <tr>
    <td align="center" valign="top"><img width="260" alt="Radio look: a tall sage green radio with a walnut top, leather handle and folded chrome aerial; brass name plate reading Chennai Vanoli in Tamil with the On Air lamp, clock and Settings cog, two meters, tuning dial, a wide black display with the station's logo and show, Stop/Play and Record buttons, recording time and volume readouts, volume knob, six switches, wide speaker, a ribbed tuning knob on the right side, and a row of five coloured station buttons" src="screenshots/android-radio.jpg" /></td>
    <td align="center" valign="top"><img width="260" alt="Tape drawer: recordings as cassettes with a label in the station's colour, reels, and Play, Share and Erase buttons" src="screenshots/android-radio-tapes.jpg" /></td>
  </tr>
</table>

<img width="820" alt="Radio look on a tablet: a wide sage green radio with a leather handle, the meters and dial across the top, five station rows with coloured buttons on the left, logo, display, controls, switches and speaker on the right, and a ribbed tuning knob on its side" src="screenshots/radio-tablet.jpg" />

## Download

**[⬇ Latest release](https://is.gd/TamilRadio)**
· [All releases](https://github.com/naren-bellala/Tamil-Radio-stations/releases)

Share it with friends: **https://is.gd/TamilRadio** (always opens the newest release).

1. On your phone, open the latest release (no GitHub account needed).
2. Under **Assets**, tap **TamilRadio-vX.Y.apk** to download it.
3. Open the downloaded file and tap **Install**. The first time, Android asks you to allow installs
   from your browser or file manager: allow it, then go back and install.
4. Updating? Just install the newer APK: it replaces the old version and keeps your settings.

Each release's notes list what changed and the APK's SHA-256 checksum. Requires Android 8.0 or later.

## Web player (iPhone, laptop, any browser)

**https://naren-bellala.github.io/Tamil-Radio-stations/**

The same stations, logos and schedules as a single web page, for friends without Android.
On a phone, use **Add to Home Screen** to get an app-like icon. It plays in the background
with lock-screen controls where the browser allows it (iPhone: keep the page open in Safari).

The ⚙ button opens **Settings**: pick the **Modern** or **Radio** look, India or local time for
the radio's clock, and turn the radio's click sounds on or off. The Radio look works like the
Android one: slide the fine-tune knob or press a station's button to change station, and turn the knob for
the volume (on iPhone, use the phone's volume buttons). The choice is saved in the browser.

<img width="260" alt="Web player in the Radio look: the sage green radio with its leather handle and aerial, dial, display, Stop/Play, fine-tune and volume knobs, switches and station rows" src="screenshots/web-radio.jpg" />

The page lives in [`docs/`](docs) and is served by GitHub Pages
(**Settings → Pages → Deploy from a branch → `main`, `/docs`**). The audio comes through a small
relay, because browsers won't play `http` streams on an `https` page: see
[`relay/README.md`](relay/README.md) to set it up.

### Android Auto setup (once)

Android Auto hides apps that aren't from the Play Store:

1. Open Android Auto's settings on the phone and tap **Version** about 10 times to turn on developer mode.
2. Open the ⋮ menu → **Developer settings** → tick **Unknown sources**.
3. Connect to the car: **Tamil Radio** appears among the media apps.

## Play on Wi-Fi speakers

The Android app can play on smart speakers on your home Wi-Fi:

| Kind | Examples |
|---|---|
| **Google Cast** | Google Nest and Home speakers, Nest Hub, and speakers or TVs with "Chromecast built-in" (Sony, JBL, LG…) |
| **DLNA / UPnP** | Sonos (Arc, One, Era…), Denon/HEOS, Yamaha MusicCast, Bose, most smart TVs and AV receivers |

1. Make sure the phone is on the **same Wi-Fi** as the speaker.
2. Tap the **cast button** at the top of the app (next to Share).
3. Pick a speaker. It shows "Connecting…", then "● Live on <speaker>".

The speaker streams the station by itself: you can lock the phone or leave the house and it keeps
playing. While a speaker is selected, Play/Stop, swiping and the station logos control it, and the
speaker list has a volume slider. Pick **This phone** in the list to play on the phone again.

Tips:
- **Sonos groups:** if speakers are grouped in the Sonos app, pick the group's main speaker; the whole
  group plays. Picking another member shows "This speaker is in a group".
- **Plays a few seconds, then "couldn't play this station"?** Some Cast speakers (a Samsung
  Q-series soundbar, for one) choke on the AAC+ stations' format. From v2.9 the app sends those
  stations to Cast speakers in a format they handle (MP4, through the relay).
- **Speaker not listed?** Check the phone isn't on mobile data or a separate guest/IoT Wi-Fi, then
  open the list again (it searches for a few seconds).
- **Not supported:** Amazon Echo and Apple HomePod (they accept neither Google Cast nor DLNA), and
  Bluetooth speakers (pair them in Android's Bluetooth settings instead).
- Wi-Fi speakers are an Android app feature; browsers can't reach speakers on the home network.

## Record a station

Tap the red button to the left of Play/Stop (Android app). It starts playing the station if it isn't
already, and shows the recording time and file size (`12:34 · 11.2 MB`) under the controls, with a bar
towards the 1-hour limit. Tap the button again (now a square) to stop and save it.

The **Recordings** tab lists what you've recorded, newest first: the station, the show, when, how long
and how big. Tap one to play it in your music app, or use the buttons to share or delete it.

- Recordings go to **Music/Tamil Radio** on the phone, named like
  `Suryan 93.5 FM - Iniya Iravu - 2026-12-18 21.43.mp3`, and show up in music apps. Tap **Open**
  under the controls to play the one you just made.
- The file is the station's own stream, not re-encoded: AAC (`.aac`) for most stations, MP3 for Suryan.
  An hour is about 56 MB for Mirchi, Radio City and Big FM, 28 MB for Hello FM and 11 MB for Suryan.
- Recording stops on its own after **1 hour**, when you stop playback or change station, or if the
  stream drops (what was recorded is kept). It keeps going with the screen off.
- Android 10 and later need no permission for this. Android 8 and 9 ask once for access to storage.
- It reads the stream over a second connection while you listen, so it uses twice the data while recording.
- It records only while playing on the phone, not on a Wi-Fi speaker.
- The Recordings tab lists recordings made by the app as installed now. After uninstalling and reinstalling
  it, older recordings are still in Music/Tamil Radio (your music app plays them) but aren't listed.

## Where things are

| File | What |
|---|---|
| `app/src/main/java/.../Stations.kt` | Station list: name, stream URL, logo |
| `app/src/main/java/.../Schedule.kt` | Weekly program schedules (India time) and their sources |
| `app/src/main/java/.../ScheduleChanges.kt` | Approved corrections from the relay, laid over `Schedule.kt` (a copy is kept for offline) |
| `app/src/main/java/.../Reports.kt` | Sending "Wrong show?", correction and new-show reports to the relay |
| `app/src/main/java/.../PlaybackService.kt` | Playback, Android Auto, song info |
| `app/src/main/java/.../MainActivity.kt` | Phone screen |
| `app/src/main/java/.../Themes.kt`, `RadioClock.kt` | The themes Settings offers (Modern, Radio; add one here to list it) and the radio clock's time zone |
| `app/src/main/java/.../RadioSkin.kt`, `RadioStage.kt`, `RadioParts.kt`, `RadioMath.kt`, `RadioSounds.kt` | The Radio look: its parts and drawers; the picture of the set and where parts sit on it; dial, knobs, switches and keys; their maths; their sounds (made by the app, no audio files) |
| `app/src/main/java/.../StationList.kt` | Live list (station rows with show progress); shared colours |
| `app/src/main/java/.../ScheduleView.kt` | Schedules tab: pick a station and day, see its shows |
| `app/src/main/java/.../RecordingsView.kt` | Recordings tab: past recordings from Music/Tamil Radio; play, share, delete |
| `app/src/main/java/.../SleepTimer.kt` | Sleep timer |
| `app/src/main/java/.../StationColors.kt` | Background colour from the artwork |
| `app/src/main/java/.../Speakers.kt` | Playing on Wi-Fi speakers (Google Cast and DLNA) |
| `app/src/main/java/.../Dlna.kt` | Finding and controlling DLNA/UPnP speakers |
| `app/src/main/java/.../Recorder.kt`, `Recording.kt` | Recording a station to Music/Tamil Radio |
| `app/src/main/java/.../Crash.kt`, `App.kt` | Crash reports: saved on a crash, sent (if the listener agrees) to the relay next time |
| `app/src/main/java/.../NowPlaying.kt` | Song titles from the stream; cover art lookup |
| `app/src/main/res/drawable-nodpi/` | Station logos; the Radio look's pictures |
| `app/src/main/res/xml/network_security_config.xml` | Allows plain http (the streams, and controlling speakers on the home network) |
| `docs/` | Web player (`index.html`, `app.js`; `radio.js`/`radio.css` and `radio/` for the Radio look; `data.js` is generated) |
| `tools/radio3d/` | The radio as a 3D model; renders the pictures in `docs/radio/` and the app (see its README) |
| `relay/` | Cloudflare Worker: streams over https (and as MP4 for Cast speakers), schedule reports, crash reports, review page |
| `tools/gen_web_data.py` | Regenerates `docs/data.js` from `Stations.kt` and `Schedule.kt` |

To add a station: a line in `Stations.kt`, a logo in `drawable-nodpi/`, optionally a schedule in
`Schedule.kt`. If its stream is MP3 rather than AAC, add it to `StationFormat` in `Dlna.kt` (used for speakers).
For the web player, copy the logo to `docs/logos/`, run `python3 tools/gen_web_data.py`, and add
the channel to `CHANNELS` in `relay/worker.js` if it's a new one.

## Build

Needs JDK 17+ and the Android SDK (platform 35). Either open the folder in Android Studio, or:

```sh
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew test assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Web player tests (Node 18+): `node tests/web-logic.test.js`, `node relay/worker.test.mjs` and
`node relay/reports.test.mjs`.
After changing `Stations.kt` or `Schedule.kt`, run `python3 tools/gen_web_data.py` so the web
page gets the same data. Corrections applied on the relay's review page don't need either: they're
served at `/schedule` and both apps lay them over the built-in schedule. If you fold them into
`Schedule.kt` (the review page's **Copy list**), undo them on the review page once that release is out.

## Releasing

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Build as above; rename the APK to `TamilRadio-vX.Y.apk`.
3. On GitHub, **Releases → Draft a new release**: tag `X.Y` on `main`, title `Tamil Radio vX.Y`,
   notes (what changed, install line, APK SHA-256), and attach the APK.
   Tags have no "v" (`1.9`), so a link to a release is `.../releases/tag/1.9`.

## Signing

`signing/app.keystore` is the key every APK so far has been signed with (a standard Android
debug key, password `android`). Keep using it so new versions install over the existing app.
Because this repo is public, anyone could sign an APK with this key, so only install Tamil Radio
APKs from this repo's [Releases](https://github.com/naren-bellala/Tamil-Radio-stations/releases)
page. Don't publish APKs signed with it on an app store.

## Caveats

- Schedules were typed in by hand from advertising-agency listings (bookmyad.com,
  excellentpublicity.com), not official station schedules. Listeners' corrections, once you apply
  them, fix them over time.
