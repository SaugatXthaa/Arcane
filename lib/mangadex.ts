/**
 * MangaDex manga + manhwa source — integrated from the RE:OTAKU source module
 * (sources/mangadex/mangadex.js, official public REST API only, no scraping).
 * Browser calls ride the same-origin /api/mangadex relay (MangaDex's API does
 * not emit CORS headers). Covers and reader pages load directly from
 * uploads.mangadex.org / at-home servers as plain <img> sources.
 */
import type { UI_LANGUAGE } from "./types";
import { mangaLangsFor } from "./i18n";
import { apiBase } from "./shell";

export interface MangaItem {
  id: string;
  title: string;
  cover: string | null;
  year?: number | null;
  al?: number | null; // AniList id when linked
  description?: string;
  tags?: string[];
  followed?: number;
  rating?: number | null;
  languages?: string[];
  latestChapterAt?: string | null;
}

export interface MangaChapter {
  id: string;
  chapter: string;
  title: string;
  language: string;
  scanlator?: string;
  external?: string;
  pages?: number;
  updatedAt?: string;
}

const RELAY = `${apiBase()}/api/mangadex`;
const cache = new Map<string, { at: number; data: unknown }>();
const TTL = 10 * 60e3;

async function get<T>(path: string): Promise<T> {
  const hit = cache.get(path);
  if (hit && Date.now() - hit.at < TTL) return hit.data as T;
  const res = await fetch(`${RELAY}${path}`, { signal: AbortSignal.timeout(20000) });
  if (!res.ok) throw new Error(`MangaDex ${res.status}`);
  const json = (await res.json()) as T;
  cache.set(path, { at: Date.now(), data: json });
  return json;
}

interface MdManga {
  id: string;
  attributes: {
    title: Record<string, string>;
    altTitles: Array<Record<string, string>>;
    description: Record<string, string>;
    year: number | null;
    tags?: Array<{ attributes?: { name?: Record<string, string> } }>;
    links?: Record<string, string>;
    followedCount?: number;
    rating?: { bayesian?: number; mean?: number };
    latestUploadedChapter?: string;
    availableTranslatedLanguages?: string[];
    originalLanguage?: string;
  };
  relationships: Array<{ type: string; attributes?: { fileName?: string } }>;
}

const titleOf = (m: MdManga): string =>
  m.attributes.title.en || Object.values(m.attributes.title)[0] || m.attributes.altTitles.map((t) => Object.values(t)[0])[0] || "Untitled";

const descOf = (m: MdManga): string =>
  m.attributes.description?.en || Object.values(m.attributes.description || {})[0] || "";

const coverOf = (m: MdManga): string | null => {
  const c = (m.relationships || []).find((x) => x.type === "cover_art");
  if (!c?.attributes?.fileName) return null;
  return imgRelay(`https://uploads.mangadex.org/covers/${m.id}/${c.attributes.fileName}.512.jpg`);
};

/** Route MangaDex CDN images through our relay (some networks cannot reach
 *  the CDNs directly; the relay enforces the source module's host allowlist).
 *  In the packaged shells the relay lives on the deployed site origin — a
 *  relative /api/mangadex-img path would 404 there and covers/reader pages
 *  would render empty. */
export function imgRelay(url: string): string {
  try {
    const u = new URL(url);
    if (!u.hostname.endsWith("mangadex.org") && !u.hostname.endsWith("mangadex.network")) return url;
    // browser-safe base64url (Buffer does not exist client-side)
    const bytes = new TextEncoder().encode(url);
    let bin = "";
    bytes.forEach((b) => (bin += String.fromCharCode(b)));
    const b64 = btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
    return `${apiBase()}/api/mangadex-img?u=${b64}`;
  } catch {
    return url;
  }
}

function normalize(m: MdManga): MangaItem {
  return {
    id: m.id,
    title: titleOf(m),
    cover: coverOf(m),
    year: m.attributes.year,
    al: m.attributes.links?.al ? Number(m.attributes.links.al) : null,
    description: descOf(m),
    tags: (m.attributes.tags || []).map((t) => t.attributes?.name?.en || "").filter(Boolean).slice(0, 6),
    followed: m.attributes.followedCount || 0,
    rating: m.attributes.rating?.bayesian ?? m.attributes.rating?.mean ?? null,
    languages: m.attributes.availableTranslatedLanguages || [],
    latestChapterAt: m.attributes.latestUploadedChapter || null,
  };
}

