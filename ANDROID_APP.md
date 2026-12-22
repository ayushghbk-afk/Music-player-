# Native Android app and APK

The Android APK is a native Kotlin/Compose and Media3 application. Capacitor,
the WebView activity, the web asset sync, and the JavaScript playback bridge are
not part of the Android Gradle/APK path. The web source remains in the repository
for the separate web player; it is not used to build the APK.

## Build an APK

Use Java 21 and Android SDK 36, then run either command:

```sh
npm run android:apk
# or
cd android && ./gradlew :app:assembleDebug
```

The debug APK is written to:

`android/app/build/outputs/apk/debug/app-debug.apk`

`npm run build:android` and `npm run android:apk` both invoke native Gradle
assembly directly. They do not run Vite, Capacitor sync, or an npm web build.

The **Native Android APK** GitHub Actions workflow runs on pushes to `main` and
`arena/**`, on pull requests targeting `main`, and on manual dispatch. It runs
`testDebugUnitTest`, `assembleDebug`, and `lintDebug`, verifies the debug APK
with `apksigner`, and uploads the `aether-native-debug-apk` artifact. It does not
require npm dependencies. See [PR #20](https://github.com/ayushghbk-afk/Music-player-/pull/20)
for the current build and artifact.

## Native architecture

- `MainActivity.kt` hosts Compose Library, Search, Studio, and Now Playing UI.
- `MusicRepository.kt` discovers device audio through MediaStore. Android 11+
  uses 100-row query pages; older versions use the compatibility query. The
  previous library is retained if a scan fails.
- `PlaybackManager.java` owns one ExoPlayer instance with bounded low-RAM
  buffers and the native `AetherDspProcessor` attached to Media3's audio sink.
- `MusicPlayerService.java` owns the foreground MediaSession and notification
  transport. Compose and notification controls use the same player.
- Libraries larger than 128 tracks keep their full list in the lazy Compose
  model but use a bounded single-item ExoPlayer queue. Next/previous, shuffle,
  repeat, and queue selection navigate the native library model.
- Artwork is loaded by Coil from the native MediaStore artwork URI. Original
  audio files are played from their `content://` URIs and are not modified.

## Native Studio

The Studio destination is implemented in Android Compose, not in the web app.
Its persistent controls update the existing native DSP through
`StudioController` and `PlaybackManager.applyEQ`:

- ten peaking EQ bands, preamp, bass/treble shelving, stereo width, balance,
  mono, automatic headroom, and peak protection;
- the native system rack's high/low-pass filters, three parametric bands,
  output trim, delay, and left/right polarity;
- measured left/right/peak levels from processed PCM. These are estimates, not
  a true-peak or loudness certification, and do not require microphone access.

Settings are bounded before being passed to `StudioRack`/`AetherDspProcessor`.
The DSP uses crossfaded setting banks to avoid abrupt slider changes.

## Signing and verification limits

Debug builds use Android's standard debug signing identity. The existing
optional release-signing environment variables are unchanged; no new keystore,
password, token, or signer was added. The requested single production signing
identity still needs to be specified before a production release is distributed.

GitHub Actions validates compilation, native unit tests, lint, APK assembly, and
the debug signature. Physical-device playback, OEM background/audio policies,
and minified release behavior still require testing on a real device. A signed
release is only produced by manual workflow dispatch with the configured
repository signing secrets.
