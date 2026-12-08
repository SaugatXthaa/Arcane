/**
 * AniMe production server = Next.js site + integrated PhoeniX addon.
 *
 * One public listener (PORT, 0.0.0.0):
 *   - PhoeniX addon paths (stream/proxy/subtitles/manifest/…) are reverse
 *     proxied to the addon child process on 127.0.0.1:ADDON_PORT — always
 *     warm, no hibernation, streams resolve instantly and play through the
 *     app's own player.
 *   - Everything else is served by the Next.js standalone build.
 *
 * The addon runs as a child process with auto-restart; until it reports
 * /health ok, proxy requests get a quick 503 (the client polls in rounds).
 */
const path = require("path");
const fs = require("fs");
const http = require("http");
const { spawn } = require("child_process");

const dir = __dirname;
process.chdir(dir);
process.env.NODE_ENV = "production";

/* ---- crash forensics: persist memory/CPU/lane samples to disk ---- */
try {
  const f = require("./lib/server/forensics.js");
  if (f && f.startForensics) f.startForensics();
} catch (e) {
  console.error("[forensics] not available:", e && e.message);
}

/* ---- crash guard: background lane work must NEVER take the site down ---- */
process.on("unhandledRejection", (reason) => {
  console.error("[guard] unhandledRejection:", (reason && (reason.stack || reason.message)) || reason);
});
process.on("uncaughtException", (err) => {
  console.error("[guard] uncaughtException:", (err && (err.stack || err.message)) || err);
});
process.on("uncaughtExceptionMonitor", (err) => {
  console.error("[guard] uncaughtExceptionMonitor:", (err && (err.message)) || err);
});

/* ---- Next standalone build config (carried from the generated server) ---- */
let nextConfig = null;
try {
  const src = fs.readFileSync(path.join(dir, "_standalone-server.js"), "utf8");
  const m = src.match(/const nextConfig = (\{.*\})\s*\n/);
  if (m) nextConfig = JSON.parse(m[1]);
} catch {
  /* fall back to next()'s own resolution */
}
if (nextConfig) {
  process.env.__NEXT_PRIVATE_STANDALONE_CONFIG = JSON.stringify(nextConfig);
}

const PORT = parseInt(process.env.PORT, 10) || 3000;
const HOSTNAME = process.env.HOSTNAME || "0.0.0.0";

/* ---- Integrated PhoeniX addon (user's own repo, baked in) ---- */
const ADDON_PORT = parseInt(process.env.ADDON_PORT, 10) || 3010;

const ADDON_PREFIXES = [
  "/api/",
  "/chip/",
  "/configure",
  "/dashbridge/",
  "/debug/",
  "/dl/",
  "/extract",
  "/gotaku/",
  "/health",
  "/manifest.json",
  "/proxy",
  "/public/",
  "/range-proxy",
  "/sources.json",
  "/status",
  "/stream/",
  "/subtitle-file/",
  "/subtitles/",
  "/subfix",
  "/upload",
];
/** Next-owned relays that must NOT reach the addon.
 *
 *  EVERY route under app/api/ must be listed here: the blanket "/api/"
 *  addon prefix otherwise captures them and the addon's Express answers
 *  "Cannot POST /api/anilist" — which is what emptied every catalog tab
 *  (home/explore/schedule/manga images) and 404'd the download-job /
 *  download-file endpoints ("failed + 404" downloads).
 */
const NEXT_OWNED = [
  "/api/anilist",
  "/api/dns-test",
  "/api/download-file",
  "/api/download-job",
  "/api/gotaku",
  "/api/mal",
  "/api/manga",
  "/api/manga-img",
  "/api/mangadex",
  "/api/mangadex-img",
  "/api/proxy",
  "/api/streams",
  "/api/subs",
];

function isAddonPath(p) {
  if (NEXT_OWNED.some((o) => p === o || p.startsWith(o))) return false;
  return ADDON_PREFIXES.some((pre) => p === pre || p.startsWith(pre));
}

let addonReady = false;

function addonEnv() {
  return {
    ...process.env,
    PORT: String(ADDON_PORT),
    HOST: "127.0.0.1",
    NODE_ENV: "production",
    NODE_OPTIONS: "--max-old-space-size=224",
    // API key from the user's own repo (embedded in its provider sources),
    // integrated permanently into our deployment.
    TMDB_API_KEY: process.env.PHOENIX_TMDB_API_KEY || "439c478a771f35c05022f9feabcca01c",
    // Pin the addon's self-URLs (range-proxy cards, manifest, …) to the
    // public origin so every resolved stream plays through this site.
    RENDER_EXTERNAL_URL: process.env.PHOENIX_RENDER_EXTERNAL_URL || "",
    // generous limits — all visitors share the loopback socket address
    STREAM_RATE_LIMIT_PER_CLIENT: "1200",
    STREAM_RATE_LIMIT_GLOBAL: "3000",
    ARES_RATE_LIMIT_PER_CLIENT: "300",
  };
}

