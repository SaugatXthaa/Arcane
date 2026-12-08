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

# CI (native iOS IPA build on the macOS runner)
mkdir -p "$DST/.github"
[ -d .github/workflows ] && cp -r .github/workflows "$DST/.github/"

# integrated PhoeniX addon (source only)
mkdir -p "$DST/addon"
(cd addon && tar cf - --exclude='node_modules' --exclude='.git' src public package.json package-lock.json) | tar xf - -C "$DST/addon"

cd "$DST"
git init -q -b main
git config user.name "SaugatXthaa"
git config user.email "SaugatXthaa@users.noreply.github.com"
git add -A
git commit -q -m "ARCANE v3.18.0 — YouTube description sheet, schedule timezone fix, download lanes

- DESCRIPTION SHEET (YouTube same-to-same from the ytkace reference recording): the watch page gets the single-line info strip (@handle, likes, views, date, #genres ... more, bold handle + bold more exactly like the recording); the bold 'more' (and the title) opens the description bottom sheet: full title + X close, channel row with round avatar, member count and the white Add-to-list Subscribe pill, Likes/Views/Aired stat columns with hairline dividers, and the description card with the outlined 'See more' pill that animates open on a measured max-height and collapses on 'Show less'; the expanded card carries the full metadata grid (Format/Status/Season/Episodes with live countdown/Duration/Source/Studios/Genres/Start date/Score/Popularity/Favourites/Synonyms/Hashtag) plus Watch-on links; the watch action row is YouTube's icon row (avatar, white pill, like, dislike, share, download, comments) with the Audio/Server chips kept below.
- AIRING SCHEDULE TIMEZONE FIX: days are grouped by the DEVICE's local calendar, never UTC — Wednesday 9 starts from its real 2 AM / 3 AM entries (they mark themselves 'aired' the moment the instant passes, 30s ticker), Tuesday 8 reads all-aired, times render in device time, a 15-date strip (7 back / 7 ahead, free scroll, no arrows) selects exact dates, and busy days paginate past AniList's 50-entry page cap so nothing is truncated.
- DOWNLOAD ENGINE LANE FIX (root cause of queued -> error -> disappears): 'Both' audio used to queue the dub and sub lanes onto ONE task key, so the second startDownload reset the first task mid-flight and both records fought over one key; every lane now owns its task key, record, blob and OPFS file (dub keeps its own -dub keys), canceling a queued task is honored instantly at run start, transient status-poll failures no longer kill healthy jobs (10-failure tolerance with network-loss message), canceled tasks clean up instead of lingering as error cards, and getDownload falls back to the dub record so the watch page chip reflects dub-only downloads.
- CI: GitHub Actions workflow compiles the REAL native iOS shell (SFSpeechRecognizer voice search, native manga page curl, ScreenMode) on a macOS runner and attaches the unsigned IPA to this release.
- Signed APK 3.18.0 (versionCode 27) + IPA 3.18.0; OTA manifest updated."
git remote add origin "$REMOTE"
git push -q --force origin main
echo "pushed to GitHub (main)"
