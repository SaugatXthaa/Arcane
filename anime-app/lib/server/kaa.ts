/**
 * KickAssAnime lane (kaa.lt) — FIXED endpoints (the old GET /api/search
 * started answering 404 "Route GET:/search not found"; the dango provider
 * confirmed the live surface):
 *
 *   · POST /api/fsearch {page:1, query} → { result: [{slug,title_en,year}] }
 *   · GET  /api/show/{slug}/episodes?ep={cursor}&lang={ja-JP|en-US}
 *   · GET  /api/show/{slug}/episode/{fullEpSlug} → { servers: [{name,src}] }
 *   · player page → astro-island props → manifest (hls.krussdomi.com) +
 *     subtitles
 */
import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
import { cfFetch, cfJson } from "./cfhttp";

const BASE = "https://kaa.lt";

function apiHeaders(): Record<string, string> {
  return { "User-Agent": UA, Referer: `${BASE}/`, Origin: BASE, Accept: "application/json" };
}

/** cat-player subtitle objects, ported from the dango provider (parsePlayerSubtitles). */
function playerSubtitles(html: string): { label: string; url: string }[] {
  const seen = new Set<string>();
  const tracks: { label: string; url: string }[] = [];
  const objRe = /\[0,\{([^}]*)\}\]/g;
  let obj: RegExpExecArray | null;
  while ((obj = objRe.exec(html)) !== null) {
    const block = obj[1];
    const langM = block.match(/"language"\s*:\s*\[0\s*,\s*"([^"]+)"/);
    const nameM = block.match(/"name"\s*:\s*\[0\s*,\s*"([^"]+)"/);
    const srcM = block.match(/"src"\s*:\s*\[0\s*,\s*"(https?:\/\/[^"]+\.(?:srt|vtt)[^"]*)"/);
    if (!srcM) continue;
    const url = srcM[1].replace(/^https:\/\/\//, "https://");
    if (seen.has(url)) continue;
    seen.add(url);
    tracks.push({ label: nameM?.[1] || langM?.[1] || "English", url });
  }
  return tracks;
}

/** Astro island props come HTML-entity encoded as a nested [index, value] tree. */
function hydrateAstroProps(node: unknown): unknown {
  if (Array.isArray(node) && node.length === 2 && ["0", "1", 0, 1].includes(node[0] as string | number)) {
    const value = node[1];
    if (String(node[0]) === "1") return Array.isArray(value) ? value.map(hydrateAstroProps) : value;
    if (value && typeof value === "object" && !Array.isArray(value)) {
      const out: Record<string, unknown> = {};
      for (const [k, v] of Object.entries(value as Record<string, unknown>)) out[k] = hydrateAstroProps(v);
      return out;
    }
    return Array.isArray(value) ? value.map(hydrateAstroProps) : value;
  }
  if (Array.isArray(node)) return node.map(hydrateAstroProps);
  if (node && typeof node === "object") {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(node as Record<string, unknown>)) out[k] = hydrateAstroProps(v);
    return out;
  }
  return node;
}

interface KaaItem {
  slug?: string;
  title_en?: string;
  title?: string;
  year?: number;
}

async function matchShow(titles: string[], year: number | null): Promise<string | null> {
  const key = `kaa2:slug:${titles.join("|").slice(0, 80)}:${year || 0}`;
  const cached = cacheGet2<string>(key);
  if (cached) return cached;
  for (const title of titles) {
    if (!title) continue;
    const raw = await cfJson<{ result?: KaaItem[] } | KaaItem[]>(`${BASE}/api/fsearch`, {
      method: "POST",
      headers: { ...apiHeaders(), "Content-Type": "application/json" },
      body: JSON.stringify({ page: 1, query: title }),
      timeoutMs: 15000,
      accept: "application/json",
    });
    // fsearch answers { result: [...] } (older builds answered the bare array)
    const items = Array.isArray(raw) ? raw : raw?.result || [];
    if (!Array.isArray(items) || !items.length) continue;
    let best: { slug: string; score: number } | null = null;
    for (const item of items) {
      const cand = item.title_en || item.title || "";
      if (!item.slug || !cand) continue;
      let score = Math.max(...titles.map((x) => similarity(x, cand)));
      if (year && item.year === year) score += 0.2;
      else if (year && item.year) score -= 0.15;
      if (!best || score > best.score) best = { slug: item.slug, score };
    }
    if (best && best.score >= 0.85) {
      cacheSet2(key, best.slug, 24 * 60 * 60e3);
      return best.slug;
    }
  }
  return null;
}

