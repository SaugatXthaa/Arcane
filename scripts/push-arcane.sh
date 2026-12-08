#!/usr/bin/env bash
# Builds the clean ARCANE source snapshot and pushes it to GitHub.
set -euo pipefail

SRC=/home/z/my-project/anime-app
DST=/tmp/arcane-repo
REMOTE="https://SaugatXthaa:$(cat /home/z/my-project/.arcane-token)@github.com/SaugatXthaa/Arcane.git"

rm -rf "$DST"
mkdir -p "$DST"
cd "$SRC"

# top-level project files
for f in .gitignore AGENTS.md README.md capacitor.config.json eslint.config.mjs next-env.d.ts next.config.ts package.json package-lock.json tsconfig.json; do
  [ -e "$f" ] && cp -r "$f" "$DST/"
done

# source trees (no build output, no deps)
for d in app components lib scripts hooks plugins ios; do
  cp -r "$d" "$DST/$d"
done

# public assets (artifacts incl. APK/IPA, shaders, oauth, manifest, icons)
mkdir -p "$DST/public"
cp -r public/artifacts public/shaders public/oauth public/manifest.webmanifest public/ota-manifest.json public/icon-192.png public/icon-512.png "$DST/public/" 2>/dev/null || true
for f in file.svg globe.svg next.svg vercel.svg window.svg favicon.ico; do
  [ -e "public/$f" ] && cp "public/$f" "$DST/public/"
done
# app icons from static export (referenced by layout)
cp out-mobile/icon.svg "$DST/public/icon.svg" 2>/dev/null || cp app/icon.svg "$DST/public/icon.svg" 2>/dev/null || true

# android shell (source + wrapper + keystore, no build outputs)
mkdir -p "$DST/android"
(cd android && tar cf - \
  --exclude='build' --exclude='.gradle' --exclude='local.properties' \
  app build.gradle gradle gradlew gradlew.bat settings.gradle variables.gradle capacitor.settings.gradle build.gradle 2>/dev/null) | tar xf - -C "$DST/android"

# integrated PhoeniX addon (source only)
mkdir -p "$DST/addon"
(cd addon && tar cf - --exclude='node_modules' --exclude='.git' src public package.json package-lock.json) | tar xf - -C "$DST/addon"

cd "$DST"
git init -q -b main
git config user.name "SaugatXthaa"
git config user.email "SaugatXthaa@users.noreply.github.com"
git add -A
git commit -q -m "ARCANE v3.13.0 — manga 404 engine fixes, Manga reader settings, landscape fullscreen, Fit/Zoom/Fill

- MANGA 404 FIXED AT THE ENGINE LEVEL: Iken (api.<host> /api/query|post|chapters|chapter port from keiyoushi Dto), Keyoapp (_ajax=search JSON of the v2 htmx theme + v1 /series/ fallback, chapters via _chapters_html=1), FoolSlide (modern theme series anchors), MangaPill (trending grid + /chapters + inline picture pages), MangaKatana (.item grid, slug-scoped chapter list, inline image-array reader pages), MangaCatalog (overrides.entries browse), ZeistManga (Blogger JSON feed with series/chapter filtering), MangaTown (/hot/ + /latest/); upstream JSON error bodies now throw EngineError instead of parsing into empty lists; every driver fails loudly so the UI can retry and fall back to MangaDex.
- 14 dead sources pruned (bato.to closed, comick moved, likemanga JS shell, dead keyoapp hosts, atsumoe, sushiscan.fr, mangatellers, okyykomik).
- CLIENT RESILIENCE: mangaApi retries transient 404/5xx once (the 'manga api 404' toast), browse retries once then falls back to MangaDex with a clear toast; catalog fetch is origin-aware in the shells.
- SETTINGS: manga reader settings moved out of Player settings and the manga-tab settings into a dedicated Settings > Manga reader entry directly below Playback settings (page turn style, direction, auto turn, volume keys, tap zones, e-ink).
- FULLSCREEN LANDSCAPE: Android locks sensor-landscape via AnimeNative.setImmersive; iOS hands the video to the system AVPlayer (webkitEnterFullscreen) — the only real landscape takeover in a WKWebView — with presentation-mode sync; iOS shell capabilities (plain WKWebView, no Capacitor bridge) handled explicitly.
- FIT / ZOOM / FILL: video scaling segmented control in the fullscreen controls of BOTH players (persisted videoFit setting).
- 3D PAGE CURL: native Compose PageCurl activity on Android with absolute /api/manga-img relays; in-page CurlReader (same 3D fold physics) on iOS and web; resume + preloading; native-reader availability no longer misfires on the anime:// shell.
- iOS shell: DeviceStoragePlugin + AnimeNativePlugin + MangaReaderPlugin registered in the Capacitor layer for future shell builds; Xcode project updated.
- APK 3.13.0 (versionCode 20) + matching unsigned IPA; OTA manifest updated."
git remote add origin "$REMOTE"
git push -q --force origin main
echo "pushed to GitHub (main)"
