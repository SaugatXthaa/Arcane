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
git commit -q -m "ARCANE v3.8.0 — downloads engine, gotaku lane, Sub/Hardsub/Dub, YTKACE PiP, home pull-to-refresh

- DOWNLOADS FIXED FOR REAL: /api/download engine shipped — HLS parsed,
  segments fetched 10-lane parallel (full speed), remuxed to a real MP4
  (ffmpeg cat-pipe stdin remux, mux.js fMP4 fallback) and streamed with
  Content-Disposition; internal OPFS + external Android system
  DownloadManager both work — no more 'failed' + 404 page takeover
- True background downloads: new AnimeNativePlugin hands every external
  download to Android's DownloadManager (notification, resume, app can be
  closed); multi-episode batch queue with quality fallback
- Sub / Hardsub / Dub audio model everywhere: resolver tags lanes, player
  audio menu + watch-page audio sheet + download sheet + settings use the
  three lanes (sub-family cascades: sub <-> hardsub fallback)
- GOTAKU.TO vendored as a direct ARCANE lane: k-ladder + AES-GCM seal +
  embed session chain ported (lib/server/gotaku.ts); decrypted HLS tree +
  de-obfuscated segments served from our own origin (/api/gotaku/hls +
  /api/gotaku/seg, HMAC-signed payloads); hard_sub/soft_sub/dub servers
  validated before listing; intro/outro skip windows ride the lane
- PiP rebuilt same-to-same as YTKACE GlobalDownloadMiniPlayer: free drag,
  pinch zoom (sizes persist), corner spring-snap, fling-to-dismiss,
  seekable progress bar, tap-to-expand
- SponsorBlock-equivalent: skip pills + progress markers + auto-skip from
  the lane's intro/outro; loop episode + playback queue in both players
- Home keeps its content across tab switches; re-randomizes ONLY on
  pull-to-refresh (YouTube rule) with a rubber-band pull indicator
- White screens fixed: Android force-dark disabled (styles.xml), system
  theme resolves dark inside the shells, color-scheme synced
- YTKACE upgrades: searchable settings, tab hide/reorder (Settings >
  Navigation), glass tab bar parity, share sheet, OP/ED skip setting
- v3.8.0 (build 14), OTA manifest + signed APK + unsigned IPA in /artifacts"
git remote add origin "$REMOTE"
git push -q --force origin main
echo "PUSHED"
git log --oneline -1
