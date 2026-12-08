"use client";

/**
 * Manga multi-source client (Yomou parity):
 *  · source catalog (extensions) with install/pin/disable + language filters
 *  · browse / search / details / chapters / pages against /api/manga
 *  · "search everything at once" across the enabled sources, with the
 *    Alternatives pass that finds a missing title elsewhere
 *  · Cloudflare-challenge surfacing: a challenged source reports itself so
 *    the UI can offer the in-app solve
 */

import { packagedShell, SITE_ORIGIN, hardFetch } from "@/lib/shell";

export interface MangaSourceRow {
  id: string;
  name: string;
  engine: string;
  lang: string;
  language: string;
  icon: string;
  base: string;
  nsfw: boolean;
}

export interface MangaCard {
  id: string;
  title: string;
  cover: string;
  sourceId: string;
  author?: string;
  year?: number;
  rating?: number;
  status?: string;
  latestChapter?: string;
}

export interface MangaChapterRow {
  id: string;
  chapter: string;
  title?: string;
  language?: string;
  scanlator?: string;
  date?: string;
}

export interface MangaDetails extends MangaCard {
  description?: string;
  tags?: string[];
  chapters: MangaChapterRow[];
}

export interface MangaApiError extends Error {
  challenge?: boolean;
  challengeUrl?: string;
  source?: string;
}

/* ------------------------------ API plumbing ----------------------------- */

const FALLBACK_ORIGIN = SITE_ORIGIN;

let cachedOrigin: string | null = null;

/**
 * The deployed site origin — API routes live only there (static shells).
 *
 * CRITICAL (the "manga api 404" bug): the packaged shells run from a LOCAL
 * origin (https://localhost on Android, capacitor://localhost on iOS). The
 * old resolver checked the HOSTNAME first, so "localhost" matched inside the
 * shells too and every /api/manga call went to the WebView's local asset
 * server — which has no api/ routes and answers 404. The web build worked,
 * the app broke — exactly the screenshots. packagedShell() (shell.ts) knows
 * the local-origin patterns and must win over any hostname heuristic.
 */
function siteOrigin(): string {
  if (cachedOrigin) return cachedOrigin;
  if (typeof window === "undefined") return FALLBACK_ORIGIN;
  if (packagedShell()) {
    cachedOrigin = SITE_ORIGIN;
  } else {
    cachedOrigin = window.location.origin;
  }
  return cachedOrigin;
}

async function mangaApi<T>(action: string, params: Record<string, string>): Promise<T> {
  const qs = new URLSearchParams({ action, ...params });
  let lastStatus = 0;
  let lastJson: Record<string, unknown> = {};
  // one retry — transient platform 404/5xx hiccups killed otherwise-healthy
  // sources with "manga api 404" toasts. hardFetch rides the native SecureHttp
  // plugin (DoH-resolved) when the WebView fetch fails outright.
  for (let attempt = 0; attempt < 2; attempt++) {
    let res: Response;
    try {
      res = await hardFetch(`${siteOrigin()}/api/manga?${qs.toString()}`, { cache: "no-store" }, 20000);
    } catch {
      if (attempt === 0) { await new Promise((r) => setTimeout(r, 450)); continue; }
      throw new Error("network unavailable") as MangaApiError;
    }
    let json: Record<string, unknown> = {};
    try {
      json = (await res.json()) as Record<string, unknown>;
    } catch {
      json = {};
    }
    if (res.ok && json.ok !== false) return json as T;
    lastStatus = res.status;
    lastJson = json;
    // challenge answers must surface immediately (no retry)
    if (json.error === "cloudflare-challenge") break;
    if (attempt === 0) { await new Promise((r) => setTimeout(r, 450)); continue; }
  }
  const err = new Error(String(lastJson.error || lastJson.message || `manga api ${lastStatus}`)) as MangaApiError;
  if (lastJson.error === "cloudflare-challenge") {
    err.challenge = true;
    err.challengeUrl = String(lastJson.challengeUrl || "");
  }
  err.source = String(lastJson.source || params.source || "");
  throw err;
}

