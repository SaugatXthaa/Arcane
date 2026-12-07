#!/usr/bin/env python3
"""Upload release assets directly to uploads.github.com (no redirect hop)."""
import json
import os
import urllib.request

token = open('/home/z/my-project/.arcane-token').read().strip()
rel_id = 472954616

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
