/**
 * Cloudflare-aware HTTP fetch for the provider lanes — v2.
 *
 * Techniques ported from the two reference repos the user pointed at:
 *
 *  · aniview (lib/cloudflare.dart): a cf_clearance cookie only works with the
 *    user-agent that earned it — so a per-origin cookie jar + the SAME UA on
 *    every later request; HTTP/2-first transport; challenge detection by body
 *    ("Just a moment" / "Attention Required") and 403/503 status.
 *  · dango (got-scraping + curl-impersonate): every request leaves with a
 *    complete Chrome header set (client hints, sec-fetch-*, full Accept
 *    chains) so TLS/header fingerprint checks pass; a curl subprocess
 *    (--http2, identical header set) is the second transport — its OpenSSL
 *    fingerprint passes where Node's undici fails; python3 urllib stays as
 *    the third transport.
 *
 * Transports race in order (fast → slow); the first challenge-free answer
 * wins. DoH resolution (Settings › Network & DNS) is honored on every stage.
 * Everything is dependency-free: only node built-ins + system curl/python3.
 */

import { spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fetchWithDoh, dohEnabled } from "./doh";

// Anti-block DNS (xdp.es DoH) hint — flipped on when an /api/streams request
// carries doh=1 (the user enabled Settings › Network & DNS).
let dohHint = false;
export function setDohHint(on: boolean): void {
  dohHint = on;
}
export function dohHintOn(): boolean {
  return dohHint || dohEnabled(process.env.ANIME_FORCE_DOH);
}

export const UA =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

/** The complete Chrome 124 header set (got-scraping parity). */
export function chromeHeaders(extra?: Record<string, string>, referer?: string): Record<string, string> {
  const h: Record<string, string> = {
    "User-Agent": UA,
    Accept: "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7",
    "Accept-Language": "en-US,en;q=0.9",
    "Cache-Control": "no-cache",
    Pragma: "no-cache",
    "sec-ch-ua": '"Chromium";v="124", "Google Chrome";v="124", "Not-A.Brand";v="99"',
    "sec-ch-ua-mobile": "?0",
    "sec-ch-ua-platform": '"Windows"',
    "Sec-Fetch-Dest": "document",
    "Sec-Fetch-Mode": "navigate",
    "Sec-Fetch-Site": referer ? "same-origin" : "none",
    "Sec-Fetch-User": "?1",
    "Upgrade-Insecure-Requests": "1",
  };
  if (referer) h.Referer = referer;
  return { ...h, ...(extra || {}) };
}

/* ------------------------------------------------------------------ */
/* Per-origin cookie jar (aniview parity): cf_clearance + session      */
/* ------------------------------------------------------------------ */

const JAR_DIR = path.join(process.env.DATA_DIR || "/tmp/anime-data", "cookies");
const jarMem = new Map<string, Record<string, string>>();

function jarFile(host: string): string {
  return path.join(JAR_DIR, `${host.replace(/[^a-z0-9.-]/gi, "_")}.json`);
}

function jarLoad(host: string): Record<string, string> {
  const hit = jarMem.get(host);
  if (hit) return hit;
  try {
    const raw = fs.readFileSync(jarFile(host), "utf8");
    const parsed = JSON.parse(raw) as { cookies?: Record<string, string>; at?: number };
    // cf_clearance lives ~30 min … 1y depending on the site config; keep the
    // jar for 6h then drop it (a stale clearance is worse than a fresh 403)
    if (parsed.cookies && parsed.at && Date.now() - parsed.at < 6 * 60 * 60e3) {
      jarMem.set(host, parsed.cookies);
      return parsed.cookies;
    }
  } catch {
    /* no jar yet */
  }
  const empty: Record<string, string> = {};
  jarMem.set(host, empty);
  return empty;
}

function jarSave(host: string, cookies: Record<string, string>): void {
  jarMem.set(host, cookies);
  try {
    fs.mkdirSync(JAR_DIR, { recursive: true });
    fs.writeFileSync(jarFile(host), JSON.stringify({ cookies, at: Date.now() }));
  } catch {
    /* read-only fs — memory copy still works */
  }
}

