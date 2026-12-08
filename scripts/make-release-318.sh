#!/usr/bin/env bash
# Creates the GitHub release v3.18.0 on SaugatXthaa/Arcane with the signed APK.
# The native IPA is compiled by the GitHub Actions macOS runner and attached
# automatically when the build-ios workflow finishes.
set -euo pipefail

cat > /tmp/release-body-318.md <<'EOF'
# ARCANE v3.18.0

YouTube description sheet (same-to-same from the ytkace reference recording), airing-schedule timezone fix, download-engine lane fix.

## Description sheet — YouTube same-to-same
- The watch page shows the single-line info strip exactly like the reference: `@handle likes views date #tags ... more` with the bold handle and the bold "more".
- The bold "more" (and the title) opens the description bottom sheet: full title + X close, channel row with round avatar, member count and the white Add-to-list pill (Subscribe), Likes / Views / Aired stat columns with hairline dividers.
- The description card is clamped with a fade and the outlined **See more** pill; pressing it animates the card open (measured max-height) revealing the full text, the metadata grid (Format, Status, Season, Episodes with live countdown, Duration, Source, Studios, Genres, Start date, Score, Popularity, Favourites, Synonyms, Hashtag) and Watch-on links; **Show less** collapses back exactly like YouTube.
- Action row is YouTube's icon row: avatar, white Add-to-list pill, like, dislike, share, download, comments — with the Audio / Server chips kept right below.

## Airing schedule — real dates and real times
- Days are grouped by the **device's local calendar, never UTC**: Wednesday 9 starts from its real 2 AM / 3 AM entries; Tuesday 8 reads all-aired; Dec 8's late-evening shows stay on Dec 8.
- Times render in the device timezone; the "upcoming" label flips to "aired" the moment each airing instant passes (30-second ticker, decided by the absolute airing time — never a cached countdown).
- A free-scrolling 15-date strip (7 back / 7 ahead, no arrows) selects exact dates; past days show everything aired, future days show everything upcoming.
- Busy days paginate past AniList's 50-entry page cap, so no day is silently truncated.

## Download engine — the "queued then error then gone" root cause
- "Both" audio used to queue the dub and sub lanes onto ONE task key: the second startDownload reset the first task mid-flight and both records fought over one key. Every lane now owns its task key, record, blob and OPFS file.
- Canceling a queued task is honored instantly (it no longer downloads after you cancel).
- Transient status-poll failures no longer kill healthy jobs (10-failure tolerance, network-loss message).
- Canceled tasks clean up instead of lingering as error cards; the watch-page Downloaded chip now also reflects dub-only downloads.

## Platform
- Signed APK 3.18.0 (versionCode 27).
- IPA 3.18.0 is compiled by CI from the REAL native shell (SFSpeechRecognizer voice search, native 3D manga page curl, ScreenMode) and attached below by the build-ios workflow.
- OTA manifest updated; voice search (native RecognizerIntent / SFSpeechRecognizer with Web Speech API fallback), All/Anime/Manga/Manhwa search scopes and the multi-language subtitle provider carry over from 3.17.0.

**Install:** APK installs directly; the IPA is unsigned — install with TrollStore, AltStore, SideStore or Sideloadly.
EOF

python3 - << 'PYEOF'
import json, os, urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'

body = open('/tmp/release-body-318.md', encoding='utf-8').read()

def mkreq(url, data=None, headers=None, method=None):
    h = {'Authorization': f'Bearer {token}', 'Accept': 'application/vnd.github+json'}
    if headers: h.update(headers)
    return urllib.request.Request(url, data=data, headers=h, method=method)

# create (or reuse) release v3.18.0
rel = None
try:
    r = urllib.request.urlopen(mkreq(f'{api}/releases/tags/v3.18.0'))
    rel = json.load(r)
    print('release exists:', rel['id'])
except Exception:
    req = mkreq(f'{api}/releases', data=json.dumps({
        'tag_name': 'v3.18.0',
        'target_commitish': 'main',
        'name': 'ARCANE v3.18.0 — YouTube description sheet, schedule timezone fix, download lanes',
        'body': body,
        'draft': False,
        'prerelease': False,
    }).encode(), headers={'Content-Type': 'application/json'})
    r = urllib.request.urlopen(req)
    rel = json.load(r)
    print('release created:', rel['id'], rel['html_url'])

def upload(path, name, ctype):
    for a in rel.get('assets', []):
        if a['name'] == name:
            print('asset already present:', name)
            return
    size = os.path.getsize(path)
    url = f'https://uploads.github.com/repos/SaugatXthaa/Arcane/releases/{rel["id"]}/assets?name={name}'
    data = open(path, 'rb').read()
    req = urllib.request.Request(url, data=data, headers={
        'Authorization': f'Bearer {token}',
        'Content-Type': ctype,
        'Content-Length': str(size),
    })
    r = urllib.request.urlopen(req)
    asset = json.load(r)
    print('asset:', asset['name'], asset['size'], asset['browser_download_url'])

upload('/home/z/my-project/anime-app/public/artifacts/ARCANE-3.18.0.apk', 'ARCANE-3.18.0.apk', 'application/vnd.android.package-archive')
PYEOF
echo "== release ready =="