/* --------------------------- source bookkeeping --------------------------- */

export const DEFAULT_SOURCE = "mangadex:all";

export interface MangaSourceState {
  installed: string[];
  pinned: string[];
  disabled: string[];
  lang: string;
}

export function enabledSources(state: MangaSourceState, all: MangaSourceRow[], adult: boolean): MangaSourceRow[] {
  const pool = all.filter((s) => adult || !s.nsfw);
  const disabled = new Set(state.disabled);
  return pool.filter((s) => {
    if (disabled.has(s.id)) return false;
    if (state.installed.length === 0) return true; // default = whole catalog, MangaDex first
    return state.installed.includes(s.id);
  });
}

export function isSourceEnabled(state: MangaSourceState, id: string): boolean {
  if (state.disabled.includes(id)) return false;
  if (state.installed.length === 0) return true;
  return state.installed.includes(id);
}

/* ------------------------------- operations ------------------------------- */

/** Covers/pages come back as relative /api/manga-img urls — the deployed site
 *  serves them. Inside the packaged shells a relative path 404s (the shells
 *  have no api/), so every relay url is absolutized against the site origin. */
export function absolutize(url: string): string {
  if (!url || !url.startsWith("/")) return url;
  const base = typeof window === "undefined" ? FALLBACK_ORIGIN : siteOrigin();
  return `${base}${url}`;
}

/** Search-image and page relays: inside the packaged shells every relative
 *  /api/... URL is ALSO 404-prone (local asset server), so any img src that
 *  reaches the DOM must be absolutized the same way — mirrors absolutize(). */
export function absolutizeAll(urls: string[]): string[] {
  return urls.map(absolutize);
}

function absolutizeRows(rows: MangaCard[]): MangaCard[] {
  return rows.map((r) => (r.cover && r.cover.startsWith("/") ? { ...r, cover: absolutize(r.cover) } : r));
}

export async function fetchCatalog(adult: boolean): Promise<MangaSourceRow[]> {
  const res = await mangaApi<{ sources: MangaSourceRow[] }>("catalog", { adult: adult ? "1" : "0" });
  return res.sources;
}

export async function browseSource(source: string, order: "popular" | "latest" | "rating", page: number, adult: boolean): Promise<MangaCard[]> {
  const res = await mangaApi<{ rows: MangaCard[] }>("browse", {
    source,
    order,
    page: String(page),
    adult: adult ? "1" : "0",
  });
  return absolutizeRows(res.rows);
}

export async function searchSource(source: string, q: string, page: number, adult: boolean): Promise<MangaCard[]> {
  const res = await mangaApi<{ rows: MangaCard[] }>("search", { source, q, page: String(page), adult: adult ? "1" : "0" });
  return absolutizeRows(res.rows);
}

export async function fetchDetails(source: string, mangaId: string, adult: boolean): Promise<MangaDetails> {
  const res = await mangaApi<{ detail: MangaDetails }>("details", {
    source,
    manga: mangaId,
    adult: adult ? "1" : "0",
  });
  const detail = res.detail;
  return detail.cover && detail.cover.startsWith("/") ? { ...detail, cover: absolutize(detail.cover) } : detail;
}

export async function fetchChapters(source: string, mangaId: string, adult: boolean): Promise<MangaChapterRow[]> {
  const res = await mangaApi<{ chapters: MangaChapterRow[] }>("chapters", {
    source,
    manga: mangaId,
    adult: adult ? "1" : "0",
  });
  return res.chapters;
}

export async function fetchPages(source: string, chapterId: string, adult: boolean): Promise<string[]> {
  const res = await mangaApi<{ pages: string[] }>("pages", {
    source,
    chapter: chapterId,
    adult: adult ? "1" : "0",
  });
  return res.pages.map(absolutize);
}

