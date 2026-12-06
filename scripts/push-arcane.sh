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

# public assets (downloads incl. APK/IPA, shaders, oauth, manifest, icons)
mkdir -p "$DST/public"
cp -r public/downloads public/shaders public/oauth public/manifest.webmanifest public/ota-manifest.json public/icon-192.png public/icon-512.png "$DST/public/" 2>/dev/null || true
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
git commit -q -m "ARCANE v3.7.0 — 16 providers vendored, Cloudflare bypass, APK WebView harvester

- 16 permanently-integrated anime providers (no runtime repo dependency):
  PhoeniX, AniPm (settlar API sub/hardsub/dub), MegaPlay, JustAnime, Vidly,
  MKissa, Animeya, AnimeGG, AnimePahe, MMani, AniZone, 123Anime, Anikoto,
  KickAssAnime, UniqueStream, Miruro
- AniZone lane rebuilt on the LIVE site (Livewire embedded JSON payloads:
  /anime?search + /anime/{slug}/{ep} + vidstackPlayer) — was returning
  zero servers since the site dropped its old HTML routes
- Animeya lane rebuilt for the EMBED era: vidnest/filemoon/streamwish
  embeds are harvested for m3u8 playlists (dango extractEpisodeHls port);
  dead myanime.sharepoint.com direct links excluded (NXDOMAIN worldwide)
- Cloudflare bypass (ported from aniview + dango): Chrome header
  impersonation, curl h2, python3 transports, per-origin cookie jars with
  cf_clearance reuse, DoH resolution
- APK WebView harvester (aniview CloudflareNet pattern): CF-gated origins
  (AnimePahe) resolve on-device through an offscreen native WebView whose
  cf_clearance + exact WebView UA ride the native SecureHttp lane; servers
  merge as a late wave, never yanking the playing stream
- DoH multi-resolver + site relay fixes (DNS errors), real device storage
  (StatFs), genre chips hide with the header on scroll, adult default OFF
- AniList rides the site relay so the packaged shells never blank-screen"
git remote add origin "$REMOTE"
git push -q --force origin main
echo "PUSHED"
git log --oneline -1
