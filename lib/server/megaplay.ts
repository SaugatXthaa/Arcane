/**
 * MegaPlay lane (megaplay.buzz/stream/ani) — permanent port of the dango
 * MegaPlay provider (registry v76, megaplay-1.0.5.mjs), anime-only.
 *
 *   1. https://megaplay.buzz/stream/ani/{anilistId}/{ep}/{sub|dub}  → page
 *      (the route accepts the AniList id DIRECTLY — no search round-trip)
 *   2. data-id → /stream/getSourcesNew?id=… → { enc } (AES-256-CBC) or a
 *      direct file; the AES key/iv pair is brute-forced against the strings
 *      of megaplay's own newclient.min.js (exactly what dango does)
 *   3. nexabloom CDN master URLs are HMAC-signed with the provider's token
 *      key so playback never 403s, and subtitle files ride the CDN mirror.
 *
 * Sub (Japanese audio + English soft subs) and Dub (English audio) both
 * resolve — the mode is the last path segment, so both audio languages come
 * back for every episode the site carries.
 */

import crypto from "node:crypto";
import { cacheGet2, cacheSet2, UA, type ResolvedServer } from "./util";
import { cfFetch, cfJson } from "./cfhttp";

const BASE = "https://megaplay.buzz";
const CDN_TOKEN_KEY = "MpCdnT0k3n!9f2K#xQ7vL5mR8wN1pY4s";
const CDN_MIRROR = "https://fetch.nexabloom.top";

const MEGA_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

function signMaster(masterUrl: string, ttlSeconds = 120): string {
  const m = masterUrl.match(/\/([a-f0-9]{32})\/([a-f0-9]{32})\//i);
  if (!m) return masterUrl;
  const pathSeg = `${m[1].toLowerCase()}/${m[2].toLowerCase()}`;
  const expires = Math.floor(Date.now() / 1000) + ttlSeconds;
  const message = `${expires}|${pathSeg}`;
  const sig = crypto.createHmac("sha256", CDN_TOKEN_KEY).update(message).digest("base64url");
  const token = `${Buffer.from(message).toString("base64url")}.${sig}`;
  try {
    const u = new URL(masterUrl);
    u.searchParams.set("token", token);
    return u.href;
  } catch {
    return masterUrl;
  }
}

/** Every string literal in a minified script (dango's getScriptStrings, trimmed). */
function scriptStrings(script: string): string[] {
  const re = /"((?:[^"\\]|\\.)*)"|'((?:[^'\\]|\\.)*)'/g;
  const out: string[] = [];
  let m: RegExpExecArray | null;
  while ((m = re.exec(script)) !== null) {
    const s = (m[1] ?? m[2] ?? "").replace(/\\(.)/g, "$1");
    if (s) out.push(s);
  }
  return out;
}

function tryDecrypt(enc: string, keyStr: string, ivStr: string): string | null {
  try {
    const data = Buffer.from(enc.replace(/-/g, "+").replace(/_/g, "/"), "base64");
    const key = Buffer.from(keyStr, "utf8");
    const iv = Buffer.from(ivStr, "utf8");
    if (key.length < 16 || key.length > 32 || iv.length !== 16) return null;
    const padded = Buffer.concat([key, Buffer.alloc(32 - key.length)]).subarray(0, 32);
    const d = crypto.createDecipheriv("aes-256-cbc", padded, iv);
    const out = Buffer.concat([d.update(data), d.final()]).toString("utf8");
    const j = JSON.parse(out) as { file?: string; sources?: { file?: string } | { file?: string }[] };
    const file = (Array.isArray(j.sources) ? j.sources[0]?.file : j.sources?.file) || j.file;
    return file || null;
  } catch {
    return null;
  }
}

function decryptSources(enc: string, clientScript: string | null): string | null {
  // known pair first (anikoto lane's values — megaplay reuses them)
  const known = tryDecrypt(enc, "i?LMTAx0Q6,:}50U", "W0;27ToaUpl_P%'c");
  if (known) return known;
  if (!clientScript) return null;
  // bounded brute force — the client script can carry thousands of strings;
  // capping keeps the lane CPU-cheap (the correct pair is always near the
  // top of the literal pool in practice)
  const values = scriptStrings(clientScript)
    .filter((s) => {
      const n = Buffer.byteLength(s);
      return n > 0 && n <= 32;
    })
    .slice(0, 160);
  const ivs = values.filter((s) => Buffer.byteLength(s) === 16).slice(0, 24);
  for (const k of values) {
    for (const iv of ivs) {
      const hit = tryDecrypt(enc, k, iv);
      if (hit) return hit;
    }
  }
  return null;
}

interface MegaSources {
  enc?: string;
  sources?: { file?: string } | { file?: string }[];
  tracks?: { kind?: string; file?: string; label?: string }[];
  intro?: { start?: number; end?: number };
  outro?: { start?: number; end?: number };
}

