# Android build notes

See [README.md](README.md#android-build--apk) for the authoritative setup, signing secrets and current verification limitations.

- App ID: `com.aether.audio.player`
- Capacitor 8, Media3 1.5.1, minSdk 24, compile/target SDK 36, Java 21
- Version code 2 / version name 1.1.0
- Playback: ExoPlayer owned by the main looper, MediaSessionService lifecycle, native queue for small libraries, bounded single-track mode for large libraries, and strict no-WebView-audio routing
- DSP: `AetherDspProcessor` in the Media3 audio sink; ten peaking filters, two shelves, preamp, stereo width, PCM16 output
- Local files: app-private `filesDir/aether-tracks`, metadata in IndexedDB, token-protected loopback raw-byte import with bounded Base64 fallback chunks; the loopback server starts only for an import and uses one connection worker
- Low-RAM imports: SHA-256 is calculated in 256 KB slices in a module worker, with a bounded main-thread fallback; the complete audio file is never loaded into one `ArrayBuffer` for hashing
- Cleartext denied globally; network security permits only localhost/127.0.0.1 for the import server. Mixed WebView content is denied, so import may use bridge chunks instead.
- Playback service is non-exported; user audio is excluded from Android backup by `allowBackup=false`.
- Release signing reads environment variables; no key is generated, stored or committed by the app.

Build with `npm run android:apk` on a machine with Java 21/SDK 36. A successful build emits `android/app/build/outputs/apk/debug/app-debug.apk`.

**Verified in GitHub Actions:** [run 41317759218](https://github.com/ayushghbk-afk/Music-player-/actions/runs/41317759218) successfully compiled `assembleDebug`, passed `lintDebug`, verified the debug APK with `apksigner`, and uploaded `aether-debug-apk`. Download/extract that artifact to get `app-debug.apk`. The runner is pinned to Ubuntu 22.04 and uses its preinstalled SDK manager; API-27 theme attributes are version-qualified so minSdk 24 stays supported.

The sandbox still has no native SDK. Physical-device playback, OEM background policies and signed/minified production release behavior remain unverified. The downloadable build uses a debug signing identity, not a release key.

## Device audio discovery

On Android, the app asks for music/audio access on first launch and scans
MediaStore (including mounted external volumes) in pages of 100 tracks. Each
page has an `_ID` cursor, so a large library is not serialized into one
WebView/native bridge payload. Discovered audio is played through its
`content://` URI without copying or modifying the original file. Returning to
the foreground reloads saved metadata; use the circular arrow in the header to
rescan new device files or retry permission. If access is denied, enable Music
and audio access in Android settings or use manual import instead. Removing a
discovered track hides it from the app and leaves the original file untouched.
Files in private app folders, protected downloads, or excluded from Android's
media index cannot be discovered. Previously imported copies can appear
alongside their originals. Available codecs depend on the device.

## Low-memory playback behavior

- ExoPlayer uses a bounded load controller. Low-RAM devices get a 1 MB target
  buffer, at most 3 seconds of buffering, and no retained back buffer; other
  devices retain a larger buffer for smoother playback.
- When Android reports moderate or critical memory trimming, the activity
  clears only the WebView's RAM cache. It does not pause or stop native music.
- Libraries with more than 128 tracks use one native `MediaItem` at a time
  instead of sending the entire queue across the bridge. The app handles
  next/previous, shuffle and repeat while the WebView is alive. If Android
  kills the WebView, the current foreground-service track can continue, but
  queue advancement may require reopening the app.
- Position updates are sent less frequently and are not sent after the
  WebView listener has been destroyed.

These changes reduce memory pressure; they do not guarantee that Android will
never kill an app under extreme system pressure. Physical-device playback,
OEM background policies and signed/minified release behavior still require
real-device testing.
