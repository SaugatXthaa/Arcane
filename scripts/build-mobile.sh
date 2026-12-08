#!/usr/bin/env bash
# Builds the CAPACITOR mobile export (out-mobile) for the Android/iOS shells.
#
# Next 16 static export cannot include dynamic API route handlers, and the
# packaged shells never call their own API anyway (lib/streams.ts routes every
# /api/* call to the deployed site origin). So the app/api tree is stashed out
# of the build and restored right after — exactly matching the shipped shells
# (their www/ has no api/ directory).
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

STASH=.api-stash

echo "== 1. stash app/api =="
rm -rf "$STASH"
mv app/api "$STASH"
trap 'mv "$STASH" app/api 2>/dev/null || true' EXIT

echo "== 2. build =="
rm -rf out-mobile
CAPACITOR=1 npx next build

echo "== 3. restore app/api =="
mv "$STASH" app/api
trap - EXIT

echo "== 4. export lands in out/ — rename to out-mobile (webDir) =="
rm -rf out-mobile
mv out out-mobile

# The static export copies public/ 1:1 — including public/artifacts/ (every
# past APK/IPA). Shipping installers INSIDE the app bloats each shell by the
# size of all previous shells (recursive growth) and breaks the 25 MB deploy
# contract. OTA updates always fetch artifacts from the deployed site origin,
# never from www/, so drop the folder from the mobile export.
# NOTE: the /downloads PAGE route (app/downloads/page.tsx) lives at the same
# out/downloads path — the old `rm -rf out-mobile/downloads` here deleted the
# page out of every APK/IPA and made the Downloads tab 404. Artifacts now live
# in public/artifacts/ and only that folder is stripped.
rm -rf out-mobile/artifacts

echo "== done =="
ls out-mobile/index.html
