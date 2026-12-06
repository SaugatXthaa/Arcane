#!/usr/bin/env bash
# Rebuilds the unsigned iOS IPA (ARCANE) from the prebuilt WKWebView shell:
#   - keeps the native shell binary, launch images and icons
#   - swaps www/ for the fresh CAPACITOR export (out-mobile)
#   - bumps CFBundleShortVersionString / CFBundleVersion
#   - zips as Payload/ -> ARCANE-<ver>-unsigned.ipa
set -euo pipefail
cd /home/z/my-project/anime-app

VER="3.3.0"
CODE="9"
WORK=/tmp/ipa-build
PREV="public/downloads/ARCANE-3.2.0-unsigned.ipa"
OUT="public/downloads/ARCANE-${VER}-unsigned.ipa"

rm -rf "$WORK"
mkdir -p "$WORK"

echo "== 1. extract the existing shell =="
unzip -q "$PREV" -d "$WORK"
APP="$WORK/Payload/AniMe.app"
[ -d "$APP" ] || { echo "shell missing"; exit 1; }

echo "== 2. swap www/ with the fresh export =="
rm -rf "$APP/www"
cp -r out-mobile "$APP/www"

echo "== 3. bump version in Info.plist =="
python3 - "$APP/Info.plist" "$VER" "$CODE" <<'PYEOF'
import plistlib, sys
p, ver, code = sys.argv[1], sys.argv[2], sys.argv[3]
with open(p, 'rb') as f:
    d = plistlib.load(f)
d['CFBundleShortVersionString'] = ver
d['CFBundleVersion'] = code
d['CFBundleDisplayName'] = 'ARCANE'
d['CFBundleName'] = 'ARCANE'
with open(p, 'wb') as f:
    plistlib.dump(d, f, fmt=plistlib.FMT_BINARY, sort_keys=True)
print('Info.plist ->', ver, '(', code, ')')
PYEOF

echo "== 4. zip -> unsigned IPA =="
rm -f "$OUT"
cd "$WORK"
zip -q -r /tmp/arcane-ipa.zip Payload
cd /home/z/my-project/anime-app
cp /tmp/arcane-ipa.zip "$OUT"
unzip -l "$OUT" | head -8
echo "== IPA READY: $OUT =="