interface KaaEpisode {
  episode_number: number;
  episode_string?: string;
  slug?: string;
}

async function episodeFor(slug: string, ep: number, lang: string): Promise<KaaEpisode | null> {
  const key = `kaa2:ep:${slug}:${ep}:${lang}`;
  const cached = cacheGet2<KaaEpisode | null>(key);
  if (cached !== null) return cached || null;
  // the ?ep= cursor form answers a window around the requested episode;
  // fall back to the page=1 form when the cursor window misses it
  for (const form of [`ep=${ep}&lang=${lang}`, `lang=${lang}&page=1`, `ep=${ep + 1}&lang=${lang}`, `ep=${ep + 2}&lang=${lang}`]) {
    const data = (await cfJson<{ result?: KaaEpisode[] }>(`${BASE}/api/show/${slug}/episodes?${form}`, { headers: apiHeaders(), timeoutMs: 15000 }) || {}) as { result?: KaaEpisode[] };
    const hit = (data.result || []).find((e) => Number(e.episode_number) === ep && e.slug);
    if (hit) {
      cacheSet2(key, hit, 30 * 60e3);
      return hit;
    }
  }
  cacheSet2(key, null, 5 * 60e3);
  return null;
}

export async function kaaServers(titles: string[], episode: number, dub: boolean, seasonYear?: number | null): Promise<ResolvedServer[]> {
  const cacheKey = `kaa2:${titles.join("|").slice(0, 80)}:${episode}:${dub ? "d" : "s"}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  const servers: ResolvedServer[] = [];
  try {
    const slug = await matchShow(titles, seasonYear ?? null);
    if (!slug) return servers;
    const wantLang = dub ? "en-US" : "ja-JP";
    // the dub episode window lives under the en-US lang
    const ep = (await episodeFor(slug, episode, wantLang)) || (await episodeFor(slug, episode, "ja-JP"));
    if (!ep) return servers;
    const epSlug = `ep-${ep.episode_string}-${ep.slug}`;
    const epInfo = (await cfJson<{ language?: string; servers?: { name?: string; src?: string }[] }>(`${BASE}/api/show/${slug}/episode/${epSlug}`, { headers: apiHeaders(), timeoutMs: 15000 }) || {}) as { language?: string; servers?: { name?: string; src?: string }[] };
    for (const server of epInfo.servers || []) {
      try {
        if (!server.src) continue;
        const serverUrl = new URL(server.src, BASE);
        const page = await cfFetch(serverUrl.toString(), { headers: { "User-Agent": UA, Referer: `${BASE}/`, Accept: "text/html" }, timeoutMs: 15000 });
        if (!page || page.status >= 400) continue;
        const body = page.body.replace(/&quot;/g, '"');
        // cat-player pages carry the manifest directly: "manifest":[0,"//hls…/master.m3u8"]
        // (dango's extraction — the astro-island props route no longer matches)
        const manifestMatch = body.match(/"manifest"\s*:\s*\[0\s*,\s*"(\/\/[^"\]]+\.m3u8[^"\]]*)"\]/) || body.match(/"manifest"\s*:\s*\[0\s*,\s*"((?:https?:)?\/\/[^"\]]+\.m3u8[^"\]]*)"\]/);
        if (!manifestMatch) continue;
        const manifest = manifestMatch[1].replace(/^\/\//, "https://");
        const subtitles = playerSubtitles(body);
        servers.push({
          id: `kaa:${server.name || "kaa"}:${episode}:${dub ? "d" : "s"}:${servers.length}`,
          label: `${server.name || "KickAssAnime"} ${dub ? "Dub" : "Sub"}`,
          group: "KickAssAnime",
          quality: "auto",
          url: manifest,
          type: "hls",
          audio: dub ? "dub" : "sub",
          headers: { "User-Agent": UA, Referer: `${serverUrl.origin}/`, Origin: serverUrl.origin },
          subtitles: subtitles.length ? subtitles : undefined,
        });
      } catch {
        /* next server */
      }
    }
    if (servers.length) cacheSet2(cacheKey, servers, 300e3);
    return servers;
  } catch {
    return servers;
  }
}
