/**
 * Client-side AnimePahe lane — the APK's WebView-harvested resolver.
 *
 * animepahe.pw blocks datacenter IPs with a Cloudflare managed challenge, so
 * the SERVER-side lane (lib/server/animepahe.ts) can never pass from the
 * deploy host. The device, however, is a residential client whose WebView is
 * exactly what Cloudflare accepts — the aniview CloudflareNet pattern
 * (aniview-repo/lib/cloudflare.dart):
 *
 *   1. native HTTP GET carrying the harvested cf_clearance cookie + the
 *      WebView's EXACT user agent (a clearance is bound to IP + UA — the
 *      device's own IP with its own WebView UA is the combination that
 *      earned it, so a plain native request skips the WebView afterwards)
 *   2. on a challenge: load the origin in an OFFSCREEN native WebView
 *      (SecureHttp.webviewFetch) — managed checks auto-pass there while the
 *      page sits hidden — then retry the native GET with the fresh jar
 *   3. kwik embed pages ride the same path; the m3u8 is deobfuscated in JS
 *
 * Final URLs are wrapped through the site proxy with per-server headers, so
 * they play in ARCANE's own player exactly like server-resolved lanes.
 */

import { packagedShell, SITE_ORIGIN } from "./shell";

const BASE = "https://animepahe.pw";
const CLEARANCE_KEY = "arcane:pahe-clearance";
const CLEARANCE_TTL = 5 * 60 * 60e3; // cf_clearance lives ~30min–24h; re-harvest when stale

interface SecureHttpPluginExt {
  request: (opts: {
    url: string;
    method?: string;
    headers?: Record<string, string>;
    body?: string;
    timeoutMs?: number;
    doh?: boolean;
  }) => Promise<{ status: number; body: string }>;
  webviewFetch?: (opts: { url: string; timeoutMs?: number }) => Promise<{
    html: string;
    cookies: string;
    userAgent: string;
    title?: string;
    finalUrl?: string;
    challenge?: boolean;
  }>;
}

function securePlugin(): SecureHttpPluginExt | null {
  try {
    const cap = (window as unknown as { Capacitor?: { Plugins?: Record<string, unknown> } }).Capacitor;
    const p = cap?.Plugins?.SecureHttp;
    return p ? (p as SecureHttpPluginExt) : null;
  } catch {
    return null;
  }
}

const CHALLENGE_RE = /just a moment|attention required|cf-chl|_cf_chl_opt|cf-browser-verification|cf-please-wait/i;

interface Clearance {
  cookie: string;
  ua: string;
  ts: number;
}

function loadClearance(): Clearance | null {
  try {
    const raw = localStorage.getItem(CLEARANCE_KEY);
    if (!raw) return null;
    const c = JSON.parse(raw) as Clearance;
    if (!c.cookie || !c.ua) return null;
    if (Date.now() - c.ts > CLEARANCE_TTL) return null;
    return c;
  } catch {
    return null;
  }
}

function loadJar(key: string): Clearance | null {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) return null;
    const c = JSON.parse(raw) as Clearance;
    if (!c.cookie || !c.ua) return null;
    if (Date.now() - c.ts > CLEARANCE_TTL) return null;
    return c;
  } catch {
    return null;
  }
}

function saveJar(key: string, c: Clearance): void {
  try {
    localStorage.setItem(key, JSON.stringify(c));
  } catch {
    /* storage unavailable */
  }
}

function saveClearance(c: Clearance): void {
  saveJar(CLEARANCE_KEY, c);
}

/** The WebView's own UA — the string the clearance cookie was issued for. */
let cachedUa = "";
function webViewUa(): string {
  if (cachedUa) return cachedUa;
  cachedUa = typeof navigator !== "undefined" ? navigator.userAgent : "";
  return cachedUa;
}

/** One native GET with the clearance jar + WebView UA. `url` may be absolute
 *  (kwik embed pages live on another origin) or BASE-relative. */
async function nativeGet(url: string, c: Clearance, api = false): Promise<{ status: number; body: string }> {
  const plugin = securePlugin();
  if (!plugin) throw new Error("no-native-http");
  const target = url.startsWith("http") ? url : `${BASE}${url.startsWith("/") ? "" : "/"}${url}`;
  const origin = new URL(target).origin;
  const headers: Record<string, string> = {
    "User-Agent": c.ua || webViewUa(),
    Accept: api ? "application/json, text/javascript, */*; q=0.01" : "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    "Accept-Language": "en-US,en;q=0.9",
    Referer: `${origin}/`,
  };
  if (api) headers["X-Requested-With"] = "XMLHttpRequest";
  if (c.cookie) headers["Cookie"] = c.cookie;
  return plugin.request({ url: target, method: "GET", headers, timeoutMs: 20000, doh: true });
}

