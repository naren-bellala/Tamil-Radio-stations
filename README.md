# Tamil Radio

A personal Android app for listening to Chennai FM stations on the phone and in
**Android Auto**: Radio Mirchi 98.3, Suryan 93.5, Radio City 91.1, Big FM 92.7 and Hello FM 106.4.

- Plays in the background with notification and lock-screen controls.
- Shows up in Android Auto as a media app; next/previous switches station; voice ("play Suryan FM").
- Shows each station's logo, the current program and RJ (from a built-in weekly schedule) and the next show.
- If a stream ever sends song titles, shows the song with cover art from the iTunes Search API.

## Where things are

| File | What |
|---|---|
| `app/src/main/java/.../Stations.kt` | Station list: name, stream URL, logo |
| `app/src/main/java/.../Schedule.kt` | Weekly program schedules (India time) and their sources |
| `app/src/main/java/.../PlaybackService.kt` | Playback, Android Auto, song info |
| `app/src/main/java/.../MainActivity.kt` | Phone screen |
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

Bump `versionCode` in `app/build.gradle.kts` for each new APK.

## Signing

`signing/app.keystore` is the key every APK so far has been signed with (a standard Android
debug key, password `android`). Keep using it so new versions install over the existing app.
It's fine for a private, personal app; don't publish APKs signed with it on a store.

## Installing on the phone and car

1. Install the APK (allow installs from your browser or file manager when asked).
2. Android Auto hides apps not from the Play Store: in Android Auto settings tap **Version**
   ~10 times to turn on developer mode, then ⋮ → **Developer settings** → tick **Unknown sources**.

## Caveats

- The streams come from a third-party relay (`radios.crabdance.com`), found on tamilradios.com.
  They can change or stop without notice; update the URLs in `Stations.kt`.
- Schedules were typed in by hand from advertising-agency listings (bookmyad.com,
  excellentpublicity.com), not official station schedules.
