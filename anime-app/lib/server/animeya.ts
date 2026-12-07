/**
 * Animeya lane (animeya.cc) — permanent port of the dango Animeya provider
 * (registry v76, animeya-1.0.3.mjs), anime-only, sub + dub.
 *
 *   1. /browser?search={title} → slug list (HTML)
 *   2. /api/trpc/episode.getAllEpisodesByMediaSlugWithPagination → episode ids
 *   3. /api/trpc/episode.getEpisodeFullById → players[] (HLS/Mp4) +
 *      subtitle tracks, tagged with langue (ENG/JPN) and subType (SUB/DUB)
 */

import { cacheGet2, cacheSet2, similarity, UA, type ResolvedServer } from "./util";
import { cfFetch } from "./cfhttp";

const BASE = "https://animeya.cc";

async function matchSlug(titles: string[], anilistId?: number): Promise<string | null> {
  const key = `animeya:slug:${anilistId || titles.join("|").slice(0, 80)}`;
  const cached = cacheGet2<string>(key);
  if (cached) return cached;
  for (const t of titles) {
    try {
      const res = await cfFetch(`${BASE}/browser?search=${encodeURIComponent(t)}`, {
        headers: { "User-Agent": UA, Accept: "text/html,*/*", Referer: `${BASE}/` },
        timeoutMs: 20000,
      });
      if (!res || res.status >= 400) continue;
      // slugs end with a numeric id — /watch/attack-on-titan-16498 — prefer
      // the entry whose id equals the AniList id, else best title score
      let best: { slug: string; score: number } | null = null;
      for (const m of res.body.matchAll(/href="\/watch\/([a-z0-9-]+)"/gi)) {
        const slug = m[1];
        const numeric = slug.match(/-(\d+)$/)?.[1];
        let score = Math.max(...titles.map((x) => similarity(x, slug.replace(/-\d+$/, "").replace(/-/g, " "))));
        if (anilistId && numeric && Number(numeric) === anilistId) score = 3;
        if (!best || score > best.score) best = { slug, score };
      }
      if (best && best.score >= 0.75) {
        cacheSet2(key, best.slug, 24 * 60 * 60e3);
        return best.slug;
      }
    } catch {
      /* next */
    }
  }
  return null;
}

interface TrpcEp {
  id?: number;
  episodeNumber?: number;
}

async function episodeId(slug: string, ep: number): Promise<number | null> {
  const key = `animeya:ep:${slug}:${ep}`;
  const cached = cacheGet2<number | null>(key);
  if (cached !== null) return cached || null;
  try {
    const input = encodeURIComponent(JSON.stringify({ 0: { json: { slug, page: 1, pageSize: 100 } } }));
    const res = await cfFetch(`${BASE}/api/trpc/episode.getAllEpisodesByMediaSlugWithPagination?batch=1&input=${input}`, {
      headers: { "User-Agent": UA, Accept: "application/json", Referer: `${BASE}/watch/${slug}` },
      timeoutMs: 20000,
      accept: "application/json",
    });
    if (!res || res.status >= 400) return null;
    const data = JSON.parse(res.body) as { 0?: { result?: { data?: { json?: { eps?: TrpcEp[] } } } } };
    const eps = (data as unknown as Array<{ result?: { data?: { json?: { eps?: TrpcEp[] } } } }>)?.[0]?.result?.data?.json?.eps || [];
    const hit = eps.find((e) => Number(e.episodeNumber) === ep && e.id);
    if (hit?.id) {
      cacheSet2(key, hit.id, 30 * 60e3);
      return hit.id;
    }
  } catch {
    /* miss */
  }
  return null;
}

function collectSubs(value: unknown, out: Array<{ label: string; url: string }>): void {
  if (!value || typeof value !== "object") return;
  const arr = Array.isArray(value) ? value : (value as { tracks?: unknown[]; subtitles?: unknown[]; captions?: unknown[] });
  for (const item of (Array.isArray(arr) ? arr : []) as Array<{ file?: string; url?: string; label?: string; lang?: string; language?: string }>) {
    const url = item.file || item.url;
    if (!url || !/\.vtt|\.ass|\.srt/i.test(url)) continue;
    out.push({ label: item.label || item.lang || item.language || "English", url });
  }
}

interface Player {
  name?: string;
  url?: string;
  type?: string;
  quality?: string;
  langue?: string;
  subType?: string;
  subtitles?: unknown;
  tracks?: unknown;
  captions?: unknown;
}

interface DownloadLink {
  url?: string;
  name?: string;
  type?: string;
  langue?: string;
  subType?: string;
}

/** Every https://…m3u8 URL inside a blob of text (embed pages hide the
 *  playlist in inline scripts and nested iframe wrappers). */
