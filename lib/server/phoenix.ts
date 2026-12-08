/**
 * PhoeniX lane (user's own ignatiusphoenix addon) — server-side port of the
 * client resolver in lib/streams.ts with three critical fixes:
 *
 *  1. The AniList → provider-id mapping is resolved through BOTH the IMDb
 *     and the TMDB id paths IN PARALLEL (some providers only index TMDB ids —
 *     e.g. "Hunter x Hunter" resolves empty on tt4369928 but instantly on
 *     tmdb:14209 — and vice versa). The old client code preferred the IMDb
 *     path and often came back with zero streams.
 *  2. All addon bases (same-origin integrated addon + remote Render lane) are
 *     raced in parallel instead of sequentially.
 *  3. ANIME-SOURCES-ONLY: the addon ships 85 providers of which many are
 *     movie/TV scrapers (UHDMovies, BollyFlix, HDHub4u, …). ARCANE queries the
 *     addon with a `source_<id>=on` whitelist so ONLY the addon's
 *     anime-classified providers run, and every returned stream is filtered
 *     again by provider label. The list is the addon's own classification
 *     (/sources.json animeOnly flag + Anime tag), cached 24h, with a baked-in
 *     fallback so the lane works even when /sources.json is unreachable.
 *
 * The TMDB API key is the user's own, sourced from the PhoeniX repo and
 * permanently integrated (matches the addon's start.sh env).
 */

import { cacheGet2, cacheSet2, fetchJson, UA, type ResolvedServer } from "./util";

export const TMDB_KEY = "439c478a771f35c05022f9feabcca01c";
export const REMOTE_PHOENIX = "https://ignatiusphoenix-7u20.onrender.com";

/**
 * The integrated addon's internal listener (same container, spawned by the
 * production server). Calling it directly skips the public edge entirely —
 * no WAF, no multi-hop XFF, no shared rate-limit bucket — and its returned
 * self-hosted URLs are relativized by toResolved() so they still resolve
 * against the public site for users.
 */
export function addonInternalOrigin(): string {
  return process.env.ADDON_INTERNAL_ORIGIN || `http://127.0.0.1:${process.env.ADDON_PORT || 3010}`;
}

/* ------------------------------------------------------------------ */
/* Anime-sources-only whitelist (the addon's own classification)        */
/* ------------------------------------------------------------------ */

/** Baked-in fallback: the addon's anime-classified provider ids. */
const ANIME_SOURCE_IDS_FALLBACK = [
  "animeflix", "anikoto", "anikage", "2dhive", "anidoor", "animegg", "hianime",
  "animekai", "animesdigital", "itachi", "anikototv", "animotvslash", "allwish",
  "animesuge", "nikastream", "anichan", "animo", "anipm", "animecube",
  "gogoanime", "anivibe", "cinelite", "nekowatch", "gotaku", "animesalt",
  "toonworld4all", "antarctica", "streamxtv", "cinejoyaio", "dexter", "vivarium",
  "kadar", "atlantic", "vidora", "castle", "anisnatch", "vidbolt", "framextv",
  "onetouchtv", "rivestream", "tenies",
];

interface SourceMeta {
  id: string;
  label: string;
  animeOnly?: boolean;
  tags?: string[];
}

let animeMetaCache: { ids: Set<string>; labels: Set<string>; at: number } | null = null;
const normLabel = (s: string) => (s || "").toLowerCase().replace(/[^a-z0-9]/g, "");

/** Anime provider ids + display labels, from the addon's own /sources.json. */
export async function animeSourceMeta(origin: string): Promise<{ ids: Set<string>; labels: Set<string> }> {
  if (animeMetaCache && Date.now() - animeMetaCache.at < 24 * 60 * 60e3) {
    return { ids: animeMetaCache.ids, labels: animeMetaCache.labels };
  }
  let ids = new Set(ANIME_SOURCE_IDS_FALLBACK);
  let labels = new Set(ANIME_SOURCE_IDS_FALLBACK.map((i) => i));
  try {
    const res = await fetch(`${origin}/sources.json`, { signal: AbortSignal.timeout(12000), cache: "no-store", headers: { "User-Agent": UA } });
    if (res.ok) {
      const list = (await res.json()) as SourceMeta[];
      const anime = list.filter((s) => s.animeOnly || (s.tags || []).includes("Anime"));
      if (anime.length) {
        ids = new Set(anime.map((s) => s.id));
        labels = new Set(anime.flatMap((s) => [normLabel(s.label), normLabel(s.id)]));
      }
    }
  } catch {
    /* fall back to the baked-in list */
  }
  if (!labels.size) labels = new Set(ids);
  animeMetaCache = { ids, labels, at: Date.now() };
  return { ids, labels };
}