/** Earn/refresh a clearance for `origin` in the offscreen WebView, then
 *  re-get. The jar is per-origin — animepahe and kwik harvest separately. */
async function getWithHarvest(url: string, c: Clearance | null, api = false): Promise<{ status: number; body: string; clearance: Clearance | null }> {
  let cur = c || loadClearance() || { cookie: "", ua: webViewUa(), ts: Date.now() };
  const target = url.startsWith("http") ? url : `${BASE}${url.startsWith("/") ? "" : "/"}${url}`;
  let r = await nativeGet(target, cur, api);
  if ((r.status === 403 || r.status === 503 || CHALLENGE_RE.test(r.body)) && securePlugin()?.webviewFetch) {
    const h = await securePlugin()!.webviewFetch!({ url: target, timeoutMs: 22000 });
    const ua = h.userAgent || cur.ua;
    const jarKey = `arcane:jar:${new URL(target).origin}`;
    cur = { cookie: h.cookies || "", ua, ts: Date.now() };
    saveJar(jarKey, cur);
    r = await nativeGet(target, cur, api);
  }
  return { ...r, clearance: cur };
}

/** kwik deobfuscation — client port of lib/server/animepahe.ts evalKwik. */
function kwikM3u8(html: string): string | null {
  const blocks = (html.match(/<script[^>]*>([\s\S]*?)<\/script>/gi) || []).filter((s) => s.includes("source"));
  for (const block of blocks) {
    const inner = block.replace(/<\/?script[^>]*>/gi, "");
    if (!inner.trim()) continue;
    const strings: string[] = [];
    for (const m of inner.matchAll(/'((?:[^'\\]|\\.)*)'|"((?:[^"\\]|\\.)*)"/g)) {
      strings.push((m[1] ?? m[2] ?? "").replace(/\\(.)/g, "$1"));
    }
    const direct = strings.find((s) => /\.m3u8/.test(s) && s.length > 20);
    if (direct) return direct;
    const joined = strings.join("");
    const m2 = joined.match(/https?:\/\/[^'"]+\.m3u8[^'"]*/);
    if (m2) return m2[0];
  }
  return null;
}

export interface ClientServer {
  id: string;
  label: string;
  group: string;
  quality: string;
  url: string;
  type: "hls" | "mp4";
  audio?: "sub" | "dub";
  /** upstream referer the CDN expects (the kwik embed page's own URL). */
  referer?: string;
}

/** Wrap a raw stream URL through the site proxy (same shape as the server's
 *  proxyWrap, absolutized so the packaged shells can reach it). */
