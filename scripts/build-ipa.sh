#!/usr/bin/env bash
# Rebuilds the unsigned iOS IPA (ARCANE) from the prebuilt WKWebView shell:
#   - keeps the native shell binary, launch images and icons
#   - swaps www/ for the fresh CAPACITOR export (out-mobile)
#   - bumps CFBundleShortVersionString / CFBundleVersion
#   - zips as Payload/ -> ARCANE-<ver>-unsigned.ipa
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR/.."

VER="3.16.1"
CODE="25"
WORK=/tmp/ipa-build
PREV="/tmp/artifacts/ipa-3160.zip"
OUT="public/artifacts/ARCANE-${VER}-unsigned.ipa"

rm -rf "$WORK"
mkdir -p "$WORK"

echo "== 1. extract the existing shell =="
unzip -q "$PREV" -d "$WORK"
APP="$WORK/Payload/AniMe.app"
[ -d "$APP" ] || { echo "shell missing"; exit 1; }

echo "== 2. swap www/ with the fresh export =="
rm -rf "$APP/www"
cp -r out-mobile "$APP/www"
# defensive: never ship installers inside the shell (recursive bloat)
rm -rf "$APP/www/artifacts"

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
# zip APPENDS to an existing archive without deleting removed paths — purge
# any stale archive first or deleted www/downloads entries survive forever
rm -f /tmp/arcane-ipa.zip
cd "$WORK"
zip -q -r /tmp/arcane-ipa.zip Payload
cd "$SCRIPT_DIR/.."
cp /tmp/arcane-ipa.zip "$OUT"
unzip -l "$OUT" | head -8
echo "== IPA READY: $OUT =="
