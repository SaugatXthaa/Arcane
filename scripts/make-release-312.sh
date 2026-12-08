#!/usr/bin/env bash
# Creates the GitHub release v3.12.0 on SaugatXthaa/Arcane with APK + IPA.
set -euo pipefail

cat > /tmp/release-body-312.md <<'EOF'
# ARCANE v3.12.0 — profile cleanup, white-box fix, manga multi-source engine, 3D page-curl reader, offline manga downloads

## Profile (You tab)
- **Playlists section removed** from the profile tab (and from the full-history page)
- **Settings search moved above the watch-history shelf**

## White boxes fixed (the real bug)
- Logo play glyph, "Find something to watch" pill, notification badge and My-List score pills rendered as **solid white boxes** in dark mode (white text on white brand). All converted to the proper `bg-brand`/`text-bg` pairing; the logo glyph now uses `var(--brand-text)`.

## Downloads
- The **storage/usage card is removed from the Downloads page completely**

## Manga — rebuilt on the Yomou/keiyoushi catalog
- **346 built-in sources** across 20 languages, served by template-family drivers: MangaThemesia (114 sites), Madara (91), ZeistManga, MangaHub, GigaViewer (GraphQL), Keyoapp (`__NEXT_DATA__`), Manganato family, WeebCentral, FoolSlide, Iken + the MangaDex flagship — all behind `/api/manga` with the Cloudflare-aware transport (per-origin cookie jars, curl TLS fallback, DoH)
- **Extensions manager** in the new Manga settings (gear on the manga tab): searchable catalog, language filters, pinned sources, enable/disable, live per-source health dots
- **Five-tab experience**: Explore · History (Continue Reading) · Favorites (library + downloaded chapters) · Suggestions · Updates with new-chapter badges
- **Search everything at once**: one query fans out across every enabled source; missing titles fall back to the **Alternatives** pass
- **3D page-curl reader is the default**: finger-following fold geometry, release physics, mirrored back face, fold shadows, idle corner hint, RTL/LTR, tap zones, volume-key paging, auto-turn, two-page spread, e-ink mode — verified live on APK/iOS/web (iOS previously silently fell back to vertical scroll)
- **Classic reader** (secondary): paged LTR/RTL, vertical scroll, webtoon strip with zoom / crop / gap / fit
- **Offline downloads**: multi-select chapters, parallel workers (1–6), resumable queue that survives app restarts, offline badges, zero-network reading — verified end-to-end (chapters stored, opened offline)
- **Reading statistics** (chapters read + time spent) and **Incognito mode**
- `/api/manga` + `/api/manga-img` added to the production server allowlist; every foreign cover/page loads through our own relay

## Built-in Cloudflare handling
- Challenge detection (`cf-mitigated`, body signatures), per-origin cookie jars, curl `--http2` TLS fallback, DoH resolution — shared by manga sources **and** the anime streaming lanes; a challenged source offers a one-tap in-app solve (Yomou parity)

## Artifacts
- `ARCANE-3.12.0.apk` (versionCode 19) — the real Android app
- `ARCANE-3.12.0-unsigned.ipa` — the matching iOS shell (same 3.12.0 export)
EOF

python3 - << 'PYEOF'
import json, os, urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'

body = open('/tmp/release-body-312.md', encoding='utf-8').read()

req = urllib.request.Request(f'{api}/releases', data=json.dumps({
    'tag_name': 'v3.12.0',
    'target_commitish': 'main',
    'name': 'ARCANE v3.12.0 — manga multi-source engine, 3D page-curl reader, offline manga downloads',
    'body': body,
    'draft': False,
    'prerelease': False,
}).encode(), headers={
    'Authorization': f'Bearer {token}',
    'Accept': 'application/vnd.github+json',
    'Content-Type': 'application/json',
    'User-Agent': 'arcane-release',
})

try:
    with urllib.request.urlopen(req) as r:
        data = json.loads(r.read())
        print('release created:', data['html_url'], '| upload_url ok')
        upload = data['upload_url'].split('{')[0]
except urllib.error.HTTPError as e:
    err = e.read().decode()
    if e.code == 422 and 'already_exists' in err:
        print('release exists — fetching it')
        r2 = urllib.request.Request(f'{api}/releases/tags/v3.12.0', headers={'Authorization': f'Bearer {token}', 'User-Agent': 'arcane-release'})
        with urllib.request.urlopen(r2) as r:
            data = json.loads(r.read())
        upload = data['upload_url'].split('{')[0]
    else:
        print('ERROR', e.code, err[:400])
        raise SystemExit(1)

def upload_asset(url, path, name, ctype):
    data = open(path, 'rb').read()
    r = urllib.request.Request(f'{url}?name={name}', data=data, headers={
        'Authorization': f'Bearer {token}',
        'Content-Type': ctype,
        'Content-Length': str(len(data)),
        'User-Agent': 'arcane-release',
    })
    with urllib.request.urlopen(r) as resp:
        d = json.loads(resp.read())
        print('uploaded:', d['name'], d['size'], 'bytes ->', d['state'])

upload_asset(upload, 'public/artifacts/ARCANE-3.12.0.apk', 'ARCANE-3.12.0.apk', 'application/vnd.android.package-archive')
upload_asset(upload, 'public/artifacts/ARCANE-3.12.0-unsigned.ipa', 'ARCANE-3.12.0-unsigned.ipa', 'application/octet-stream')
print('RELEASE COMPLETE')
PYEOF
