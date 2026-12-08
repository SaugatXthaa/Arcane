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
for d in app components lib scripts hooks plugins; do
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
git commit -q -m "ARCANE v3.12.0 — profile cleanup, white-box fix, manga multi-source engine, 3D page-curl reader, offline manga downloads

- YOU TAB: Playlists section removed; settings search moved ABOVE the watch-history shelf; Playlists also removed from the full-history page.
- WHITE BOXES FIXED for real: the logo play glyph, 'Find something to watch' pill, notification badge and My-List score pills rendered as solid white boxes in dark mode (white text on white brand) — all converted to the proper bg-brand text-bg pairing; logo glyph now uses var(--brand-text).
- DOWNLOADS: the storage/usage card is removed from the Downloads page completely.
- MANGA MULTI-SOURCE ENGINE: 346 built-in sources generated from the Yomou/keiyoushi catalogs (MangaThemesia 114, Madara 91, ZeistManga, MangaHub HTML driver, GigaViewer GraphQL, Keyoapp __NEXT_DATA__, Manganato family, WeebCentral, FoolSlide, Iken + MangaDex flagship) served by server-side template-family drivers behind /api/manga with the Cloudflare-aware cfhttp transport (cookie jars, curl TLS fallback, DoH).
- EXTENSIONS: searchable source catalog with language filters (20 languages), pinned sources, enable/disable and live per-source health dots — managed in the new Manga settings (gear on the manga tab).
- FIVE-TAB manga experience (Yomou parity): Explore, History (Continue Reading), Favorites (library + downloaded chapters), Suggestions, Updates with new-chapter badges.
- SEARCH EVERYTHING AT ONCE: one query fans out across every enabled source; missing titles fall back to the Alternatives pass.
- 3D PAGE CURL READER (default): finger-following fold geometry, release physics (velocity + distance), mirrored back face, fold shadows, idle corner hint, RTL/LTR, tap zones, volume-key paging, auto-turn, two-page spread, e-ink mode — works on APK, iOS and web (iOS previously silently fell back to vertical scroll).
- CLASSIC READER (secondary): paged LTR/RTL, vertical scroll, webtoon strip with zoom, crop, gap and fit controls.
- MANGA OFFLINE DOWNLOADS: multi-select chapters, parallel workers (1-6 configurable), data-URL page storage in IndexedDB, resumable queue that survives app restarts, offline badges, zero-network offline reading.
- READING STATISTICS: chapters read + time spent per manga; INCOGNITO mode skips history + stats.
- /api/manga + /api/manga-img added to the production server allowlist (addon proxy no longer captures them); manga-img relay serves every foreign cover/page through our origin.
- APK 3.12.0 (versionCode 19) + matching unsigned IPA; OTA manifest updated."
git remote add origin "$REMOTE"
git push -q --force origin main
echo "pushed to GitHub (main)"