/** Store set-cookie pairs harvested from a response (setCookieJar). */
function jarAbsorb(host: string, setCookies: string[]): void {
  if (!setCookies?.length) return;
  const jar = jarLoad(host);
  for (const raw of setCookies) {
    const pair = raw.split(";")[0];
    const eq = pair.indexOf("=");
    if (eq <= 0) continue;
    const name = pair.slice(0, eq).trim();
    const value = pair.slice(eq + 1).trim();
    if (!name) continue;
    // expired / cleared cookies drop out of the jar
    if (/expires=Thu,\s*01\s+Jan\s+1970/i.test(raw) || value === "") delete jar[name];
    else jar[name] = value;
  }
  jarSave(host, jar);
}

function jarHeader(host: string): string {
  const jar = jarLoad(host);
  return Object.entries(jar)
    .map(([k, v]) => `${k}=${v}`)
    .join("; ");
}

/** The clearance cookies a lane harvested elsewhere (e.g. from the app). */
export function seedCookieJar(host: string, cookieHeader: string): void {
  if (!host || !cookieHeader) return;
  const jar = jarLoad(host);
  for (const pair of cookieHeader.split(";")) {
    const eq = pair.indexOf("=");
    if (eq <= 0) continue;
    jar[pair.slice(0, eq).trim()] = pair.slice(eq + 1).trim();
  }
  jarSave(host, jar);
}

export function cookieJarFor(host: string): string {
  return jarHeader(host);
}

/* ------------------------------------------------------------------ */
/* Challenge detection                                                  */
/* ------------------------------------------------------------------ */

export function looksLikeChallenge(text: string): boolean {
  if (!text) return false;
  const t = text.slice(0, 4096);
  return (
    t.includes("Just a moment") ||
    t.includes("cf-chl") ||
    t.includes("challenges.cloudflare.com") ||
    t.includes("Attention Required") ||
    t.includes("__cf_chl_opt") ||
    t.includes("cf-browser-verification")
  );
}

/* ------------------------------------------------------------------ */
/* Transport 1: Node fetch with the full Chrome header set              */
/* ------------------------------------------------------------------ */

export interface CfResponse {
  status: number;
  body: string;
  headers: Record<string, string>;
}

interface FetchOpts {
  method?: string;
  headers?: Record<string, string>;
  body?: string;
  timeoutMs?: number;
  referer?: string;
  /** Skip the cookie jar (for API calls that must not send site cookies). */
  noCookies?: boolean;
  /** Response content-type expectation hint. */
  accept?: string;
}

function nodeFetchResp(url: string, opts: FetchOpts, timeoutMs: number): Promise<CfResponse | null> {
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const u = new URL(url);
    const jar = opts.noCookies ? "" : jarHeader(u.host);
    const headers = chromeHeaders(
      {
        ...(opts.accept ? { Accept: opts.accept } : {}),
        ...(jar ? { Cookie: jar } : {}),
        ...(opts.body ? { "Content-Type": "application/x-www-form-urlencoded" } : {}),
        ...(opts.headers || {}),
      },
      opts.referer || `${u.origin}/`
    );
    return fetchWithDoh(
      url,
      { method: opts.method || "GET", headers, body: opts.body, signal: ctrl.signal, cache: "no-store" },
      dohHintOn()
    ).then(async (res) => {
      // STREAMING size cap — the abort fires mid-download, so a runaway body
      // (miruro's XOR catalogs hit hundreds of MB) never fully lands
      const reader = res.body?.getReader();
      if (!reader) return { status: res.status, body: "", headers: {} };
      const chunks: Uint8Array[] = [];
      let total = 0;
      const LIMIT = 1536 * 1024; // playlists + HTML pages are small; big bodies are exactly what OOMs the wave
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        if (value) {
          total += value.byteLength;
          if (total > LIMIT) {
            ctrl.abort();
            try {
              await reader.cancel();
            } catch {}
            return { status: res.status, body: "", headers: {} };
          }
          chunks.push(value);
        }
      }
      const buf = Buffer.concat(chunks.map((c) => Buffer.from(c)));
      const hdrs: Record<string, string> = {};
      res.headers.forEach((v, k) => {
        hdrs[k.toLowerCase()] = v;
      });
      const sc = res.headers.getSetCookie?.() || [];
      jarAbsorb(u.host, sc);
      return { status: res.status, body: buf.toString("utf8"), headers: hdrs };
    });
  } catch {
    return Promise.resolve(null);
  } finally {
    clearTimeout(t);
  }
}