async function fetchSources(fileId: string, pageUrl: string): Promise<{ file: string; tracks?: MegaSources["tracks"]; intro?: MegaSources["intro"]; outro?: MegaSources["outro"] } | null> {
  const origin = new URL(pageUrl).origin;
  const data = await cfJson<MegaSources>(`${origin}/stream/getSourcesNew?id=${encodeURIComponent(fileId)}`, {
    headers: { "User-Agent": MEGA_UA, "X-Requested-With": "XMLHttpRequest", Referer: pageUrl },
    timeoutMs: 15000,
    accept: "application/json",
  });
  if (!data) return null;
  const direct =
    (Array.isArray(data.sources) ? data.sources[0]?.file : data.sources?.file) || null;
  if (direct) return { file: direct, tracks: data.tracks, intro: data.intro, outro: data.outro };
  if (data.enc) {
    // megaplay's client script carries the current key/iv — grab it once
    let script: string | null = null;
    const page = await cfFetch(pageUrl, { headers: { "User-Agent": MEGA_UA, Referer: `${BASE}/` }, timeoutMs: 15000 });
    if (page?.status === 200) {
      const m = page.body.match(/<script[^>]+src="([^"]*newclient[^"]*)"/) || page.body.match(/<script[^>]+src="([^"]*client[^"]*)"/);
      if (m) {
        const scriptUrl = new URL(m[1], pageUrl).href;
        const sc = await cfFetch(scriptUrl, { headers: { "User-Agent": MEGA_UA, Referer: pageUrl }, timeoutMs: 15000 });
        script = sc?.status === 200 ? sc.body : null;
      }
    }
    const file = decryptSources(data.enc, script);
    if (file) return { file, tracks: data.tracks, intro: data.intro, outro: data.outro };
  }
  return null;
}

async function tryFetchStream(routeId: string, route: "ani" | "mal", ep: number, mode: "sub" | "dub"): Promise<ResolvedServer[]> {
  const pageUrl = `${BASE}/stream/${route}/${routeId}/${ep}/${mode}`;
  const page = await cfFetch(pageUrl, { headers: { "User-Agent": MEGA_UA, Referer: `${BASE}/` }, timeoutMs: 20000 });
  if (!page || page.status >= 400) return [];
  const idMatch = page.body.match(/data-id="([0-9]+)"/) || page.body.match(/<title>File ([0-9]+)/i);
  if (!idMatch) return [];
  const data = await fetchSources(idMatch[1], pageUrl);
  if (!data?.file) return [];
  const subtitles = (data.tracks || [])
    .filter((t) => t.file && (!t.kind || t.kind.toLowerCase().includes("caption") || t.kind.toLowerCase().includes("sub")))
    .map((t) => {
      try {
        const u = new URL(t.file as string);
        return { label: t.label || "English", url: `${CDN_MIRROR}${u.pathname}${u.search}${u.hash}` };
      } catch {
        return { label: t.label || "English", url: t.file as string };
      }
    });
  return [
    {
      id: `megaplay:${routeId}:${ep}:${mode}`,
      label: `MegaPlay ${mode === "dub" ? "Dub" : "Sub"}`,
      group: "MegaPlay",
      quality: "auto",
      url: signMaster(data.file, 3600),
      type: data.file.includes(".m3u8") ? "hls" : "mp4",
      audio: mode === "dub" ? "dub" : "sub",
      headers: { "User-Agent": MEGA_UA, Referer: `${BASE}/` },
      subtitles: subtitles.length ? subtitles : undefined,
      intro: data.intro?.start ? (data.intro as { start: number; end: number }) : null,
      outro: data.outro?.start ? (data.outro as { start: number; end: number }) : null,
    },
  ];
}

export async function megaplayServers(anilistId: number, episode: number, malId?: number | null): Promise<ResolvedServer[]> {
  const cacheKey = `megaplay:${anilistId}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    // the ani route (AniList-keyed) misses many titles — the mal route is
    // the fallback (verified: JJK resolves only through mal/40748)
    const attempts: Array<() => Promise<ResolvedServer[]>> = [];
    for (const mode of ["sub", "dub"] as const) {
      attempts.push(() => tryFetchStream(String(anilistId), "ani", episode, mode).catch(() => [] as ResolvedServer[]));
    }
    if (malId) {
      for (const mode of ["sub", "dub"] as const) {
        attempts.push(() => tryFetchStream(String(malId), "mal", episode, mode).catch(() => [] as ResolvedServer[]));
      }
    }
    const settled = await Promise.all(attempts.map((fn) => fn()));
    const seen = new Set<string>();
    const servers: ResolvedServer[] = [];
    for (const list of settled) {
      for (const s of list) {
        const k = `${s.audio}|${s.url.slice(-48)}`;
        if (seen.has(k)) continue;
        seen.add(k);
        servers.push(s);
      }
    }
    if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
    return servers;
  } catch {
    return [];
  }
}