/** `?source_<id>=on` query so the addon resolves ANIME providers only. */
export async function animeWhitelistQuery(origin: string): Promise<string> {
  const { ids } = await animeSourceMeta(origin);
  return Array.from(ids).map((id) => `source_${id}=on`).join("&");
}

/** True when a resolved stream comes from one of the addon's anime providers. */
export function isAnimeProviderStream(name: string, labels: Set<string>): boolean {
  const raw = shortProvider(name);
  // first token before the detail separator is the provider label
  const head = raw.split(/[·|\-–—]/)[0] || raw;
  const n = normLabel(head);
  if (!n) return false;
  for (const l of labels) {
    if (!l) continue;
    if (n === l || n.startsWith(l) || l.startsWith(n)) return true;
  }
  return false;
}

export interface StremioStream {
  name?: string;
  title?: string;
  description?: string;
  url?: string;
}

export interface PhoenixMeta {
  id: number;
  idMal: number | null;
  format: string | null;
  title: { romaji: string; english: string | null; native?: string | null };
  seasonYear: number | null;
}

interface FribbEntry {
  type?: string;
  anilist_id?: number;
  imdb_id?: string[];
  themoviedb_id?: { tv?: number; movie?: number };
  mal_id?: number;
  season?: { tvdb?: number; tmdb?: number };
}

let fribbIndex: Map<number, FribbEntry> | null = null;
const FRIBB_URL = "https://raw.githubusercontent.com/Fribb/anime-lists/master/anime-list-mini.json";

async function fribbEntryFor(anilistId: number): Promise<FribbEntry | null> {
  if (!fribbIndex) {
    const cached = cacheGet2<FribbEntry[]>("fribb:mini");
    if (cached?.length) {
      fribbIndex = new Map(cached.filter((e) => e.anilist_id !== undefined).map((e) => [e.anilist_id as number, e]));
    } else {
      try {
        const res = await fetch(FRIBB_URL, { signal: AbortSignal.timeout(20000), cache: "no-store" });
        if (!res.ok) return null;
        const list = (await res.json()) as FribbEntry[];
        fribbIndex = new Map(list.filter((e) => e.anilist_id !== undefined).map((e) => [e.anilist_id as number, e]));
        cacheSet2("fribb:mini", list, 7 * 24 * 60 * 60e3);
      } catch {
        return null;
      }
    }
  }
  return fribbIndex.get(anilistId) || null;
}

const normTitle = (s: string) => (s || "").toLowerCase().replace(/[^a-z0-9]/g, "");

interface TmdbResult {
  id: number;
  name?: string;
  title?: string;
  first_air_date?: string;
  release_date?: string;
}

async function tmdbSearch(kind: "tv" | "movie", query: string): Promise<TmdbResult[]> {
  const key = `tmdb:s:${kind}:${normTitle(query)}`;
  const cached = cacheGet2<TmdbResult[]>(key);
  if (cached) return cached;
  try {
    const data = await fetchJson<{ results?: TmdbResult[] }>(
      `https://api.themoviedb.org/3/search/${kind}?query=${encodeURIComponent(query)}&api_key=${TMDB_KEY}`,
      { headers: { "User-Agent": UA }, timeoutMs: 12000 }
    );
    const results = (data.results || []).slice(0, 8);
    cacheSet2(key, results, 7 * 24 * 60 * 60e3);
    return results;
  } catch {
    return [];
  }
}

interface TmdbShow {
  first_air_date?: string;
  seasons?: Array<{ season_number: number; episode_count: number; air_date: string | null }>;
}

