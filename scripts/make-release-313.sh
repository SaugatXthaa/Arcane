#!/usr/bin/env bash
# Creates the GitHub release v3.13.0 with APK + IPA.
set -euo pipefail

python3 - << 'PYEOF'
import json, os, urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'

body = """# ARCANE v3.13.0

Manga 404 engine fixes, Manga reader settings moved to its own page, fullscreen rotates to landscape, Fit/Zoom/Fill video scaling.

## Manga sources — the "Source failed: manga api 404" / "returned nothing" round
- **Iken engine rebuilt** on the real `api.<host>` endpoints (`/api/query`, `/api/post?postSlug`, `/api/chapters?postId`, `/api/chapter?chapterId`) — the old path returned upstream 404 JSON that was parsed into an empty list.
- **Keyoapp rebuilt**: the v2 htmx theme's `_ajax=search` JSON + `_chapters_html=1` chapter feed, with the v1 `/series/` HTML fallback.
- **FoolSlide**, **MangaPill**, **MangaKatana**, **MangaCatalog**, **ZeistManga (Blogger feed)**, **MangaTown** updated to the current site themes (verified against the live pages).
- **Upstream error bodies now fail loudly** (EngineError) instead of becoming silent empty grids.
- **14 dead sources pruned**; the catalog only lists sources that answer.
- **Client resilience**: transient 404/5xx retried once; a failing source falls back to MangaDex with a clear toast; catalog fetch is origin-aware inside the shells.

## Reader settings
- New **Settings › Manga reader** entry directly below Playback settings — page turn style, reading direction, auto page turn, volume-key paging, tap zones, e-ink.
- Removed from Player settings and from the manga-tab settings page.

## Fullscreen + video scaling
- **Fullscreen rotates to landscape**: Android locks sensor-landscape via the AnimeNative plugin; iOS hands the stream to the system player (the only real landscape takeover in a WKWebView) with presentation-mode sync.
- **Fit / Zoom / Fill** segmented control in the fullscreen controls of both players (persisted).

## 3D page curl
- Native Compose PageCurl on Android with absolute page-relay URLs; the in-page CurlReader (same fold physics) covers iOS and web; resume + neighbor preloading; native availability no longer misfires on the `anime://` shell.

## Artifacts
- ARCANE-3.13.0.apk (versionCode 20, signed, release keystore)
- ARCANE-3.13.0-unsigned.ipa (fresh web build inside the shell)
- OTA manifest updated on the site.
"""

req = urllib.request.Request(f'{api}/releases', data=json.dumps({
    'tag_name': 'v3.13.0',
    'target_commitish': 'main',
    'name': 'ARCANE v3.13.0 — manga 404 engine fixes, Manga reader settings, landscape fullscreen',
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
    req = urllib.request.Request(url, data=data, headers={'Authorization': f'Bearer {token}', 'Content-Type': ctype, 'Content-Length': str(size)})
    with urllib.request.urlopen(req) as resp:
        j = json.load(resp)
        print(f'uploaded {name} ({size//1024}KB) -> {j["state"]}')

upload('public/artifacts/ARCANE-3.13.0.apk', 'ARCANE-3.13.0.apk', 'application/vnd.android.package-archive')
upload('public/artifacts/ARCANE-3.13.0-unsigned.ipa', 'ARCANE-3.13.0-unsigned.ipa', 'application/octet-stream')
PYEOF