export async function sourceHealth(source: string, adult: boolean): Promise<{ ok: boolean; ms: number }> {
  const t0 = performance.now();
  try {
    const res = await mangaApi<{ ok: boolean }>("health", { source, adult: adult ? "1" : "0" });
    return { ok: res.ok, ms: Math.round(performance.now() - t0) };
  } catch {
    return { ok: false, ms: Math.round(performance.now() - t0) };
  }
}

/** Search every enabled source in parallel, keep per-source failures. */
export async function searchAllSources(
  q: string,
  sources: MangaSourceRow[],
  page: number,
  adult: boolean,
): Promise<Array<{ source: MangaSourceRow; rows: MangaCard[]; error?: string; challenge?: boolean }>> {
  const jobs = sources.map(async (source) => {
    try {
      const rows = await searchSource(source.id, q, page, adult);
      return { source, rows };
    } catch (e) {
      const err = e as MangaApiError;
      return { source, rows: [], error: err.message, challenge: err.challenge };
    }
  });
  return Promise.all(jobs);
}

/**
 * Alternatives pass (Yomou parity): when a source misses a title, try the
 * other enabled sources and carry progress over by exact-title match.
 */
export async function findAlternatives(q: string, sources: MangaSourceRow[], adult: boolean, exclude?: string): Promise<Array<{ source: MangaSourceRow; row: MangaCard }>> {
  const results: Array<{ source: MangaSourceRow; row: MangaCard }> = [];
  const wanted = q.trim().toLowerCase();
  const jobs = sources
    .filter((s) => s.id !== exclude)
    .map(async (source) => {
      try {
        const rows = await searchSource(source.id, q, 1, adult);
        const hit = rows.find((r) => r.title.trim().toLowerCase() === wanted) || rows[0];
        if (hit) results.push({ source, row: hit });
      } catch {
        /* source failed — not an alternative */
      }
    });
  await Promise.all(jobs);
  return results.slice(0, 24);
}

/* ---------------------------- page prefetching ---------------------------- */

/** Warm the page images ahead of the reader (source urls go through the relay). */
export function preloadPages(pages: string[], from: number, count = 6): void {
  for (let i = from; i < Math.min(pages.length, from + count); i++) {
    const img = new Image();
    img.src = pages[i];
  }
}

/** Settings → source state. */
export function mangaSourceStateFrom(settings: { mangaSourcesInstalled: string[]; mangaSourcesPinned: string[]; mangaSourcesDisabled: string[]; mangaLangFilter: string }): MangaSourceState {
  return {
    installed: settings.mangaSourcesInstalled || [],
    pinned: settings.mangaSourcesPinned || [],
    disabled: settings.mangaSourcesDisabled || [],
    lang: settings.mangaLangFilter || "all",
  };
}

/** Language chips for the catalog filter (Yomou: many languages). */
export const MANGA_LANGS: Array<{ code: string; label: string }> = [
  { code: "all", label: "All languages" },
  { code: "en", label: "English" },
  { code: "ja", label: "日本語" },
  { code: "ko", label: "한국어" },
  { code: "zh", label: "中文" },
  { code: "es", label: "Español" },
  { code: "fr", label: "Français" },
  { code: "pt", label: "Português" },
  { code: "pt-br", label: "Português (BR)" },
  { code: "ru", label: "Русский" },
  { code: "ar", label: "العربية" },
  { code: "it", label: "Italiano" },
  { code: "de", label: "Deutsch" },
  { code: "tr", label: "Türkçe" },
  { code: "id", label: "Indonesia" },
  { code: "vi", label: "Tiếng Việt" },
  { code: "th", label: "ไทย" },
  { code: "pl", label: "Polski" },
  { code: "nl", label: "Nederlands" },
  { code: "hi", label: "हिन्दी" },
];
