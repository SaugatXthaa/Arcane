#!/usr/bin/env bash
# Creates the GitHub release v3.7.0 on SaugatXthaa/Arcane with APK + IPA.
set -euo pipefail

cat > /tmp/release-body.md <<'EOF'
# ARCANE v3.7.0

16 anime providers permanently vendored, Cloudflare bypass, on-device WebView harvester, AniZone + AniPm fixed.

## Servers — every provider lives inside the app now
- **16 permanently-integrated providers** (no runtime dependency on any external repo): PhoeniX, AniPm, MegaPlay, JustAnime, Vidly, MKissa, Animeya, AnimeGG, AnimePahe, MMani, AniZone, 123Anime, Anikoto, KickAssAnime, UniqueStream, Miruro
- **AniPm fixed** — rebuilt on their new settlar API: `AniPm Sub` (Japanese soft subs), `AniPm Hardsub` (burned-in), `AniPm Dub` (English) for every episode
- **AniZone fixed** — rebuilt on the live site's Livewire payloads (`/anime?search` + `/anime/{slug}/{ep}` + `vidstackPlayer`): Japanese audio, English soft subs, multi-audio HLS (JP + EN tracks in one playlist)
- **Animeya rebuilt for the embed era** — vidnest/filemoon/streamwish embeds are harvested for m3u8 playlists; dead direct links excluded
- **Both audios for every anime**: sub (Japanese) + dub (English) lanes per episode; extra provider languages surface in the language selector when a source ships them
- The resolver answers the **instant** the first lane yields, then quietly grows the list as late lanes land — no "finding servers", no dead time

## Cloudflare bypass (ported from aniview + dango)
- Full Chrome header impersonation, curl --http2 transport, python3 transport, per-origin cookie jars with `cf_clearance` reuse, DoH resolution
- **APK WebView harvester** (aniview's CloudflareNet pattern): origins that block datacenter IPs (AnimePahe) resolve **on-device** — an offscreen native WebView passes the managed challenge, the harvested clearance + the WebView's exact user agent ride the native SecureHttp lane, and the servers merge as a late wave without interrupting playback

## Fixes carried in this release
- DNS errors fixed in the app: AniList rides the site relay, and a native DoH bridge (SecureHttp) retries failed requests over DNS-over-HTTPS with TLS/SNI intact
- Real device storage on Settings > Downloads (StatFs — actual used/free, no invented numbers)
- Genre chips hide with the header on scroll-down (YouTube-style)
- Adult content default OFF (enable in content settings to mix with normal)
- Random white screens fixed: dark global/route error boundaries with Retry, dark html background, overscroll containment
- Player settings, fullscreen and audio/subtitle menus work on both engines in the APK (WebView-proof tap handling)
- Manga & manhwa relay fix for packaged shells + chapter fallback

## Downloads
- `ARCANE-3.7.0-signed.apk` — signed Android APK (install directly, versionName 3.7.0 / versionCode 13)
- `ARCANE-3.7.0-unsigned.ipa` — unsigned iOS IPA (sideload via AltStore/TrollStore/Xcode)

AniList + MyAnimeList catalogs. No accounts needed.
EOF

python3 - << 'PYEOF'
import json, os, urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'

body = open('/tmp/release-body.md', encoding='utf-8').read()

# reuse the release if it already exists
req = urllib.request.Request(f'{api}/releases/tags/v3.7.0', headers={'Authorization': f'Bearer {token}', 'Accept': 'application/vnd.github+json'})
try:
    release = json.load(urllib.request.urlopen(req))
    print('existing release:', release['html_url'])
except Exception:
    req = urllib.request.Request(f'{api}/releases', data=json.dumps({
        'tag_name': 'v3.7.0',
        'target_commitish': 'main',
        'name': 'ARCANE v3.7.0 — 16 providers vendored, Cloudflare bypass, WebView harvester',
        'body': body,
        'draft': False,
        'prerelease': False,
    }).encode(), headers={'Authorization': f'Bearer {token}', 'Accept': 'application/vnd.github+json', 'Content-Type': 'application/json'})
    release = json.load(urllib.request.urlopen(req))
    print('release id:', release['id'], release['html_url'])

def upload(path, name, ctype):
    size = os.path.getsize(path)
    url = f'https://uploads.github.com/repos/SaugatXthaa/Arcane/releases/{release["id"]}/assets?name={name}'
    for a in release.get('assets', []):
        if a['name'] == name:
            urllib.request.urlopen(urllib.request.Request(f'{api}/releases/assets/{a["id"]}', method='DELETE', headers={'Authorization': f'Bearer {token}'}))
    data = open(path, 'rb').read()
    req = urllib.request.Request(url, data=data, headers={'Authorization': f'Bearer {token}', 'Content-Type': ctype})
    r = json.load(urllib.request.urlopen(req))
    print('uploaded:', r['name'], r['size'], 'bytes ->', r['browser_download_url'])

upload('/home/z/my-project/anime-app/public/artifacts/ARCANE-3.7.0-signed.apk', 'ARCANE-3.7.0-signed.apk', 'application/vnd.android.package-archive')
upload('/home/z/my-project/anime-app/public/artifacts/ARCANE-3.7.0-unsigned.ipa', 'ARCANE-3.7.0-unsigned.ipa', 'application/octet-stream')
PYEOF