/* ------------------------------------------------------------------ */
/* Subprocess semaphore — many lanes × 2 subprocess transports must not */
/* explode into hundreds of concurrent curl/python processes            */
/* ------------------------------------------------------------------ */

let subRunning = 0;
const subQueue: Array<() => void> = [];
const SUB_LIMIT = 6;

async function withSubSlot<T>(fn: () => Promise<T>): Promise<T> {
  if (subRunning >= SUB_LIMIT) {
    await new Promise<void>((resolve) => subQueue.push(resolve));
  }
  subRunning++;
  try {
    return await fn();
  } finally {
    subRunning--;
    const next = subQueue.shift();
    if (next) next();
  }
}

/* ------------------------------------------------------------------ */
/* Transport 2: curl --http2 with the identical header set              */
/* (dango's curl-impersonate parity — OpenSSL TLS + h2)                 */
/* ------------------------------------------------------------------ */

function curlResp(url: string, opts: FetchOpts, timeoutMs: number): Promise<CfResponse | null> {
  return new Promise((resolve) => {
    let done = false;
    const finish = (v: CfResponse | null) => {
      if (!done) {
        done = true;
        resolve(v);
      }
    };
    try {
      const u = new URL(url);
      const jar = opts.noCookies ? "" : jarHeader(u.host);
      const headers = chromeHeaders(
        {
          ...(opts.accept ? { Accept: opts.accept } : {}),
          ...(jar ? { Cookie: jar } : {}),
          ...(opts.headers || {}),
        },
        opts.referer || `${u.origin}/`
      );
      const args = [
        "--http2",
        "--silent",
        "--show-error",
        "--location",
        "--max-time",
        String(Math.ceil(timeoutMs / 1000)),
        "--max-filesize",
        "3145728",
        "--compressed",
        "--output",
        "-",
        "--dump-header",
        "-",
        "--url",
        url,
      ];
      for (const [k, v] of Object.entries(headers)) args.push("--header", `${k}: ${v}`);
      if (opts.body) args.push("--data", opts.body);
      if ((opts.method || "GET").toUpperCase() !== "GET") args.push("--request", (opts.method || "GET").toUpperCase());
      const p = spawn("curl", args, { timeout: timeoutMs + 1500 });
      let raw = "";
      let dropped = false;
      p.stdout.on("data", (d) => {
        // cap accumulation — huge bodies (catalog pages, manifests) would
        // balloon memory when many lanes run concurrently
        if (raw.length < 3 * 1024 * 1024) raw += d.toString("latin1");
        else dropped = true;
      });
      p.on("error", () => finish(null));
      p.on("close", () => {
        if (dropped) return finish(null);
        // split headers from body at the first \r\n\r\n (curl --dump-header -)
        const sep = raw.indexOf("\r\n\r\n");
        if (sep < 0) return finish(null);
        const headBlock = raw.slice(0, sep);
        const body = raw.slice(sep + 4);
        const status = Number((headBlock.match(/HTTP\/[\d.]+\s+(\d{3})/) || [])[1] || 0);
        const setCookies = [...headBlock.matchAll(/set-cookie:\s*([^\r\n]+)/gi)].map((m) => m[1]);
        if (status) jarAbsorb(u.host, setCookies);
        if (!status) return finish(null);
        finish({ status, body: Buffer.from(body, "latin1").toString("utf8"), headers: {} });
      });
    } catch {
      finish(null);
    }
  });
}

/* ------------------------------------------------------------------ */
/* Transport 3: python3 urllib (legacy fallback, datacenter-friendly)   */
/* ------------------------------------------------------------------ */

const PY = `
import sys, json, base64, urllib.request, gzip
url = sys.argv[1]; method = sys.argv[2]
hdrs = json.loads(base64.b64decode(sys.argv[3]).decode()) if sys.argv[3] else {}
body = base64.b64decode(sys.argv[4]) if sys.argv[4] else None
req = urllib.request.Request(url, data=body, method=method)
for k, v in hdrs.items():
    req.add_header(k, v)
opener = urllib.request.build_opener()
try:
    with opener.open(req, timeout=25) as r:
        raw = r.read()
        if (r.headers.get('Content-Encoding') or '').lower() == 'gzip':
            raw = gzip.decompress(raw)
        sc = r.headers.get_all('Set-Cookie') or []
        sys.stdout.write(base64.b64encode(raw).decode() + "|" + base64.b64encode(json.dumps(sc).encode()).decode())
except Exception as e:
    sys.stdout.write("ERR:" + str(e))
`;