async function tmdbShow(id: number): Promise<TmdbShow | null> {
  const key = `tmdb:tv:${id}`;
  const cached = cacheGet2<TmdbShow>(key);
  if (cached) return cached;
  try {
    const data = await fetchJson<TmdbShow>(`https://api.themoviedb.org/3/tv/${id}?api_key=${TMDB_KEY}`, {
      headers: { "User-Agent": UA },
      timeoutMs: 12000,
    });
    cacheSet2(key, data, 7 * 24 * 60 * 60e3);
    return data;
  } catch {
    return null;
  }
}

/** Resolve a title the mapping datasets miss via TMDB search + season logic. */
async function tmdbTitlePath(media: PhoenixMeta, ep: number): Promise<string | null> {
  const isMovie = media.format === "MOVIE";
  const year = media.seasonYear || 0;
  const titles = Array.from(new Set([media.title.english, media.title.romaji, media.title.native].filter(Boolean) as string[]));
  for (const t of titles) {
    const results = await tmdbSearch(isMovie ? "movie" : "tv", t);
    if (!results.length) continue;
    const nt = normTitle(t);
    const ntless = normTitle(t.replace(/\s*(?:\bseason\b|\bs\b)\s*\d+\s*$/i, ""));
    const scored = results
      .map((r) => {
        const n = normTitle(String(r.name || r.title || ""));
        let score = 0;
        if (nt && n === nt) score = 3;
        else if (ntless && n === ntless) score = 2.5;
        else if (nt && (n.startsWith(nt) || nt.startsWith(n))) score = 2;
        else if (n.includes(nt) || nt.includes(n)) score = 1;
        const y = Number((r.first_air_date || r.release_date || "").slice(0, 4)) || 0;
        if (score > 0 && y && year) score += Math.max(0, 0.5 - Math.min(0.4, Math.abs(y - year) / 10));
        return { r, score };
      })
      .sort((a, b) => b.score - a.score);
    const best = scored[0];
    if (!best || best.score <= 0) continue;
    if (isMovie) return `movie/tmdb:${best.r.id}`;
    const show = await tmdbShow(best.r.id);
    if (!show) continue;
    const seasons = (show.seasons || []).filter((s) => (s.season_number || 0) > 0);
    const yearMatch = seasons.filter((s) => s.air_date && Number(s.air_date.slice(0, 4)) === year && (s.episode_count || 0) >= ep);
    if (yearMatch.length) return `series/tmdb:${best.r.id}:${yearMatch[yearMatch.length - 1].season_number}:${ep}`;
    return `series/tmdb:${best.r.id}:1:${ep}`;
  }
  return null;
}

/**
 * All candidate Stremio paths for one episode — imdb and tmdb variants are
 * both returned and raced in parallel by the caller.
 */
export async function phoenixPaths(media: PhoenixMeta, ep: number): Promise<string[]> {
  const cacheKey = `phx:paths:${media.id}:${ep}`;
  const cached = cacheGet2<string[]>(cacheKey);
  if (cached) return cached;
  const paths: string[] = [];
  const entry = await fribbEntryFor(media.id);
  const isMovie = media.format === "MOVIE";
  if (entry) {
    const imdb = entry.imdb_id?.[0];
    const tmdb = isMovie ? entry.themoviedb_id?.movie : entry.themoviedb_id?.tv;
    const season = entry.season?.tmdb || entry.season?.tvdb || 1;
    if (tmdb) paths.push(isMovie ? `movie/tmdb:${tmdb}` : `series/tmdb:${tmdb}:${season}:${ep}`);
    if (imdb) paths.push(isMovie ? `movie/${imdb}` : `series/${imdb}:${season}:${ep}`);
  }
  if (!paths.length) {
    const p = await tmdbTitlePath(media, ep);
    if (p) paths.push(p);
  }
  if (paths.length) cacheSet2(cacheKey, paths, 24 * 60 * 60e3);
  return paths;
}

function parseQuality(text: string): string {
  const m = text.match(/(\d{3,4})\s*p\b/i);
  if (m) return `${m[1]}p`;
  if (/4k|2160/i.test(text)) return "2160p";
  return "auto";
}

