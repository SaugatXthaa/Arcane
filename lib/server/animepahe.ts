/**
 * AnimePahe lane (animepahe.pw) — permanent port of the dango AnimePahe
 * provider (registry v76, animepahe-1.0.2.mjs), anime-only (HARD subs).
 *
 *   1. /api?m=search&q={title} → { data: [{ slug, title }] }
 *   2. /api?m=release&id={session}&page={p} → per-episode { session }
 *   3. /play/{animeSession}/{episodeSession} → kwik embed URL (data-src)
 *   4. kwik.adx…/file/… page → obfuscated JS evaluating to
 *      source='{m3u8}' — the deobfuscation ported from dango's resolveKwik
 *
 * animepahe sits behind Cloudflare for datacenter IPs — every request rides
 * the cfhttp cascade (Chrome headers → curl h2 → python3) with the
 * per-origin cookie jar so a harvested clearance is reused.
 */

import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
import { cfFetch } from "./cfhttp";

const BASE = "https://animepahe.pw";

function kwikPayload(html: string): string | null {
  // kwik serves the stream script inside a <script> with eval-rotated strings
  const m = html.match(/<script[^>]*>([\s\S]*?)<\/script>/g)?.filter((s) => s.includes("source")) || [];
  for (const block of m) {
    const inner = block.replace(/<\/?script[^>]*>/g, "");
    if (!inner.trim()) continue;
    try {
      // emulate the script's string-array shuffling without eval: extract the
      // final source='…' assignment by unrotating the constants
      const out = evalKwik(inner);
      if (out) return out;
    } catch {
      /* next block */
    }
  }
  return null;
}

