#!/usr/bin/env bash
# Creates the GitHub release v3.10.0 on SaugatXthaa/Arcane with APK + IPA.
set -euo pipefail

cat > /tmp/release-body-3100.md << 'EOF'
# ARCANE v3.10.0 — Native Page-Curl Manga Reader (Tachimanga parity)

## Manga reader — the big one
- Chapters now open in a **full-screen native book reader** with hardware-accelerated 3D page-curl physics — no WebView/canvas library:
  - **iOS:** `UIPageViewController(.pageCurl, .horizontal)` — the exact UIKit engine Tachimanga uses. Single-page portrait keeps `isDoubleSided = false` (authentic translucent bleed-through of the curling page); landscape/tablets/foldables switch to `SpineLocation.mid` + `isDoubleSided = true` with a center spine crease.
  - **Android:** Jetpack Compose `PageCurl` (io.github.oleksandrbalan:pagecurl 1.5.1) + Coil 2.7.0 — 3D curl physics, dynamic drop shadows, finger-tracked drag, black back-page with faint content bleed-through.
- Every page fills the screen on pure `#000000` with `AspectFit` / `ContentScale.Fit` — the black letterbox curls seamlessly with the art.
- **RTL (Japanese manga) default**: curling from the left edge advances; live **RTL / LTR toggle** inside the reader HUD flips direction mid-chapter.
- **Pinch-to-zoom 1.0x–4.0x + double-tap 2.5x**; page-curl drag locks while zoomed in (dragging pans the panels) and re-enables at 1x.
- **Volume buttons turn pages silently** — Volume Down = next, Volume Up = previous, no system volume HUD (MPVolumeView + outputVolume KVO on iOS; consumed key events on Android).
- **Hands-free auto page turn** (3s / 5s / 8s / 12s) with the same curl animation, Tachimanga smart-pause (touch, zoom, HUD open, chapter end) and keep-screen-on.
- **Tap zones**: left 30% / right 30% curl pages, center 40% toggles the dark HUD — ✕ close, chapter title, live `X / Total`, brightness slider (restores system brightness on close), RTL/LTR toggle, auto-turn play/pause + speed selector, page scrubber.
- **Adjacent page preloading** (-1, +1, +2) — zero white flashes mid-curl.
- Multi-source pages: https://, file:// (downloads cache), content://, data:base64 (IndexedDB offline pages) all decode natively; Blobs ride the file-cache bridge so big chapters never hit the Android 1 MB Binder limit.

## Settings
- New **Manga Reader** section in Settings › Playback settings: page turn style (Page curl book / Vertical scroll), reading direction, auto page turn interval, volume buttons turn pages, tap zones.

## Shipment
- Signed APK 3.10.0 (versionCode 17) — full native reader.
- Unsigned IPA 3.10.0 — fresh web export inside the shell; the iOS native reader compiles from the committed `ios/` Xcode project (add MangaReaderPlugin.swift etc. are registered in the pbxproj + Main.storyboard).
- OTA manifest updated — installed shells self-update.

**SHA-256 (APK):** `66778f2cc4197ace20ed4c144c40c89fafe2504f333252106582fd2cc334d34e` (signing cert digest)
EOF

python3 - << 'PYEOF'
import json, os, urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip() if os.path.exists('/home/z/my-project/.arcane-token') else None
if not token:
    raise SystemExit('missing token file')
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'

body = open('/tmp/release-body-3100.md', encoding='utf-8').read()

req = urllib.request.Request(f'{api}/releases', data=json.dumps({
    'tag_name': 'v3.10.0',
    'target_commitish': 'main',
    'name': 'ARCANE v3.10.0 — native page-curl manga reader (Tachimanga parity)',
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
except Exception:
    get = urllib.request.Request(f'{api}/releases/tags/v3.10.0', headers={'Authorization': f'Bearer {token}', 'Accept': 'application/vnd.github+json'})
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

apk = '/home/z/my-project/anime-app/public/artifacts/ARCANE-3.10.0-signed.apk'
ipa = '/home/z/my-project/anime-app/public/artifacts/ARCANE-3.10.0-unsigned.ipa'
upload(apk, 'ARCANE-3.10.0-signed.apk', 'application/vnd.android.package-archive')
upload(ipa, 'ARCANE-3.10.0-unsigned.ipa', 'application/octet-stream')
print('DONE')
PYEOF