function shortProvider(name: string | undefined): string {
  let s = (name || "")
    .replace(/[\u{1F000}-\u{1FAFF}\u{2190}-\u{2BFF}\u{FE0F}\u{200D}]/gu, "")
    .replace(/\s+/g, " ")
    .trim();
  s = s
    .replace(/[·|\-–—]\s*PhoeniX.*$/i, "")
    .replace(/\bPhoeniX\b/gi, "")
    .replace(/[·|\-–—]+\s*$/, "")
    .trim();
  return s || "PhoeniX";
}

export interface PhoenixLaneResult {
  servers: ResolvedServer[];
  base: string;
}

/** Fetch one base for one path (anime-sources whitelist). Never throws. */
export async function phoenixFetch(base: string, pathSeg: string, timeoutMs: number, whitelist = ""): Promise<StremioStream[]> {
  const qs = whitelist ? `?${whitelist}` : "";
  // one polite retry when the addon's rate limiter answers 429 (shared
  // bucket for server-side self-calls) — the second attempt rides the
  // addon's own per-series cache and answers instantly
  for (let attempt = 0; attempt < 2; attempt++) {
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), timeoutMs);
    try {
      const res = await fetch(`${base}/stream/${pathSeg}.json${qs}`, { signal: ctrl.signal, cache: "no-store", headers: { "User-Agent": UA } });
      if (res.status === 429 && attempt === 0) {
        clearTimeout(t);
        await new Promise((r) => setTimeout(r, 1600));
        continue;
      }
      if (!res.ok) return [];
      const data = (await res.json()) as { streams?: StremioStream[] };
      return data.streams || [];
    } catch {
      return [];
    } finally {
      clearTimeout(t);
    }
  }
  return [];
}

/**
 * Self-hosted addon routes (range-proxy / proxy / subtitle-file on our own
 * deployment) are returned as RELATIVE paths so they always resolve against
 * whichever origin the user is browsing — never against an internal
 * function hostname that the user's device cannot reach.
 */
function selfHostedPath(url: string): string | null {
  if (url.startsWith("/")) return url;
  try {
    const u = new URL(url);
    const self =
      /^(127\.0\.0\.1|localhost|\[::1\])$/.test(u.hostname) ||
      u.hostname.endsWith(".fcapp.run") ||
      u.hostname.endsWith(".zai-ai.site") ||
      u.hostname === "anime-app-l6v5.zai-ai.site";
    if (self && /^\/(range-proxy|proxy|subtitle-file|dl|extract|gotaku)\b/.test(u.pathname)) {
      return `${u.pathname}${u.search}`;
    }
  } catch {
    /* not a URL — keep as-is */
  }
  return null;
}

/** Convert a Stremio stream into our unified server shape. */
export function toResolved(s: StremioStream, idx: number, base: string): ResolvedServer | null {
  if (!s.url) return null;
  let url = s.url;
  // addon-relative routes stay same-origin (works on web and via SITE_ORIGIN relay in shells)
  if (!url.startsWith("http") && !url.startsWith("/")) url = `${base}/${url}`;
  const rel = selfHostedPath(url);
  if (rel) url = rel;
  const raw = shortProvider(s.name);
  const quality = parseQuality(`${raw} ${s.title || ""} ${s.description || ""}`);
  const provider = raw.replace(/\s*(?:[·|\-–—]\s*)?\b(?:4k|\d{3,4}p)\b\s*$/i, "").replace(/[·|\-–—]+\s*$/, "").trim() || "PhoeniX";
  let probe = url;
  if (probe.includes("/proxy?")) {
    try {
      probe = decodeURIComponent((probe.split("url=")[1] || "").split("&")[0]);
    } catch {
      /* keep raw */
    }
  }
  const type: "hls" | "mp4" = probe.includes(".m3u8") || probe.includes("/hls") ? "hls" : "mp4";
  return {
    id: `phx:${idx}#${url.slice(-24)}`,
    label: `${provider}${quality !== "auto" ? ` ${quality}` : ""}`,
    group: "PhoeniX",
    quality,
    url,
    type,
  };
}
