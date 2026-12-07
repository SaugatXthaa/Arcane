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
for d in app components lib scripts; do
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
git commit -q -m "ARCANE v3.9.1 — real sub/dub switching, stream validation, YouTube-parity PiP, watch history

- SUB/DUB SWITCHING FIXED FOR REAL: switchAudio now yanks the auto-lock + serverId SYNCHRONOUSLY before the settings re-render — the selected-server memo was recomputing with the stale lock, so a playing stream never changed ('menu shows Dub, audio stays Japanese'). Verified live in both directions with playback active and position carried.
- DUB 2X AUDIO FIXED: rate self-heal guard on both players — any playbackRate that the user did not choose (leaked hold-2x after pointercancel) snaps back to the chosen speed within one ratechange tick; hold-2x never arms on control buttons and resets on cancel/leave/unmount.
- STREAM VALIDATION: the resolver probes candidate streams and checks the BODY (#EXTM3U / media content-type) — Cloudflare block pages used to pass the old status-only probe, got listed first, and corrupted playback; dead lanes now sink to the back and the picker starts on proven-alive servers. Proxy refuses non-playlist bodies (fast 502) so hls.js fails over instantly instead of playing garbage.
- PiP (YTKACE/YouTube same-to-same): landscape 16:9 window enforced (no portrait), video-attach race fixed via callback ref (black dead box), gesture priority fixed (vertical swipe down docks the portrait card; only horizontal flings dismiss), WebView-safe pointer capture (try/catch), pinch zoom, corner snap, tap-to-expand, seekable scrub bar with thumb, docked card shows title + play/expand/close + progress.
- FULLSCREEN GESTURES: swipe down exits fullscreen (YouTube parity) on both players.
- GENRE CHIPS fade away fully (opacity 0 + pointer-events none) when scrolling the feed, return on scroll-up.
- WATCH HISTORY rebuilt same-to-same as the YouTube You tab: identity card, History row of thumbnails with red progress, Playlists (Liked / Watch later / Downloads), grouped full history with search + pause/clear.
- Player settings menu scrolls (max-h 62vh) — Servers/Audio/Subtitles rows reachable on small screens; audio labels exactly Sub / Hardsub / Dub everywhere (menu, chip, toasts).
- PRODUCTION 502 fixed by redeploy; OTA manifest + signed APK 3.9.1 (versionCode 16) + unsigned IPA shipped."

