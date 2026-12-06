#!/usr/bin/env bash
# Restages ONLY the Next.js standalone output into the existing deployment
# stage while PRESERVING the deployment's custom server (Next + integrated
# PhoeniX addon proxy), the addon runtime and public assets.
#
# Never `cp -r .next/standalone/. stage/` directly: it would overwrite
# stage/server.js (the custom server) with Next's plain server and kill the
# /stream, /sources.json, /health and /proxy addon routes.
set -euo pipefail
cd /home/z/my-project/anime-app

if [ ! -d .zcode-site/stage/addon ] || [ ! -d .zcode-site/stage/public ]; then
  echo "stage incomplete — run scripts/assemble-stage.sh instead" >&2
  exit 1
fi

echo "== 1. copy standalone output (except its plain server.js) =="
rsync -a --exclude='server.js' .next/standalone/ .zcode-site/stage/

echo "== 2. fresh client chunks =="
rsync -a --delete .next/static/ .zcode-site/stage/.next/static/

echo "== 3. public assets (downloads, manifest) =="
rsync -a --delete public/ .zcode-site/stage/public/

echo "== 4. keep the custom server (Next + addon proxy) =="
cp scripts/server-with-addon.cjs .zcode-site/stage/server.js
cp .next/standalone/server.js .zcode-site/stage/_standalone-server.js

echo "== stage ready =="
head -3 .zcode-site/stage/server.js | grep -q "PhoeniX addon" && echo "custom server: OK"
du -sh .zcode-site/stage