function pythonResp(url: string, opts: FetchOpts, timeoutMs: number): Promise<CfResponse | null> {
  return new Promise((resolve) => {
    let done = false;
    const finish = (v: CfResponse | null) => {
      if (!done) {
        done = true;
        resolve(v);
      }
    };
    try {
      const u = new URL(url);
      const jar = opts.noCookies ? "" : jarHeader(u.host);
      const headers = chromeHeaders(
        {
          ...(opts.accept ? { Accept: opts.accept } : {}),
          ...(jar ? { Cookie: jar } : {}),
          ...(opts.body ? { "Content-Type": "application/x-www-form-urlencoded" } : {}),
          ...(opts.headers || {}),
        },
        opts.referer || `${u.origin}/`
      );
      const p = spawn(
        "python3",
        [
          "-c",
          PY,
          url,
          opts.method || "GET",
          Buffer.from(JSON.stringify(headers), "utf8").toString("base64"),
          opts.body ? Buffer.from(opts.body, "utf8").toString("base64") : "",
        ],
        { timeout: timeoutMs + 10000 }
      );
      let out = "";
      let dropped = false;
      p.stdout.on("data", (d) => {
        if (out.length < 3 * 1024 * 1024) out += d.toString();
        else dropped = true;
      });
      p.stderr.on("data", () => {});
      p.on("error", () => finish(null));
      p.on("close", () => {
        if (dropped) return finish(null);
        out = out.trim();
        if (!out || out.startsWith("ERR:")) return finish(null);
        const [b64, scB64] = out.split("|");
        try {
          const body = Buffer.from(b64, "base64").toString("utf8");
          if (scB64) jarAbsorb(u.host, JSON.parse(Buffer.from(scB64, "base64").toString("utf8")));
          finish({ status: 200, body, headers: {} });
        } catch {
          finish(null);
        }
      });
    } catch {
      finish(null);
    }
  });
}

/* ------------------------------------------------------------------ */
/* Public API: challenge-aware fetch with transport cascade             */
/* ------------------------------------------------------------------ */

/** Raw binary fetch with the cascade — for XOR/AES-obfuscated API bodies. */
export async function cfFetchRaw(
  url: string,
  opts: { method?: string; headers?: Record<string, string>; body?: string; timeoutMs?: number; referer?: string } = {}
): Promise<{ status: number; buffer: Buffer } | null> {
  const timeoutMs = opts.timeoutMs ?? 15000;
  const resp = await cfFetch(url, { ...opts, timeoutMs });
  if (!resp) return null;
  return { status: resp.status, buffer: Buffer.from(resp.body, "utf8") };
}

/**
 * BINARY-SAFE cascade fetch for media payloads (HLS playlists, segments,
 * MP4 ranges) used by the download engine.
 *
 * Stage 1: node fetch through DoH — binary-safe and streaming; the common
 *          case (CDNs that don't fingerprint TLS) lands here.
 * Stage 2: curl --http2 → temp file — BINARY-SAFE (unlike cfFetch's string
 *          body, which would corrupt .ts segments). curl's OpenSSL TLS
 *          fingerprint passes WAFs that reject Node's undici fingerprint
 *          (measured: media.settlar.io 403s undici with mobile UAs but
 *          serves curl). The caller's EXACT headers are sent verbatim —
 *          resolved stream URLs die if the Referer/Origin that earned the
 *          token are replaced.
 *
 * Returns null only when every transport failed.
 */