function extractM3u8FromText(text: string): string[] {
  const matches = String(text || "").match(/https?:\/\/[^\s"'<>\\]+\.m3u8[^\s"'<>\\]*/gi) || [];
  return [...new Set(matches.map((m) => m.replace(/\\\//g, "/")))];
}

/** Port of dango's extractEpisodeHls: fetch an embed page, harvest every
 *  .m3u8 it references, then follow its nested iframe/script wrappers (up to
 *  six) doing the same — that is where streamwish/filemoon/ryderjet embeds
 *  hide the playable playlist.
 *
 *  Most of these hosts now gate the playlist behind inline JS (a plain GET
 *  sees nothing). When the first extraction comes back empty the embed path
 *  is switched off for half an hour — the lane stays fast and the APK picks
 *  those embeds up through the client WebView harvester instead. */
let embedPathBlockedUntil = 0;

async function fetchEmbedHls(url: string): Promise<string[]> {
  if (Date.now() < embedPathBlockedUntil) return [];
  const hls = new Set<string>();
  const first = await cfFetch(url, {
    headers: { "User-Agent": UA, Accept: "text/html,*/*", Referer: "https://animeya.cc/" },
    timeoutMs: 15000,
  });
  if (!first || first.status >= 400) return [];
  for (const u of extractM3u8FromText(first.body)) hls.add(u);
  if (!hls.size) {
    embedPathBlockedUntil = Date.now() + 30 * 60e3;
    return [];
  }
  // nested wrappers (iframe src / player "src=" redirects), one extra level
  const nested = [...first.body.matchAll(/(?:<iframe[^>]+src=|src:\s*)["']?(https?:\/\/[^"'\s<>]+)["']?/gi)]
    .map((m) => m[1])
    .filter((u) => !/\.(js|css|png|jpg|jpeg|svg|mp4)(\?|$)/i.test(u) && !u.includes("animeya.cc"))
    .slice(0, 6);
  for (const candidate of [...new Set(nested)]) {
    try {
      const page = await cfFetch(candidate, {
        headers: { "User-Agent": UA, Accept: "text/html,*/*", Referer: url },
        timeoutMs: 15000,
      });
      if (!page || page.status >= 400) continue;
      for (const u of extractM3u8FromText(page.body)) hls.add(u);
      if (hls.size >= 2) break; // one working playlist is enough — stay fast
    } catch {
      /* next wrapper */
    }
  }
  return [...hls];
}

/** NOTE: animeya's SharePoint "download.aspx?share=…" direct links resolve
 *  to myanime.sharepoint.com which is NXDOMAIN worldwide (dead tenant) —
 *  excluded so the lane never surfaces broken servers. */

async function tryFetchStream(slug: string, ep: number, mode: "sub" | "dub"): Promise<ResolvedServer[]> {
  const id = await episodeId(slug, ep);
  if (!id) return [];
  const input = encodeURIComponent(JSON.stringify({ 0: { json: id } }));
  const res = await cfFetch(`${BASE}/api/trpc/episode.getEpisodeFullById?batch=1&input=${input}`, {
    headers: { "User-Agent": UA, Accept: "application/json", Referer: `${BASE}/watch/${slug}` },
    timeoutMs: 20000,
    accept: "application/json",
  });
  if (!res || res.status >= 400) return [];
  const json = JSON.parse(res.body) as Array<{ result?: { data?: { json?: Record<string, unknown> } } }>;
  const episodeData = json?.[0]?.result?.data?.json;
  if (!episodeData) return [];
  const players = (episodeData.players || []) as Player[];
  const subtitles: Array<{ label: string; url: string }> = [];
  collectSubs(episodeData.subtitles, subtitles);
  collectSubs(episodeData.tracks, subtitles);
  for (const p of players) collectSubs(p.subtitles || p.tracks || p.captions, subtitles);
  const servers: ResolvedServer[] = [];
  // players are resolved in parallel with a budget — embed extraction costs
  // a page fetch per embed, so keep the lane under ~4s
  const wanted = players.filter((p) => {
    if (!p.url) return false;
    const subType = (p.subType || "").toUpperCase();
    const langue = (p.langue || "").toUpperCase();
    const isDub = subType === "DUB" || (subType === "NONE" && langue === "ENG");
    return (mode === "dub") === isDub;
  });
  await Promise.all(
    wanted.slice(0, 3).map(async (p) => {
      try {
        let playUrl: string | null = null;
        let type: "hls" | "mp4" = "mp4";
        if (p.type === "HLS" || p.url?.includes(".m3u8")) {
          playUrl = p.url as string;
          type = "hls";
        } else if (p.name === "Mp4") {
          const embedHtml = await cfFetch(p.url as string, {
            headers: { "User-Agent": UA, Accept: "text/html,*/*", Referer: `${BASE}/` },
            timeoutMs: 15000,
          });
          const hit = embedHtml?.body?.match(/src:\s*"(https:\/\/.*?\.mp4)"/);
          if (hit) playUrl = hit[1];
        } else if (p.type === "EMBED" || p.url?.includes("embed")) {
          // the modern lane: vidnest / streamwish / filemoon / ryderjet
          // embeds — harvest the playlist out of their wrappers
          const found = await fetchEmbedHls(p.url as string);
          if (found.length) {
            playUrl = found[0];
            type = "hls";
          }
        }
        if (!playUrl) return;
        servers.push({
          id: `animeya:${id}:${mode}:${servers.length}`,
          label: `Animeya ${p.quality || ""} ${mode === "dub" ? "Dub" : "Sub"}`.trim(),
          group: "Animeya",
          quality: p.quality || "auto",
          url: playUrl,
          type,
          audio: mode === "dub" ? "dub" : "sub",
          headers: { "User-Agent": UA, Referer: type === "hls" ? String(p.url || `${BASE}/`) : "https://www.mp4upload.com/" },
          subtitles: subtitles.length ? subtitles : undefined,
        });
      } catch {
        /* next player */
      }
    })
  );
  return servers;
}

export async function animeyaServers(titles: string[], episode: number, anilistId?: number): Promise<ResolvedServer[]> {
  const slug = await matchSlug(titles, anilistId);
  if (!slug) return [];
  const cacheKey = `animeya:${slug}:${episode}`;
  const cached = cacheGet2<ResolvedServer[]>(cacheKey);
  if (cached) return cached;
  try {
    const [sub, dub] = await Promise.all([
      tryFetchStream(slug, episode, "sub").catch(() => [] as ResolvedServer[]),
      tryFetchStream(slug, episode, "dub").catch(() => [] as ResolvedServer[]),
    ]);
    const servers = [...sub, ...dub];
    if (servers.length) cacheSet2(cacheKey, servers, 3 * 60e3);
    return servers;
  } catch {
    return [];
  }
}
