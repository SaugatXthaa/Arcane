# ARCANE — Native Anime + Manga App (Android + iOS)

**v3.40.0 — fully NATIVE playback on both platforms.**
Kotlin Multiplatform (KMP) + Compose Multiplatform (CMP) native app. The
YouTube-replica player is now a NATIVE KMP+Compose player: Media3/ExoPlayer
on Android, AVPlayer on iOS, one shared Compose Multiplatform chrome (the
same YouTube-style controls, gestures, PiP and settings on both). There is
NO WebView, no Chrome custom tab, and no bundled web player anywhere in the
playback path — the WebView player engine and the :ytplayer web bundle were
removed permanently.

## Architecture

```
composeApp/
├── src/commonMain/        # ALL shared code
│   ├── data/anilist/      # AniList GraphQL client (the only catalog source)
│   ├── data/mangadex/     # MangaDex direct client (no proxy → 502 fixed)
│   ├── data/providers/    # 16 on-device stream provider lanes (502/507 fixed)
│   ├── data/calendar/     # exact local-timezone airing calendar
│   ├── player/            # native player glue (PlayerEngine contract, ArcanePlayer chrome, PlayerCues)
│   ├── downloads/         # native download engine contract
│   ├── voice/             # voice search contract
│   ├── ui/                # Home / Manga / Schedule / My List / Downloads / You
│   └── core/              # theme (ytkace dark/OLED), storage, network
├── src/androidMain/       # ExoPlayerEngine (Media3: HLS/DASH/SS + MP4/MKV/WebM/TS/MP3…) + PlaybackService + DownloadService
└── src/iosMain/           # AVPlayerEngine (AVFoundation: HLS + MP4/M4V/MOV) + URLSession + SFSpeechRecognizer
iosApp/                    # Swift shell (Xcode / xtool 2.0) + XTOOL.md
.github/workflows/ios-ipa.yml  # CI: macos-15 runner builds the unsigned IPA
```

## What's native now

| Layer | Android | iOS |
|---|---|---|
| Player | **native Media3/ExoPlayer + shared Compose chrome** (HLS, DASH, SS, MP4, MKV, WebM, TS, MP3 — all seekable) | **native AVPlayer + the SAME shared Compose chrome** (HLS, MP4/M4V/MOV — seekable) |
| Gestures | shared Compose funnel (double-tap ripple, live scrub, brightness/volume edge sliders, hold 2x, pinch) | identical (same code) |
| Fullscreen | sensor landscape + immersive + cutout | Info.plist orientations |
| PiP | floating window in-app + native system PiP (video-only reflow) | floating window in-app + AVPictureInPictureController |
| Downloads | Media3 DownloadService (CDN-direct, resumable) | URLSession (CDN-direct) |
| Voice search | android.speech.SpeechRecognizer | SFSpeechRecognizer |
| Catalog | AniList GraphQL (direct) | same |
| Manga | MangaDex (direct) | same |
| Captions | engine cues (external VTT/SRT + embedded HLS) drawn by the shared overlay | external VTT/SRT parsed by the shared Kotlin parser, same overlay |
| Fonts | Roboto (system) | Roboto bundled |

## Provider engine (on-device)

All 16 lanes run **on the device** — the dead serverless proxy (502/507)
is gone: MegaPlay, JustAnime, AniPm, Vidly, Anikoto (sub/dub), KickAssAnime
(sub/dub), UniqueStream (sub/dub), MMani, Gotaku, Mkissa, AnimePahe,
Miruro (sub/dub), AniZone, AnimeGG, Anime123. Pure-Kotlin AES-256
CBC/CTR/GCM + SHA-256/HMAC for the lanes that need payload decryption.
Fast-first wave resolution with per-lane guards and auto server fallback.

## Build

### Android APK
```bash
./gradlew :composeApp:assembleDebug          # or assembleRelease
```

### iOS (macOS + Xcode)
```bash
cd iosApp && xcodebuild -project Arcane.xcodeproj -scheme iosApp \
  -configuration Release -sdk iphoneos -destination generic/platform/iOS build
```
The Xcode build phase runs `./gradlew :composeApp:embedAndSignAppleFrameworkForXcode`.

### CI (GitHub Actions)
`.github/workflows/native-release.yml` builds the APK and the IPA and
publishes both to a GitHub Release.

## Requirements
- Android 7.0+ (minSdk 24)
- iOS 15+ (iPhone/iPad)
