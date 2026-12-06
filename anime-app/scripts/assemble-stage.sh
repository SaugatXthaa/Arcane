#!/usr/bin/env bash
# Assembles the ZCode Sites deployment stage for AniMe:
# Next.js standalone build + integrated PhoeniX addon + custom server.
set -euo pipefail
cd /home/z/my-project/anime-app

echo "== 1. standalone build =="
rm -rf .zcode-site/stage
DEPLOY_STANDALONE=1 npx next build >/tmp/next-build.log 2>&1 || { tail -30 /tmp/next-build.log; exit 1; }

echo "== 2. copy standalone + static + public =="
mkdir -p .zcode-site/stage
cp -r .next/standalone/. .zcode-site/stage/
mkdir -p .zcode-site/stage/.next
cp -r .next/static .zcode-site/stage/.next/static
cp -r public .zcode-site/stage/public

echo "== 3. keep the generated standalone server as config reference =="
cp .next/standalone/server.js .zcode-site/stage/_standalone-server.js

echo "== 4. integrated PhoeniX addon (runtime + deps) =="
rm -rf .zcode-site/stage/addon
mkdir -p .zcode-site/stage/addon
cp -r addon/src addon/public addon/node_modules addon/package.json addon/package-lock.json .zcode-site/stage/addon/
# NOTE: .env.defaults (comments only) is excluded — the package contract
# forbids .env files; the addon's defaults live in server.js env instead.

echo "== 5. custom server (Next + addon proxy) + start.sh =="
cp scripts/server-with-addon.cjs .zcode-site/stage/server.js
# the custom server requires ./lib/server/forensics.js at runtime (crash
# forensics) — the standalone trace doesn't carry loose lib files, so compile
# it in and ship it alongside the server
mkdir -p .zcode-site/stage/lib/server
npx tsc lib/server/forensics.ts --outDir .zcode-site/stage/lib/server --target es2020 --module commonjs --esModuleInterop --skipLibCheck >/dev/null 2>&1 || \
  cp lib/server/forensics.js .zcode-site/stage/lib/server/forensics.js 2>/dev/null || true
ls .zcode-site/stage/lib/server/ | head -3
cat > .zcode-site/stage/start.sh <<'EOF'
#!/usr/bin/env bash
# ZCode Sites start.sh for AniMe: Next.js + integrated PhoeniX addon.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
export NODE_ENV=production
export PORT="${PORT:-3000}"
export HOST=0.0.0.0 HOSTNAME=0.0.0.0
export NODE_OPTIONS="${NODE_OPTIONS:---max-old-space-size=420}"
export ADDON_PORT="${ADDON_PORT:-3010}"
# set PHOENIX_DISABLED=1 to boot without the addon child (bisecting OOM)
export PHOENIX_DISABLED="${PHOENIX_DISABLED:-0}"
# API key sourced from the user's own PhoeniX repo (permanently integrated)
export PHOENIX_TMDB_API_KEY="${PHOENIX_TMDB_API_KEY:-439c478a771f35c05022f9feabcca01c}"
# every server-side stream call (all users + the cache warmer) shares one
# egress IP at the edge, so the per-client bucket is the real ceiling
export STREAM_RATE_LIMIT_PER_CLIENT="${STREAM_RATE_LIMIT_PER_CLIENT:-900}"
export STREAM_RATE_LIMIT_GLOBAL="${STREAM_RATE_LIMIT_GLOBAL:-3000}"
export PHOENIX_RENDER_EXTERNAL_URL="${PHOENIX_RENDER_EXTERNAL_URL:-https://anime-app-l6v5.zai-ai.site}"
export DATA_DIR="${DATA_DIR:-$PWD/data}"
mkdir -p "$DATA_DIR"
exec node server.js
EOF
chmod +x .zcode-site/stage/start.sh

echo "== stage ready =="
du -sh .zcode-site/stage
