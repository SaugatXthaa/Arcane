# ARCANE — Native Anime + Manga App (Android + iOS)

**v3.39.0 — the :ytplayer replica is the default player on both platforms.**
Kotlin Multiplatform (KMP) + Compose Multiplatform (CMP) native app; the old
built-in ExoPlayer/AVPlayer player UI is permanently removed — playback runs
inside the bundled :ytplayer YouTube replica (one shared web bundle, no
Capacitor, no web shell around the app).

## Architecture

```
composeApp/
├── src/commonMain/        # ALL shared code
│   ├── data/anilist/      # AniList GraphQL client (the only catalog source)
│   ├── data/mangadex/     # MangaDex direct client (no proxy → 502 fixed)
│   ├── data/providers/    # 16 on-device stream provider lanes (502/507 fixed)
│   ├── data/calendar/     # exact local-timezone airing calendar
│   ├── player/            # :ytplayer player glue (PlayerEngine contract, WebPlayer, PlayerHost)
│   ├── downloads/         # native download engine contract
│   ├── voice/             # voice search contract
│   ├── ui/                # Home / Manga / Schedule / My List / Downloads / You
│   └── core/              # theme (ytkace dark/OLED), storage, network
├── src/androidMain/       # WebViewPlayerEngine (bundled :ytplayer) + DownloadService + SpeechRecognizer
├── src/androidMain/assets/webplayer/   # the :ytplayer static bundle (the default player UI)
└── src/iosMain/           # WebViewPlayerEngine (WKWebView) + URLSession + SFSpeechRecognizer
iosApp/                    # Swift shell (Xcode / xtool 2.0) + XTOOL.md
.github/workflows/ios-ipa.yml  # CI: macos-15 runner builds the unsigned IPA
```

## What's native now

| Layer | Android | iOS |
|---|---|---|
| Player | **:ytplayer replica** (bundled web player in a WebView; hls.js + native fallback) | **:ytplayer replica** (same bundle in a WKWebView; hls.js + native fallback) |
| Gestures | inside the :ytplayer replica (double-tap ripple, live scrub, brightness/volume edge sliders, hold 2x, pinch) | same web player |
| Fullscreen | sensor landscape + immersive + cutout | Info.plist orientations |
| PiP | floating window in-app + native system PiP (WebView re-parented) | floating window in-app |
| Downloads | Media3 DownloadService (CDN-direct, resumable) | URLSession (CDN-direct) |
| Voice search | android.speech.SpeechRecognizer | SFSpeechRecognizer |
| Catalog | AniList GraphQL (direct) | same |
| Manga | MangaDex (direct) | same |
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
