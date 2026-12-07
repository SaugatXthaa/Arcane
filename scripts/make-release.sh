#!/usr/bin/env bash
# Creates the GitHub release v3.9.0 on SaugatXthaa/Arcane with APK + IPA.
set -euo pipefail

cat > /tmp/release-body.md <<'EOF'
# ARCANE v3.9.0

Production routing fix (empty tabs + 404 downloads), black-first theme, resilient downloads, stable 1GB runtime.

## The real fixes behind "nothing works"
- **Production router**: /api/anilist, /api/download-job, /api/download-file and /api/mangadex-img were captured by the addon's blanket /api/ prefix and answered "Cannot POST" — every catalog tab showed skeletons/white and downloads 404'd. All app API routes are Next-owned now.
- **White screens in all tabs**: theme default is black-first dark everywhere (the head script and the settings store agreed for the first time); a one-time migration flips legacy "system" stores back to black. Light is still available in Settings.
- **Catalog cache**: the IndexedDB cache never stored keys (DataError swallowed) — every page re-fetched AniList, hence "content loads slow". Keys are stored now.
- **Watch crash**: "This anime could not be loaded — reading 'characters'" was a relay error resolving as data. Clean failure + direct AniList fallback instead.

## Streaming
- **Every stream is proxy-wrapped at resolve time** — provider CDNs send no CORS headers, so raw lanes listed fine but silently never played in the WebView.
- **TLS-fingerprint cascade** for WAF-guarded CDNs (measured: media.settlar.io 403s Node's undici, serves curl): download engine + playback proxy fall through a binary-safe curl --http2 transport with the stream's own headers.
- AniPm fixed (its lanes carry Sub + Hardsub + Dub), gotaku.to vendored (k-ladder + AES-GCM seal + embed session chain) serving decrypted sub/hardsub/dub from our own origin.

## Downloads
- Proxy-wrapped URLs unwrap to the upstream before the job starts (no double-hop through the server)
- 7-lane segment fetch sized to finish within the CDN token TTL
- Stall watchdog: a dead/rate-limited upstream errors CLEANLY ("Upstream stopped serving segments — tap retry") instead of hanging forever
- The app auto-retries ONCE with a freshly resolved link after a throttle-window backoff
- Multi-download (parallel jobs) + true background downloads (Android DownloadManager, app can be closed)

## Stability (the 1GB container)
- Measured OOM chain fixed: tiered lane pool (12 productive core lanes; deep lanes join on refetch or thin core), glibc arena caps (RSS crept to ~1000MB via arena bloat — now flat at ~140-180MB), heap caps sized to real usage, addon cache-keeper off
- Production survives 20+ consecutive resolution waves (previously died within 2 waves)

## PiP + playback (YTKACE parity)
- Free drag, pinch zoom, corner snap, fling-to-dismiss, seekable bar, tap-to-expand
- Settings menu (speed/quality/queue/loop) verified interactive; audio switching EN <-> JP both directions; audio labels are Sub / Hardsub / Dub

EOF

python3 - << 'PYEOF'
import json, os, urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'

body = open('/tmp/release-body.md', encoding='utf-8').read()

req = urllib.request.Request(f'{api}/releases', data=json.dumps({
    'tag_name': 'v3.9.0',
    'target_commitish': 'main',
    'name': 'ARCANE v3.9.0 — downloads engine, gotaku lane, Sub/Hardsub/Dub, YTKACE PiP',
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

upload('/home/z/my-project/anime-app/public/artifacts/ARCANE-3.9.0-signed.apk', 'ARCANE-3.9.0-signed.apk', 'application/vnd.android.package-archive')
upload('/home/z/my-project/anime-app/public/artifacts/ARCANE-3.9.0-unsigned.ipa', 'ARCANE-3.9.0-unsigned.ipa', 'application/octet-stream')
PYEOF
