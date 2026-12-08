#!/usr/bin/env bash
# Creates the GitHub release v3.9.1 on SaugatXthaa/Arcane with APK + IPA.
set -euo pipefail

cat > /tmp/release-body-391.md <<'EOF'
# ARCANE v3.9.1

The player round, verified live end-to-end on production: sub/dub switching that actually switches, no more 2x dub audio, content-validated servers, YouTube-parity PiP gestures, You-tab watch history, genre chips fade.

## Audio language switching (the real fix)
- `switchAudio` now clears the server auto-lock and pinned server **synchronously**, before the settings re-render. Previously the selected-server memo recomputed with the stale lock, so a playing stream never changed — the menu showed "Dub" while the audio stayed Japanese. Verified live in **both directions with playback active** and position carried.

## Dub 2x speed fixed
- Rate self-heal guard on both players: any `playbackRate` the user did not choose (a leaked hold-2x after a WebView pointercancel) snaps back to the chosen speed within one `ratechange` tick — audio can never stay sped-up while the speed menu shows Normal.
- Hold-2x never arms on control buttons and resets on cancel/leave/unmount.

## Stream validation (dead lanes sink)
- The resolver probes candidate streams and checks the **body** (`#EXTM3U` for HLS, media content-type for MP4). Cloudflare block pages arrive with HTTP 200 and used to pass the status-only probe, get listed first, and corrupt playback (HTML parsed as "segments").
- The playback proxy refuses non-playlist bodies (fast 502) so hls.js fails over to the next server instantly instead of playing garbage.
- The picker starts playback on proven-alive servers only.

## PiP — same-to-same YouTube/YTKACE
- Landscape 16:9 window enforced (the old build could render portrait).
- Video-attach race fixed via callback ref — the black dead box (audio with no picture) is gone.
- Free drag + corner snap, pinch zoom, tap-to-expand, seekable scrub bar with thumb.
- Gesture priority: **swipe down converts to the portrait docked card** (title + play/expand/close + progress); **swipe up from the dock opens fullscreen**; only horizontal flings dismiss; violent flings dismiss too.
- WebView-safe pointer capture (try/catch) — gestures no longer die when capture throws.
- Works for both the default player and the mpv (desuka) engine.

## Fullscreen + interface
- Swipe down exits fullscreen (YouTube parity), both players.
- Genre chips fully fade away (opacity 0 + non-interactive) when scrolling the feed; back on scroll-up.
- Watch history rebuilt same-to-same as the YouTube You tab: identity card, History row of thumbnails with red progress, Playlists (Liked / Watch later / Downloads), grouped full history with search + pause/clear.
- Player settings menu scrolls — all rows reachable on small screens. Audio labels exactly **Sub / Hardsub / Dub** everywhere.

## Shipment
- Production redeployed (the 502 outage is fixed by this ship).
- Signed APK 3.9.1 (versionCode 16), unsigned IPA 3.9.1, OTA manifest updated — installed shells self-update.

**SHA-256 (APK):** `66778f2cc4197ace20ed4c144c40c89fafe2504f333252106582fd2cc334d34e` (signing cert digest)
EOF

python3 - << 'PYEOF'
import json, os, urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'

body = open('/tmp/release-body-391.md', encoding='utf-8').read()

req = urllib.request.Request(f'{api}/releases', data=json.dumps({
    'tag_name': 'v3.9.1',
    'target_commitish': 'main',
    'name': 'ARCANE v3.9.1 — real sub/dub switching, stream validation, YouTube-parity PiP',
    'body': body,
    'draft': False,
    'prerelease': False,
}).encode(), headers={
    'Authorization': f'Bearer {token}',
    'Accept': 'application/vnd.github+json',
    'Content-Type': 'application/json',
})
try:
    res = urllib.request.urlopen(req)
    rel = json.loads(res.read())
except Exception as e:
    # release may already exist — fetch it
    get = urllib.request.Request(f'{api}/releases/tags/v3.9.1', headers={'Authorization': f'Bearer {token}', 'Accept': 'application/vnd.github+json'})
    rel = json.loads(urllib.request.urlopen(get).read())

print('release:', rel['id'], rel['html_url'])

def upload(path, name, ctype):
    size = os.path.getsize(path)
    up = urllib.request.Request(f"{api}/releases/{rel['id']}/assets?name={name}", data=open(path, 'rb').read(), headers={
        'Authorization': f'Bearer {token}',
        'Content-Type': ctype,
        'Content-Length': str(size),
    })
    r = urllib.request.urlopen(up)
    print('uploaded', name, os.path.getsize(path), 'bytes')

apk = '/home/z/my-project/anime-app/public/artifacts/ARCANE-3.9.1-signed.apk'
ipa = '/home/z/my-project/anime-app/public/artifacts/ARCANE-3.9.1-unsigned.ipa'
upload(apk, 'ARCANE-3.9.1-signed.apk', 'application/vnd.android.package-archive')
upload(ipa, 'ARCANE-3.9.1-unsigned.ipa', 'application/octet-stream')
print('DONE')
PYEOF
