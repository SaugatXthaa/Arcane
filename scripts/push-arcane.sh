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
git commit -q -m "ARCANE v3.9.0 — production routing fix, black-first theme, resilient downloads, stable 1GB runtime

- PRODUCTION ROUTER FIX: /api/anilist, /api/download-job, /api/download-file and /api/mangadex-img were captured by the addon's blanket /api/ prefix and answered 'Cannot POST' — every catalog tab showed skeletons/white and downloads 404'd. All app API routes are Next-owned now.
- WHITE SCREENS FIXED: theme default is black-first dark everywhere (head script and settings store agreed for the first time); one-time migration flips legacy 'system' stores back to black.
- CATALOG CACHE FIXED: IndexedDB cacheSet never passed the key (DataError swallowed) — the whole catalog cache silently never worked; every page re-fetched AniList. Keys are stored now.
- WATCH CRASH FIXED: getMediaDetail crashed with 'reading characters' when a relay error resolved as data; clean failure + direct-endpoint fallback instead.
- EVERY STREAM PROXY-WRAPPED: all lanes' foreign URLs are wrapped through /api/proxy at resolve time (provider CDNs send no CORS headers — raw lanes listed but never played).
- TLS-FINGERPRINT CASCADE: download engine + playback proxy retry WAF-guarded CDNs (media.settlar.io 403s undici) through a binary-safe curl --http2 transport with the stream's own headers.
- DOWNLOADS: proxy URLs unwrap to the upstream before the job starts; 7-lane segment fetch; stall watchdog errors cleanly when a CDN token dies; the client auto-retries once with a freshly resolved link after a throttle-window backoff.
- 1GB RUNTIME STABILITY: measured OOM chain fixed — Next-owned routes, tiered lane pool (12 core lanes + deep lanes on refetch/thin-core), MALLOC_ARENA_MAX=2 (RSS crept to ~1000MB via glibc arena bloat), heap caps sized to real usage (256-320MB), addon cache-keeper off, local addon child disabled (resolver uses the remote Render addon; playback flows through our own proxy).
- Home randomizes ONLY on pull-to-refresh (YouTube rule); empty snapshots no longer stick forever.
- PiP same-to-same YTKACE: free drag, pinch zoom, corner snap, fling-to-dismiss, seekable bar, tap-to-expand.
" 
git remote add origin "$REMOTE"
git push -q --force origin main
echo "PUSHED"
git log --oneline -1
