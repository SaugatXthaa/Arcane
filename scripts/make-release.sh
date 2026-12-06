#!/usr/bin/env bash
# Creates the GitHub release v3.4.0 on SaugatXthaa/Arcane with APK + IPA.
set -euo pipefail

cat > /tmp/release-body.md <<'EOF'
# ARCANE v3.4.0

Player fixed end-to-end, audio language switching, faster streams.

## Playback — faster and finally working in the apps
- **Tap-to-play prefetch** — every anime card starts resolving servers the moment you tap it; playback begins the second the watch page renders (no "finding servers" phase)
- **Fixed the apps' "no servers / server unavailable" loop** — `/api/streams` now answers with `CORS *` and **absolute** server URLs, so the Android APK and iOS IPA shells can resolve and play every server
- **Auto-fallback** — dead links are skipped automatically in the background; the toast no longer blocks playback
- All servers play inside ARCANE's own player, with auto quality, speed, subtitles, PiP, and the full settings menu

## Home — YouTube UI parity
- **Single-column video feed** (like the YouTube app): full-width thumbnail boxes for Trending / Popular / Top 10 / Discover
- **Round anime cover avatars** beside every title + popularity on the home feed, explore/results cards, and the watch page channel row
- **Hero top video fits properly** (object-cover + channel avatar row)
- **Removed from ALL tabs**: the hamburger sidebar menu, the top-corner profile button, and the "web" label — header is brand + search + notifications, exactly like YouTube
- Home reload still reshuffles content (YouTube-style refresh) with infinite scroll (old + new + everything)

## Adult content
- Adult (Ecchi) toggle now **mixes adult content together with normal content** in every section (merged normal + adult queries, interleaved) — never adult-only

## Fixes
- Server sheet no longer shows the literal `tLang("watch_auto")` text
- Home top background fits properly on all devices
- Corrupted DoH helper fixed; mobile export and IPA build scripts committed

## Downloads
- `ARCANE-3.4.0-signed.apk` — signed Android APK (install directly, versionCode 10)
- `ARCANE-3.4.0-unsigned.ipa` — unsigned iOS IPA (sideload via AltStore/TrollStore/Xcode)

AniList + MyAnimeList catalogs. Works fully offline, no account needed.
EOF

python3 - << 'PYEOF'
import json, os, urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'

body = open('/tmp/release-body.md', encoding='utf-8').read()

req = urllib.request.Request(f'{api}/releases', data=json.dumps({
    'tag_name': 'v3.4.0',
    'target_commitish': 'main',
    'name': 'ARCANE v3.4.0 — instant playback + YouTube-style home',
    'body': body,
    'draft': False,
    'prerelease': False,
}).encode(), headers={'Authorization': f'Bearer {token}', 'Accept': 'application/vnd.github+json', 'Content-Type': 'application/json'})
r = urllib.request.urlopen(req)
release = json.load(r)
print('release id:', release['id'], release['html_url'])

def upload(path, name, ctype):
    size = os.path.getsize(path)
    url = f'https://uploads.github.com/repos/SaugatXthaa/Arcane/releases/{release["id"]}/assets?name={name}'
    data = open(path, 'rb').read()
    req = urllib.request.Request(url, data=data, headers={
        'Authorization': f'Bearer {token}',
        'Content-Type': ctype,
        'Content-Length': str(size),
    })
    r = urllib.request.urlopen(req)
    asset = json.load(r)
    print('asset:', asset['name'], asset['size'], asset['browser_download_url'])

upload('/home/z/my-project/anime-app/public/downloads/ARCANE-3.4.0-signed.apk', 'ARCANE-3.4.0-signed.apk', 'application/vnd.android.package-archive')
upload('/home/z/my-project/anime-app/public/downloads/ARCANE-3.4.0-unsigned.ipa', 'ARCANE-3.4.0-unsigned.ipa', 'application/octet-stream')
PYEOF
