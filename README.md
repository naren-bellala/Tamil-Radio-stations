# Tamil Radio Stations Application for Android auto and phones.

A personal Android app for listening to Chennai FM stations on the phone and in
**Android Auto**: Radio Mirchi 98.3, Suryan 93.5, Radio City 91.1, Big FM 92.7 and Hello FM 106.4.

- Plays in the background with notification and lock-screen controls.
- Shows up in Android Auto as a media app; next/previous switches station; voice ("play Suryan FM").
- Shows each station's logo, the current program and RJ (from a built-in weekly schedule) and the next show.
- Phone screen: swipe the artwork to change station, a grid of station logos, one Play/Stop button,
  and a background that takes its colour from the station's logo.
- If a stream ever sends song titles, shows the song with cover art from the iTunes Search API.

Android screenshot:
<img width="1248" height="1972" alt="Screenshot_20261209_123950_Tamil Radio" src="https://github.com/user-attachments/assets/bc29d663-df36-4f0d-90e9-af1a3f5c7e78" />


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

### Android Auto setup (once)

Android Auto hides apps that aren't from the Play Store:

1. Open Android Auto's settings on the phone and tap **Version** about 10 times to turn on developer mode.
2. Open the ⋮ menu → **Developer settings** → tick **Unknown sources**.
3. Connect to the car: **Tamil Radio** appears among the media apps.

## Where things are

| File | What |
|---|---|
| `app/src/main/java/.../Stations.kt` | Station list: name, stream URL, logo |
| `app/src/main/java/.../Schedule.kt` | Weekly program schedules (India time) and their sources |
| `app/src/main/java/.../PlaybackService.kt` | Playback, Android Auto, song info |
| `app/src/main/java/.../MainActivity.kt` | Phone screen |
| `app/src/main/java/.../LogoTile.kt` | Station logo buttons (gradient, shadow, selection border) |
| `app/src/main/java/.../StationColors.kt` | Background colour from the artwork |
| `app/src/main/java/.../NowPlaying.kt` | Song titles from the stream; cover art lookup |
| `app/src/main/res/drawable-nodpi/` | Station logos |
| `app/src/main/res/xml/network_security_config.xml` | Hosts allowed over plain http (the streams) |

To add a station: a line in `Stations.kt`, a logo in `drawable-nodpi/`, optionally a schedule in
`Schedule.kt`, and its stream host in `network_security_config.xml` if it's plain http on a new host.

## Build

Needs JDK 17+ and the Android SDK (platform 35). Either open the folder in Android Studio, or:

```sh
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew test assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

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
  excellentpublicity.com), not official station schedules.