function clientProxyWrap(url: string, headers: Record<string, string>, type: "hls" | "mp4"): string {
  const b64 = (s: string) => {
    // btoa with unicode safety
    return btoa(unescape(encodeURIComponent(s))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  };
  const p = new URLSearchParams({ u: b64(url), t: type });
  p.set("h", b64(JSON.stringify(headers)));
  return `${SITE_ORIGIN}/api/proxy?${p.toString()}`;
}

function similarity(a: string, b: string): number {
  const norm = (s: string) => String(s || "").toLowerCase().replace(/[^a-z0-9]+/g, "");
  const x = norm(a);
  const y = norm(b);
  if (!x || !y) return 0;
  if (x === y) return 1;
  const grams = (s: string) => {
    const out = new Map<string, number>();
    for (let i = 0; i < s.length - 1; i++) out.set(s.slice(i, i + 2), (out.get(s.slice(i, i + 2)) || 0) + 1);
    return out;
  };
  const g = grams(y);
  let hits = 0;
  const gx = grams(x);
  for (const [gram, n] of gx) {
    const remaining = g.get(gram) || 0;
    if (remaining > 0) {
      hits += Math.min(n, remaining);
    }
  }
  return (2 * hits) / ((x.length - 1) + (y.length - 1) || 1);
}

/**
 * The full client lane: search → episode session → play page → kwik m3u8s.
 * Returns servers in the ResolvedServers raw shape (audio-tagged sub/dub).
 */
export async function clientPaheServers(titles: string[], episode: number): Promise<ClientServer[]> {
  const plugin = securePlugin();
  if (!plugin || !packagedShell()) return [];
  try {
    // 1. search
    const search = await getWithHarvest(`/api?m=search&q=${encodeURIComponent(titles[0] || "")}`, null, true);
    if (search.status !== 200) return [];
    let list: Array<{ slug?: string; title?: string; session?: string }> = [];
    try {
      const data = JSON.parse(search.body) as { data?: Array<{ slug?: string; title?: string; session?: string }> };
      list = data.data || [];
    } catch {
      return [];
    }
    let best: { session: string; score: number } | null = null;
    for (const it of list) {
      if (!it.session) continue;
      const score = Math.max(...titles.map((t) => similarity(t, it.title || "")));
      if (!best || score > best.score) best = { session: it.session, score };
    }
    if (!best || best.score < 0.7) return [];

    // 2. episode session
    let epSession: string | null = null;
    for (const page of [1, 2, 3]) {
      const rel = await getWithHarvest(`/api?m=release&id=${encodeURIComponent(best.session)}&page=${page}&sort=episode_asc`, search.clearance, true);
      if (rel.status !== 200) break;
      try {
        const data = JSON.parse(rel.body) as { data?: Array<{ episode?: number; session?: string }> };
        const hit = (data.data || []).find((d) => Number(d.episode) === episode);
        if (hit?.session) {
          epSession = hit.session;
          break;
        }
        const last = (data.data || []).slice(-1)[0];
        if (last && Number(last.episode) < episode) break; // series ends before this ep
      } catch {
        break;
      }
    }
    if (!epSession) return [];

    // 3. play page → kwik buttons
    const play = await getWithHarvest(`/play/${best.session}/${epSession}`, search.clearance, false);
    if (play.status !== 200) return [];
    const servers: ClientServer[] = [];
    const buttons = [...play.body.matchAll(/<button[^>]*data-src=["']([^"']+)["'][^>]*>/gi)];
    // 4. kwik m3u8 per button (sub first, then dub; max 4 to stay fast)
    for (const m of buttons.slice(0, 6)) {
      if (servers.length >= 4) break;
      const tag = m[0];
      const audio = (tag.match(/data-audio=["']([^"']+)["']/i)?.[1] || "japanese").toLowerCase();
      const quality = (tag.match(/data-quality=["']([^"']+)["']/i)?.[1] || "auto").toLowerCase();
      const isDub = audio.includes("english") || audio.includes("dub");
      const kwik = await getWithHarvest(kwikUrl(m[1]), kwikJar(kwikUrl(m[1])), false);
      if (kwik.status !== 200) continue;
      const m3u8 = kwikM3u8(kwik.body);
      if (!m3u8) continue;
      servers.push({
        id: `pahe:client:${epSession}:${quality}:${isDub ? "d" : "s"}`,
        label: `AnimePahe ${quality} ${isDub ? "Dub" : "Sub"}`,
        group: "AnimePahe",
        quality: quality.includes("unknown") ? "auto" : quality,
        url: m3u8,
        type: "hls",
        audio: isDub ? "dub" : "sub",
        referer: kwikUrl(m[1]),
      });
    }
    return servers;
  } catch {
    return [];
  }
}

/** data-src on animepahe is a full kwik embed URL (or a bare path on their
 *  current kwik host). */
function kwikUrl(src: string): string {
  return src.startsWith("http") ? src : src.startsWith("/") ? `${BASE}${src}` : src;
}

/** kwik embeds have their own Cloudflare jar — load the per-origin clearance. */
function kwikJar(kwikPageUrl: string): Clearance | null {
  try {
    const origin = new URL(kwikPageUrl).origin;
    return loadJar(`arcane:jar:${origin}`);
  } catch {
    return null;
  }
}

/** Entry point used by the watch page: resolve the client lane and return
 *  watch-ready servers (proxy-wrapped). */
export async function resolveClientPahe(
  titles: string[],
  episode: number
): Promise<{ servers: Array<{ id: string; label: string; group: string; quality: string; url: string; type: "hls" | "mp4"; audio?: "sub" | "dub" }>; animepahe: number } | null> {
  const raw = await clientPaheServers(titles, episode);
  if (!raw.length) return null;
  return {
    animepahe: raw.length,
    servers: raw.map((s) => ({
      id: s.id,
      label: s.label,
      group: s.group,
      quality: s.quality,
      type: s.type,
      audio: s.audio,
      url: clientProxyWrap(s.url, { "User-Agent": webViewUa() || "Mozilla/5.0", Referer: s.referer || "https://kwik.si/" }, s.type),
    })),
  };
}

export function clientPaheUsable(): boolean {
  return packagedShell() && !!securePlugin();
}