const RATING = "&contentRating[]=safe&contentRating[]=suggestive";

/** Browse rows: popular / latest / top-rated, manga or manhwa (origin).
 *  `offset` pages deeper into the catalog (Load more). */
export async function browseManga(order: "followedCount" | "latestUploadedChapter" | "rating", kind: "all" | "jp" | "kr", lang: UI_LANGUAGE, limit = 24, offset = 0): Promise<MangaItem[]> {
  const langs = mangaLangsFor(lang);
  const langQ = langs.map((l) => `&availableTranslatedLanguage[]=${l}`).join("");
  const origin = kind === "jp" ? "&originalLanguage[]=ja" : kind === "kr" ? "&originalLanguage[]=ko" : "";
  const key = `browse:${order}:${kind}:${lang}:${offset}`;
  const j = await get<{ data: MdManga[] }>(`/manga?limit=${limit}&offset=${offset}&order[${order}]=desc&hasAvailableChapters=true&includes[]=cover_art${RATING}${langQ}${origin}`);
  return j.data.map(normalize);
}

/** Scoped search for the results page: kind filters manga (ja) vs manhwa
 *  (ko), order supports relevance + the browse orders, offset pages deeper. */
export async function searchMangaEx(
  query: string,
  lang: UI_LANGUAGE,
  opts?: { kind?: "all" | "jp" | "kr"; order?: "relevance" | "followedCount" | "latestUploadedChapter" | "rating"; limit?: number; offset?: number }
): Promise<MangaItem[]> {
  if (!query.trim()) return [];
  const langs = mangaLangsFor(lang);
  const langQ = langs.map((l) => `&availableTranslatedLanguage[]=${l}`).join("");
  const origin = opts?.kind === "jp" ? "&originalLanguage[]=ja" : opts?.kind === "kr" ? "&originalLanguage[]=ko" : "";
  const order = opts?.order && opts.order !== "relevance" ? `&order[${opts.order}]=desc` : "&order[relevance]=desc";
  const j = await get<{ data: MdManga[] }>(`/manga?title=${encodeURIComponent(query)}&limit=${opts?.limit ?? 24}&offset=${opts?.offset ?? 0}&hasAvailableChapters=true&includes[]=cover_art${order}${RATING}${langQ}${origin}`);
  return j.data.map(normalize);
}

export async function searchManga(query: string, lang: UI_LANGUAGE, limit = 24): Promise<MangaItem[]> {
  if (!query.trim()) return [];
  const langs = mangaLangsFor(lang);
  const langQ = langs.map((l) => `&availableTranslatedLanguage[]=${l}`).join("");
  const j = await get<{ data: MdManga[] }>(`/manga?title=${encodeURIComponent(query)}&limit=${limit}&includes[]=cover_art&order[relevance]=desc${RATING}${langQ}`);
  return j.data.map(normalize);
}

export async function getManga(id: string): Promise<MangaItem> {
  const j = await get<{ data: MdManga[] }>(`/manga?ids[]=${encodeURIComponent(id)}&limit=1&includes[]=cover_art${RATING}`);
  if (!j.data?.length) throw new Error("Manga not found");
  const n = normalize(j.data[0]);
  return { ...n, description: j.data[0].attributes.description?.en || Object.values(j.data[0].attributes.description || {})[0] || "" };
}

const READ_LANGS = ["en", "es-la", "es", "pt-br", "fr", "it", "de", "ja"];

/** All readable chapters for one manga (paginated feed, deduped, ordered).
 *  Falls back to EVERY translated language when the user's preferred
 *  languages have no chapters — that is why some titles used to show
 *  "Chapters (0) / No results". The feed fetch retries once per page so a
 *  single MangaDex hiccup no longer blanks the whole chapter list. */