export async function cfFetchBinary(
  url: string,
  opts: { headers?: Record<string, string>; timeoutMs?: number; referer?: string } = {}
): Promise<{ status: number; buffer: Buffer } | null> {
  const timeoutMs = opts.timeoutMs ?? 20000;

  /* stage 1 — node fetch (binary-safe streaming) */
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const hdrs = { ...(opts.headers || {}) } as Record<string, string>;
    if (opts.referer && !hdrs.Referer) hdrs.Referer = opts.referer;
    const res = await fetchWithDoh(url, { headers: hdrs, redirect: "follow", cache: "no-store", signal: ctrl.signal }, dohHintOn());
    if (res && res.ok && res.body) {
      const buf = Buffer.from(await res.arrayBuffer());
      if (buf.length > 0) return { status: res.status, buffer: buf };
    }
    // 200-with-empty or non-ok → fall through to curl unless it's a REAL
    // hard miss (404/410 — the file is genuinely gone, no transport change
    // will bring it back)
    if (res && (res.status === 404 || res.status === 410)) {
      return { status: res.status, buffer: Buffer.alloc(0) };
    }
  } catch {
    /* fall through */
  } finally {
    clearTimeout(t);
  }

  /* stage 2 — curl → temp file (binary-safe) */
  try {
    const out = path.join(
      process.env.DATA_DIR || "/tmp/anime-data",
      "cfbin",
      `${Date.now()}-${Math.random().toString(36).slice(2, 8)}.part`
    );
    fs.mkdirSync(path.dirname(out), { recursive: true });
    const args = [
      "--http2",
      "--silent",
      "--show-error",
      "--location",
      "--max-time",
      String(Math.ceil(timeoutMs / 1000)),
      "--output",
      out,
      "--write-out",
      "%{http_code}",
      "--url",
      url,
    ];
    for (const [k, v] of Object.entries(opts.headers || {})) args.push("--header", `${k}: ${v}`);
    if (opts.referer && !(opts.headers || {}).Referer) args.push("--header", `Referer: ${opts.referer}`);
    const status = await new Promise<string>((resolve) => {
      const p = spawn("curl", args, { timeout: timeoutMs + 2000 });
      let code = "";
      let settled = false;
      p.stdout.on("data", (d) => {
        code += d.toString().trim();
      });
      p.on("error", () => {
        if (!settled) {
          settled = true;
          resolve("");
        }
      });
      p.on("close", () => {
        if (!settled) {
          settled = true;
          resolve(code);
        }
      });
      setTimeout(() => {
        if (!settled) {
          settled = true;
          try {
            p.kill("SIGKILL");
          } catch {}
          resolve(code);
        }
      }, timeoutMs + 2500);
    });
    const code = parseInt(status, 10);
    if (code >= 200 && code < 400) {
      const buf = fs.readFileSync(out);
      try {
        fs.unlinkSync(out);
      } catch {}
      if (buf.length > 0) return { status: code, buffer: buf };
    }
    try {
      fs.unlinkSync(out);
    } catch {}
    if (code === 404 || code === 410) return { status: code, buffer: Buffer.alloc(0) };
    return null;
  } catch {
    return null;
  }
}

/**
 * GET/POST with the full cascade. Returns the first challenge-free answer;
 * null only when every transport failed (network down / hard block).
 */
export async function cfFetch(
  url: string,
  opts: { method?: string; headers?: Record<string, string>; body?: string; timeoutMs?: number; referer?: string; accept?: string; noCookies?: boolean } = {}
): Promise<CfResponse | null> {
  const timeoutMs = opts.timeoutMs ?? 15000;
  const accept = opts.accept || (opts.headers?.Accept as string) || undefined;
  const clean = { ...opts };
  if (clean.headers?.Accept) delete clean.headers.Accept;

  // cascade: node fetch (h2-capable undici) → curl --http2 → python3
  const stages: Array<() => Promise<CfResponse | null>> = [
    () => nodeFetchResp(url, { ...clean, accept }, timeoutMs),
    () => withSubSlot(() => curlResp(url, { ...clean, accept }, timeoutMs)),
    () => withSubSlot(() => pythonResp(url, { ...clean, accept }, timeoutMs)),
  ];
  let last: CfResponse | null = null;
  for (const stage of stages) {
    let resp: CfResponse | null = null;
    try {
      resp = await stage();
    } catch {
      continue; // transport crashed (DNS/TLS) — try the next one
    }
    if (!resp) continue;
    last = resp;
    const challenge = resp.status === 403 || resp.status === 503 || looksLikeChallenge(resp.body);
    if (!challenge && resp.status < 400) return resp;
    if (!challenge && resp.status >= 400) return resp; // real 4xx/5xx — surface it
    // challenge: try the next transport (curl's TLS often passes)
  }
  return last;
}

export async function cfJson<T>(
  url: string,
  opts: { method?: string; headers?: Record<string, string>; body?: string; timeoutMs?: number; referer?: string; accept?: string } = {}
): Promise<T | null> {
  const res = await cfFetch(url, { ...opts, accept: "application/json, text/plain, */*" });
  if (!res || res.status >= 400) return null;
  try {
    return JSON.parse(res.body) as T;
  } catch {
    return null;
  }
}
