#!/usr/bin/env python3
"""Replace the v3.10.0 release assets with the rebuilt artifacts."""
import json
import os
import urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
api = 'https://api.github.com/repos/SaugatXthaa/Arcane'
rel_id = 472954616

# delete existing assets with the same names
get = urllib.request.Request(f'{api}/releases/{rel_id}/assets', headers={
    'Authorization': f'Bearer {token}', 'Accept': 'application/vnd.github+json'})
assets = json.loads(urllib.request.urlopen(get).read())
for a in assets:
    if a['name'] in ('ARCANE-3.10.0-signed.apk', 'ARCANE-3.10.0-unsigned.ipa'):
        d = urllib.request.Request(f"{api}/releases/assets/{a['id']}", headers={
            'Authorization': f'Bearer {token}', 'Accept': 'application/vnd.github+json'})
        d.get_method = lambda: 'DELETE'
        urllib.request.urlopen(d)
        print('deleted old', a['name'])

def upload(path, name, ctype):
    url = f'https://uploads.github.com/repos/SaugatXthaa/Arcane/releases/{rel_id}/assets?name={name}'
    data = open(path, 'rb').read()
    req = urllib.request.Request(url, data=data, headers={
        'Authorization': f'Bearer {token}',
        'Content-Type': ctype,
        'Content-Length': str(len(data)),
    })
    r = urllib.request.urlopen(req)
    out = json.loads(r.read())
    print('uploaded', name, out['state'], out.get('browser_download_url'))

apk = '/home/z/my-project/anime-app/public/artifacts/ARCANE-3.10.0-signed.apk'
ipa = '/home/z/my-project/anime-app/public/artifacts/ARCANE-3.10.0-unsigned.ipa'
upload(apk, 'ARCANE-3.10.0-signed.apk', 'application/vnd.android.package-archive')
upload(ipa, 'ARCANE-3.10.0-unsigned.ipa', 'application/octet-stream')
print('DONE')