export async function getChapters(id: string, lang: UI_LANGUAGE): Promise<MangaChapter[]> {
  const wanted = mangaLangsFor(lang).filter((l) => READ_LANGS.includes(l));
  const languages = wanted.length ? wanted : ["en"];
  const primary = await getChaptersInLangs(id, languages);
  if (primary.length) return primary;
  // preferred languages empty → ALL translated languages (any scanlation)
  const fallback = await getChaptersInLangs(id, []);
  return fallback;
}

async function getChaptersInLangs(id: string, codes: string[]): Promise<MangaChapter[]> {
  // MangaDex CAPS the feed endpoint at limit=100 — asking 500 answers HTTP
  // 400 and the whole chapter list collapsed to zero (the "random 112, 115
  // only" report). Walk pages of 100 up to 2000 chapters.
  const size = 100;
  const offsetCap = 20000;
  const page = (offset: number): Promise<{ data: MdMangaChapter[]; total: number }> => {
    const langs = codes.map((l) => `&translatedLanguage[]=${l}`).join("");
    return get<{ data: MdMangaChapter[]; total: number }>(
      `/manga/${encodeURIComponent(id)}/feed?limit=${size}&offset=${offset}&order[chapter]=asc&includes[]=scanlation_group${langs}${RATING}`
    );
  };
  const pageWithRetry = async (offset: number): Promise<{ data: MdMangaChapter[]; total: number } | null> => {
    try {
      return await page(offset);
    } catch {
      await new Promise((r) => setTimeout(r, 600));
      try {
        return await page(offset);
      } catch {
        return null;
      }
    }
  };
  const first = await pageWithRetry(0);
  if (!first) return [];
  const rows: MdMangaChapter[] = [...first.data];
  const total = Math.min(first.total, offsetCap);
  for (let offset = size; offset < total; offset += size) {
    const next = await pageWithRetry(offset);
    if (!next) break;
    rows.push(...next.data);
  }
  const seen = new Map<string, MdMangaChapter>();
  for (const c of rows) if (!seen.has(c.id)) seen.set(c.id, c);
  const all = Array.from(seen.values()).filter((c) => c.attributes.externalUrl || (c.attributes.pages || 0) > 0);
  // DEDUPE per chapter NUMBER: MangaDex carries the same chapter in many
  // scanlation groups — one row per number keeps the list readable and the
  // reader resume stable. Prefer the row with the most pages.
  const byNumber = new Map<string, MdMangaChapter>();
  for (const c of all) {
    const num = c.attributes.chapter || `raw-${c.id}`;
    const cur = byNumber.get(num);
    if (!cur || (c.attributes.pages || 0) > (cur.attributes.pages || 0)) byNumber.set(num, c);
  }
  return Array.from(byNumber.values())
    .sort((a, b) => (parseFloat(a.attributes.chapter || "0") || 0) - (parseFloat(b.attributes.chapter || "0") || 0))
    .map((c, index) => ({
      id: c.id,
      chapter: c.attributes.chapter ?? "",
      title: c.attributes.title || "",
      language: c.attributes.translatedLanguage,
      scanlator: (c.relationships || []).find((r) => r.type === "scanlation_group")?.attributes?.name,
      external: c.attributes.externalUrl || undefined,
      pages: c.attributes.pages,
      updatedAt: c.attributes.publishAt || c.attributes.updatedAt,
      index,
    }));
}

interface MdMangaChapter {
  id: string;
  attributes: {
    chapter: string | null;
    title: string | null;
    translatedLanguage: string;
    externalUrl?: string | null;
    pages?: number;
    publishAt?: string;
    updatedAt?: string;
  };
  relationships: Array<{ type: string; attributes?: { name?: string } }>;
}

/** Reader page image urls for one chapter (MangaDex @home CDN). */
export async function getChapterPages(chapterId: string): Promise<string[]> {
  const j = await get<{ chapter: { data: string[]; hash: string }; baseUrl: string }>(`/at-home/server/${chapterId}`);
  return (j.chapter.data || []).map((f) => imgRelay(`${j.baseUrl}/data/${j.chapter.hash}/${f}`));
}
