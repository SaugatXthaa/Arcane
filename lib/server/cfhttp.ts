/**
 * Cloudflare-aware HTTP fetch for the provider lanes.
 *
 * Datacenter IPs get challenged by Cloudflare on some hosts (ani.pm, kaa.lt,
 * miruro.cx) when the request comes from Node's fetch (undici TLS
 * fingerprint) — but Python's urllib TLS passes. The helper below tries the
 * normal Node fetch first (fast) and falls back to a one-shot python3
 * subprocess (inline, no external files) when it meets a challenge.
 * Both stages are optional-safe: any failure resolves to null and the lane
 * answers empty — playback never blocks.
 */

import { spawn } from "node:child_process";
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
  "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36";

function looksLikeChallenge(text: string): boolean {
  if (!text) return false;
  const t = text.slice(0, 4096);
  return (
    t.includes("Just a moment") ||
    t.includes("cf-chl") ||
    t.includes("challenges.cloudflare.com") ||
    t.includes("Attention Required") ||
    t.includes("__cf_chl_opt")
  );
}

/* eslint-disable no-control-regex */
const PY = `
import sys, json, base64, urllib.request, gzip
url = sys.argv[1]; method = sys.argv[2]
hdrs = json.loads(base64.b64decode(sys.argv[3]).decode()) if sys.argv[3] else {}
body = base64.b64decode(sys.argv[4]) if sys.argv[4] else None
req = urllib.request.Request(url, data=body, method=method)
for k, v in hdrs.items():
    req.add_header(k, v)
try:
    with urllib.request.urlopen(req, timeout=25) as r:
        raw = r.read()
        if (r.headers.get('Content-Encoding') or '').lower() == 'gzip':
            raw = gzip.decompress(raw)
        sys.stdout.write(base64.b64encode(raw).decode())
except Exception as e:
    sys.stdout.write("ERR:" + str(e))
`;

/** Raw python transport — returns the base64 body string (or null). */
function pythonFetchB64(url: string, method: string, headers: Record<string, string>, body: string | null, timeoutMs: number): Promise<string | null> {
  return new Promise((resolve) => {
    let done = false;
    const finish = (v: string | null) => {
      if (!done) {
        done = true;
        resolve(v);
      }
    };
    try {
      const p = spawn(
        "python3",
        ["-c", PY, url, method, Buffer.from(JSON.stringify(headers), "utf8").toString("base64"), body ? Buffer.from(body, "utf8").toString("base64") : ""],
        { timeout: timeoutMs }
      );
      let out = "";
      p.stdout.on("data", (d) => (out += d.toString()));
      p.on("error", () => finish(null)); // python3 missing
      p.on("close", () => {
        out = out.trim();
        if (!out || out.startsWith("ERR:")) finish(null);
        else finish(out);
      });
    } catch {
      finish(null);
    }
  });
}

export interface CfResponse {
  status: number;
  body: string;
}

/** Raw binary fetch with challenge fallback — for XOR/gzip obfuscated APIs. */
export async function cfFetchRaw(
  url: string,
  opts: { method?: string; headers?: Record<string, string>; body?: string; timeoutMs?: number } = {}
): Promise<{ status: number; buffer: Buffer } | null> {
  const method = opts.method || "GET";
  const timeoutMs = opts.timeoutMs ?? 15000;
  const headers = { "User-Agent": UA, ...(opts.headers || {}) };
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetchWithDoh(url, { method, headers, body: opts.body, signal: ctrl.signal, cache: "no-store" }, dohHintOn());
    const buf = Buffer.from(await res.arrayBuffer());
    const head = buf.subarray(0, 4096).toString("latin1");
    if (res.ok && !looksLikeChallenge(head)) return { status: res.status, buffer: buf };
    if (res.status === 403 || res.status === 503 || res.status === 504 || res.status === 429 || looksLikeChallenge(head)) {
      const b64 = await pythonFetchB64(url, method, headers, opts.body || null, timeoutMs + 10000);
      if (b64) return { status: 200, buffer: Buffer.from(b64, "base64") };
    }
    return { status: res.status, buffer: buf };
  } catch {
    const b64 = await pythonFetchB64(url, method, headers, opts.body || null, timeoutMs + 10000);
    if (b64) return { status: 200, buffer: Buffer.from(b64, "base64") };
    return null;
  } finally {
    clearTimeout(t);
  }
}

/**
 * GET/POST with challenge fallback. Returns null only when BOTH transports
 * fail (network down / hard block).
 */
export async function cfFetch(
  url: string,
  opts: { method?: string; headers?: Record<string, string>; body?: string; timeoutMs?: number } = {}
): Promise<CfResponse | null> {
  const method = opts.method || "GET";
  const timeoutMs = opts.timeoutMs ?? 15000;
  const headers = { "User-Agent": UA, ...(opts.headers || {}) };
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetchWithDoh(url, {
      method,
      headers,
      body: opts.body,
      signal: ctrl.signal,
      cache: "no-store",
    }, dohHintOn());
    const text = await res.text();
    if (res.ok && !looksLikeChallenge(text)) return { status: res.status, body: text };
    if (res.status === 403 || res.status === 503 || res.status === 504 || res.status === 429 || looksLikeChallenge(text)) {
      const b64 = await pythonFetchB64(url, method, headers, opts.body || null, timeoutMs + 10000);
      if (b64) {
        const body = Buffer.from(b64, "base64").toString("utf8");
        if (!looksLikeChallenge(body)) return { status: 200, body };
      }
    }
    return { status: res.status, body: text };
  } catch {
    const b64 = await pythonFetchB64(url, method, headers, opts.body || null, timeoutMs + 10000);
    if (b64) {
      const body = Buffer.from(b64, "base64").toString("utf8");
      if (!looksLikeChallenge(body)) return { status: 200, body };
    }
    return null;
  } finally {
    clearTimeout(t);
  }
}

export async function cfJson<T>(url: string, opts: { method?: string; headers?: Record<string, string>; body?: string; timeoutMs?: number } = {}): Promise<T | null> {
  const res = await cfFetch(url, { ...opts, headers: { Accept: "application/json, text/plain, */*", ...(opts.headers || {}) } });
  if (!res || res.status >= 400) return null;
  try {
    return JSON.parse(res.body) as T;
  } catch {
    return null;
  }
}