function startAddon() {
  if (process.env.PHOENIX_DISABLED === "1") return;
  const child = spawn("node", ["addon/src/index.js"], { cwd: dir, env: addonEnv(), stdio: "inherit" });
  child.on("exit", (code) => {
    addonReady = false;
    console.error(`[anime] addon exited (${code}) — restarting in 3s`);
    setTimeout(startAddon, 3000);
  });
}
startAddon();

/* readiness probe */
function probeAddon() {
  const r = http.get({ host: "127.0.0.1", port: ADDON_PORT, path: "/health", timeout: 1500 }, (res) => {
    addonReady = res.statusCode === 200;
    res.resume();
  });
  r.on("error", () => {
    addonReady = false;
  });
  r.on("timeout", () => {
    r.destroy();
    addonReady = false;
  });
}
probeAddon();
setInterval(probeAddon, 1500);

function proxyAddon(req, res) {
  if (!addonReady) {
    res.writeHead(503, { "content-type": "application/json", "cache-control": "no-store" });
    res.end(JSON.stringify({ error: "addon warming up" }));
    return;
  }
  const headers = { ...req.headers };
  headers["x-forwarded-proto"] = "https";
  if (req.socket.remoteAddress) headers["x-forwarded-for"] = req.socket.remoteAddress;
  const upstream = http.request(
    { host: "127.0.0.1", port: ADDON_PORT, path: req.url, method: req.method, headers },
    (ur) => {
      res.writeHead(ur.statusCode || 502, ur.headers);
      ur.pipe(res);
    }
  );
  upstream.on("error", () => {
    if (!res.headersSent) {
      res.writeHead(502, { "content-type": "application/json" });
      res.end(JSON.stringify({ error: "addon unreachable" }));
    } else {
      res.end();
    }
  });
  req.pipe(upstream);
}

/* ---- Next ---- */
const nextFactory = require("next");
const app = nextFactory({ dev: false, dir, conf: nextConfig || undefined });
const nextHandler = app.getRequestHandler();

/**
 * HTML pages must NEVER be cached by the CDN: prerendered routes ship
 * `Cache-Control: s-maxage=31536000`, which makes the edge serve a YEAR-old
 * page after every deploy (users kept seeing the old UI). Rewriting HTML
 * responses to no-store makes every deploy reach users immediately while
 * hashed static assets keep their immutable caching.
 */
function nextHandlerFreshHtml(req, res) {
  const origSetHeader = res.setHeader.bind(res);
  res.setHeader = (name, value) => {
    if (/^content-type$/i.test(name) && String(value).includes("text/html")) res.__isHtml = true;
    return origSetHeader(name, value);
  };
  const origWriteHead = res.writeHead.bind(res);
  res.writeHead = (code, headers, ...rest) => {
    let fromArg = false;
    if (headers && typeof headers === "object" && !Array.isArray(headers)) {
      for (const [k, v] of Object.entries(headers)) {
        if (/^content-type$/i.test(k) && String(v).includes("text/html")) fromArg = true;
      }
    }
    if (res.__isHtml || fromArg) {
      if (headers && typeof headers === "object" && !Array.isArray(headers)) {
        const h = { ...headers };
        for (const k of Object.keys(h)) if (/^cache-control$/i.test(k)) delete h[k];
        h["Cache-Control"] = "no-store, must-revalidate";
        return origWriteHead(code, h, ...rest);
      }
      origSetHeader("Cache-Control", "no-store, must-revalidate");
    }
    return origWriteHead(code, headers, ...rest);
  };
  return nextHandler(req, res);
}

app
  .prepare()
  .then(() => {
    const server = http.createServer((req, res) => {
      const u = (req.url || "/").split("?")[0];
      if (isAddonPath(u)) return proxyAddon(req, res);
      nextHandlerFreshHtml(req, res);
    });
    server.on("error", (err) => {
      console.error(`[anime] server error: ${err && err.message}`);
      process.exit(1);
    });
    server.keepAliveTimeout = 120000;
    server.headersTimeout = 125000;
    server.listen(PORT, HOSTNAME, () => {
      console.log(`[anime] ready on http://${HOSTNAME}:${PORT} (addon :${ADDON_PORT} ${addonReady ? "ready" : "warming"})`);
    });
  })
  .catch((err) => {
    console.error(err);
    process.exit(1);
  });