/** Deobfuscate a kwik script without eval: concatenate rotated array pieces. */
function evalKwik(script: string): string | null {
  // kwik pattern: var _0x…=[…]; const pieces joined by + — pull every string
  // literal and look for the m3u8 piecewise assembly
  const strings: string[] = [];
  for (const m of script.matchAll(/'((?:[^'\\]|\\.)*)'|"((?:[^"\\]|\\.)*)"/g)) {
    strings.push((m[1] ?? m[2] ?? "").replace(/\\(.)/g, "$1"));
  }
  // direct hit
  const direct = strings.find((s) => /\.m3u8/.test(s) && s.length > 20);
  if (direct) return direct;
  // piecewise: join all short strings and look for the assembled url
  const joined = strings.join("");
  const m2 = joined.match(/https?:\/\/[^'"]+\.m3u8[^'"]*/);
  if (m2) return m2[0];
  return null;
}

async function searchSlug(titles: string[]): Promise<{ slug: string; session: string } | null> {
  const key = `pahe:slug:${titles.join("|").slice(0, 80)}`;
  const cached = cacheGet2<{ slug: string; session: string }>(key);
  if (cached) return cached;
  for (const t of titles) {
    const res = await cfFetch(`${BASE}/api?m=search&q=${encodeURIComponent(t)}`, {
      headers: { "User-Agent": UA, Accept: "application/json", Referer: `${BASE}/` },
      timeoutMs: 20000,
      accept: "application/json",
    });
    if (!res || res.status >= 400) continue;
    try {
      const data = JSON.parse(res.body) as { data?: Array<{ slug?: string; title?: string; session?: string }> };
      let best: { slug: string; session: string; score: number } | null = null;
      for (const it of data.data || []) {
        if (!it.slug || !it.session) continue;
        const score = Math.max(...titles.map((x) => similarity(x, it.title || "")));
        if (!best || score > best.score) best = { slug: it.slug, session: it.session, score };
      }
      if (best && best.score >= 0.75) {
        const out = { slug: best.slug, session: best.session };
        cacheSet2(key, out, 24 * 60 * 60e3);
        return out;
      }
    } catch {
      /* next */
    }
  }
  return null;
}

async function episodeSession(animeSession: string, ep: number): Promise<string | null> {
  const key = `pahe:eps:${animeSession}:${ep}`;
  const cached = cacheGet2<string>(key);
  if (cached) return cached;
  for (const page of [1, 2, 3]) {
    const res = await cfFetch(`${BASE}/api?m=release&id=${encodeURIComponent(animeSession)}&page=${page}&sort=episode_asc`, {
      headers: { "User-Agent": UA, Accept: "application/json", Referer: `${BASE}/` },
      timeoutMs: 20000,
      accept: "application/json",
    });
    if (!res || res.status >= 400) return null;
    try {
      const data = JSON.parse(res.body) as { data?: Array<{ episode?: number; session?: string }> };
      const hit = (data.data || []).find((d) => Number(d.episode) === ep);
      if (hit?.session) {
        cacheSet2(key, hit.session, 30 * 60e3);
        return hit.session;
      }
      const last = (data.data || []).slice(-1)[0];
      if (last && Number(last.episode) < ep) return null; // series ends before this ep
    } catch {
      return null;
    }
  }
  return null;
}

async function kwikM3u8(kwikUrl: string): Promise<{ url: string; referer: string } | null> {
  const res = await cfFetch(kwikUrl, {
    headers: { "User-Agent": UA, Accept: "text/html,*/*", Referer: `${BASE}/` },
    timeoutMs: 20000,
  });
  if (!res || res.status >= 400) return null;
  const payload = kwikPayload(res.body);
  if (!payload) return null;
  return { url: payload, referer: kwikUrl.split("/file/")[0] ? kwikUrl : "https://kwik.cx/" };
}

async function tryFetchStream(animeSession: string, ep: number, mode: "sub" | "dub"): Promise<ResolvedServer[]> {
  const epSession = await episodeSession(animeSession, ep);
  if (!epSession) return [];
  const page = await cfFetch(`${BASE}/play/${animeSession}/${epSession}`, {
    headers: { "User-Agent": UA, Accept: "text/html,*/*", Referer: `${BASE}/` },
    timeoutMs: 20000,
  });
  if (!page || page.status >= 400) return [];
  const servers: ResolvedServer[] = [];
  // the play page lists quality buttons per audio: data-src (kwik urls) tagged
  // with data-audio (japanese/english) and data-quality
  for (const m of page.body.matchAll(/<button[^>]*data-src=["']([^"']+)["'][^>]*>/gi)) {
    const tag = m[0];
    const audio = (tag.match(/data-audio=["']([^"']+)["']/i)?.[1] || "japanese").toLowerCase();
    const quality = tag.match(/data-quality=["']([^"']+)["']/i)?.[1] || "auto";
    const isDub = audio.includes("english") || audio.includes("dub");
    if ((mode === "dub") !== isDub) continue;
    const kwik = await kwikM3u8(m[1]);
    if (!kwik?.url) continue;
    servers.push({
      id: `pahe:${epSession}:${quality}:${isDub ? "d" : "s"}`,
      label: `AnimePahe ${quality} ${isDub ? "Dub" : "Sub"}`,
      group: "AnimePahe",
      quality: quality.toLowerCase().includes("unknown") ? "auto" : quality.toLowerCase(),
      url: kwik.url,
      type: "hls",
      audio: isDub ? "dub" : "sub",
      headers: { "User-Agent": UA, Referer: kwik.referer },
    });
    if (servers.length >= 4) break;
  }
  return servers;
}

export async function animepaheServers(titles: string[], episode: number): Promise<ResolvedServer[]> {
  const show = await searchSlug(titles);
  if (!show) return [];
  const cacheKey = `pahe:${show.session}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    const [sub, dub] = await Promise.all([
      tryFetchStream(show.session, episode, "sub").catch(() => [] as ResolvedServer[]),
      tryFetchStream(show.session, episode, "dub").catch(() => [] as ResolvedServer[]),
    ]);
    const servers = [...sub, ...dub];
    if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
    return servers;
  } catch {
    return [];
  }
}
