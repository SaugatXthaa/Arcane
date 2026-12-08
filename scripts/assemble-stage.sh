#!/usr/bin/env bash
# Assembles the ZCode Sites deployment stage for AniMe:
# Next.js standalone build + integrated PhoeniX addon + custom server.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

echo "== 1. standalone build =="
rm -rf .zcode-site/stage
DEPLOY_STANDALONE=1 npx next build >/tmp/next-build.log 2>&1 || { tail -30 /tmp/next-build.log; exit 1; }

echo "== 2. copy standalone + static + public =="
# Next nests the standalone server under the project dir name when the
# workspace root is inferred above the project — prefer the nested layout
# when the root server.js is missing, and strip its stray source-dir copies.
SA=.next/standalone
[ -f "$SA/server.js" ] || SA=.next/standalone/anime-app
if [ ! -f "$SA/server.js" ]; then
  echo "standalone server.js missing in $SA" >&2
  exit 1
fi
mkdir -p .zcode-site/stage
# The nft trace also sweeps source/build dirs (android/, app/, out-mobile/)
# into the standalone copy — those balloon the package past the 200 MB
# contract and are never used at runtime. Drop them after the copy.
rm -rf "$SA/anime-app" "$SA/android" "$SA/out-mobile" "$SA/ios" "$SA/scripts" "$SA/.next/cache"
cp -r "$SA"/. .zcode-site/stage/
rm -rf .zcode-site/stage/android .zcode-site/stage/out-mobile .zcode-site/stage/ios .zcode-site/stage/scripts .zcode-site/stage/.next/cache
mkdir -p .zcode-site/stage/.next
cp -r .next/static .zcode-site/stage/.next/static
cp -r public .zcode-site/stage/public

echo "== 3. keep the generated standalone server as config reference =="
cp "$SA/server.js" .zcode-site/stage/_standalone-server.js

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
# 1GB container budget: MEASURED heapUsed idles at ~46MB (peaks ~150MB in
# waves) — the OLD 384-420MB caps made V8 RESERVE that whole range, and
# reserved pages count in RSS even when unused (next RSS sat at ~1020MB →
# the OOM zone → site-wide 502s). Cap the heap to what is actually used.
export NODE_OPTIONS="${NODE_OPTIONS:---max-old-space-size=320}"
# MEASURED: production RSS crept from ~300MB to ~1000MB within ~10 min while
# heapUsed stayed at ~40MB — untracked native memory. That profile is glibc
# malloc arena bloat (every uv/undici thread gets its own 64MB+ arena and
# never returns it). Cap the arenas and trim aggressively.
export MALLOC_ARENA_MAX="${MALLOC_ARENA_MAX:-2}"
export MALLOC_TRIM_THRESHOLD_="${MALLOC_TRIM_THRESHOLD_:-131072}"
export MALLOC_MMAP_THRESHOLD_="${MALLOC_MMAP_THRESHOLD_:-131072}"
export ADDON_PORT="${ADDON_PORT:-3010}"
# set PHOENIX_DISABLED=1 to boot without the addon child (bisecting OOM)
# The local addon child is the measured production OOM-killer: the resolver
# resolves PhoeniX on the REMOTE Render addon (its own container), playback of
# those streams flows through our /api/proxy — the local child only burned
# 250-350MB running background sweeps and took the whole site down.
export PHOENIX_DISABLED="${PHOENIX_DISABLED:-1}"
# API key sourced from the user's own PhoeniX repo (permanently integrated)
export PHOENIX_TMDB_API_KEY="${PHOENIX_TMDB_API_KEY:-439c478a771f35c05022f9feabcca01c}"
# The resolver's PhoeniX lane runs on the REMOTE Render addon (its own
# container) — this local addon child only PROXIES playback. Its background
# cache-keeper scraper (440MB ceiling!) is wasted memory on the shared 1GB
# box and was pushing the whole server over the cgroup limit.
export CACHE_KEEPER="${CACHE_KEEPER:-off}"
export CACHE_KEEPER_MEMORY_CEILING_MB="${CACHE_KEEPER_MEMORY_CEILING_MB:-320}"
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
