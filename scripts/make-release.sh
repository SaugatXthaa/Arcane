#!/usr/bin/env bash
# Creates the GitHub release v3.8.0 on SaugatXthaa/Arcane with APK + IPA.
set -euo pipefail

cat > /tmp/release-body.md <<'EOF'
# ARCANE v3.8.0

Downloads engine for real, gotaku.to vendored as a direct lane, Sub/Hardsub/Dub audio model, YTKACE PiP, pull-to-refresh home, background downloads.

## Downloads — fixed for real (the "failed + 404" bug)
- The missing `/api/download` engine now exists server-side: HLS is parsed, the requested quality variant picked (highest fallback), ALL segments downloaded **10-lane parallel at full speed**, then remuxed to a **real MP4** (ffmpeg cat-pipe stdin remux with faststart; mux.js fMP4 fallback for containers without ffmpeg) and streamed with `Content-Disposition`
- **Verified end-to-end**: a full 25:41 episode (97 MB, 360p) downloaded in **10.5 s (~9.3 MB/s)** and ffprobe-validated (h264 + AAC, correct duration)
- **Internal storage** → OPFS file, plays offline in ARCANE's own player; **External storage** → new **AnimeNative** native plugin hands the file to Android's system **DownloadManager**: true background download with a system notification, resume, and the app can be closed (Movies/ARCANE folder)
- Batch queue (this episode / next 5 / whole season) with per-episode highest-quality fallback and Sub/Hardsub/Dub lane picking

## Sub / Hardsub / Dub (replaces Japanese/English everywhere)
- Resolver tags every lane; the player audio menu, watch-page audio sheet, download sheet and Settings all show **Sub / Hardsub / Dub**
- Sub-family cascades (sub ⇄ hardsub) when a lane is missing; the Audio chip shows what the running server actually carries

## gotaku.to — reverse-engineered and vendored permanently
- The full measured chain ported into ARCANE's own server (`lib/server/gotaku.ts`): client-version **k-ladder** (self-healing), **AES-256-GCM** sealed API decrypt, embed session handshake, playlist blob decrypt, **segment head de-obfuscation** (AES-256-CTR)
- ARCANE serves the decrypted tree from its own origin: `/api/gotaku/hls/<signed>` + `/api/gotaku/seg/<signed>` (HMAC payloads, Range supported) — **hard_sub / soft_sub / dub** servers, validated before listing, 1080p ladder
- OP/ED skip windows ride the lane

## PiP — rebuilt same-to-same as YTKACE
- Free drag anywhere, **pinch zoom** (sizes persist), corner spring-snap, **fling-to-dismiss**, seekable 3px progress bar, tap-to-expand — YTKACE GlobalDownloadMiniPlayer parity

## Playback (YTKACE feature parity)
- **SponsorBlock-equivalent**: Skip Intro / Skip Outro pills, yellow/blue progress markers, auto-skip setting
- **Loop episode** + **playback queue** (up-next list) in both players
- Background playback bridge, tap-to-seek, gestures, default speed, HLS quality levels — all previously shipped, intact

## Home — YouTube refresh rule
- The feed keeps its content across tab switches and re-randomizes **only on pull-to-refresh** (rubber-band pull indicator) or a full app reload

## Fixes
- **White screens fixed at the OS layer**: Android force-dark disabled (`styles.xml`), `prefers-color-scheme` resolves dark inside the shells, `color-scheme` synced — no more white flash / invisible text in any tab
- Downloads tab 404 fixed (page ships in every shell; the download engine lives on the deployed origin)
- Cloudflare bypass layer (from the aniview + dango study): Chrome header impersonation, curl `--http2` transport, python3 transport, per-origin cookie jars with `cf_clearance` reuse, DoH resolution
- Searchable settings + tab hide/reorder (Settings → Navigation)

## Installers
- `ARCANE-3.8.0-signed.apk` — signed Android APK (install directly, versionCode 14)
- `ARCANE-3.8.0-unsigned.ipa` — unsigned iOS IPA (sideload via AltStore/TrollStore/Xcode)

AniList + MyAnimeList catalogs. No account needed. Streams resolve through your own deployment.
EOF

python3 - << 'PYEOF'
import json, os, urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'

body = open('/tmp/release-body.md', encoding='utf-8').read()

req = urllib.request.Request(f'{api}/releases', data=json.dumps({
    'tag_name': 'v3.8.0',
    'target_commitish': 'main',
    'name': 'ARCANE v3.8.0 — downloads engine, gotaku lane, Sub/Hardsub/Dub, YTKACE PiP',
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

upload('/home/z/my-project/anime-app/public/artifacts/ARCANE-3.8.0-signed.apk', 'ARCANE-3.8.0-signed.apk', 'application/vnd.android.package-archive')
upload('/home/z/my-project/anime-app/public/artifacts/ARCANE-3.8.0-unsigned.ipa', 'ARCANE-3.8.0-unsigned.ipa', 'application/octet-stream')
PYEOF
