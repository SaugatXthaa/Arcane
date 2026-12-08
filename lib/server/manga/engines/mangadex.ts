/**
 * MangaDex engine — the ARCANE original driver, kept as the flagship source of
 * the multi-source catalog. Calls api.mangadex.org directly (uploads served
 * through /api/manga-img).
 */
import {
  imgWrap, EngineError, type EngineContext, type MangaCard, type MangaChapterRow, type MangaDetails, type MangaEngine,
} from "./base";

const API = "https://api.mangadex.org";

interface MdManga {
  id: string;
  attributes: {
    title: Record<string, string>;
    altTitles: Array<Record<string, string>>;
    description: Record<string, string>;
    year: number | null;
    tags?: Array<{ attributes?: { name?: Record<string, string> } }>;
    followedCount?: number;
    latestUploadedChapter?: string;
    status?: string;
    links?: Record<string, string>;
    rating?: { bayesian?: number; mean?: number };
    availableTranslatedLanguages?: string[];
  };
  relationships?: Array<{ type: string; attributes?: Record<string, unknown> }>;
}

async function mdGet<T>(path: string): Promise<T | null> {
  try {
    const full = path.startsWith("http") ? path : `${API}${path}`;
    const res = await fetch(full, {
      headers: { Accept: "application/json", "User-Agent": "ARCANE/3.12 (web)" },
      signal: AbortSignal.timeout(15000),
    });
    if (!res.ok) return null;
    return (await res.json()) as T;
  } catch (e) {
    console.error("mdGet failed:", e);
    return null;
  }
}

/** mdGet + status so the reader can tell a rotated chapter (404) apart from
 *  a hiccup (429/5xx/network). Chapter pages retry once on transient errors. */
async function mdGetStatus<T>(path: string): Promise<{ status: number; data: T | null }> {
  for (let attempt = 0; attempt < 2; attempt++) {
    try {
      const full = path.startsWith("http") ? path : `${API}${path}`;
      const res = await fetch(full, {
        headers: { Accept: "application/json", "User-Agent": "ARCANE/3.12 (web)" },
        signal: AbortSignal.timeout(15000),
      });
      if (res.ok) return { status: 200, data: (await res.json()) as T };
      // 404 = the report says the chapter is really gone — do not retry it;
      // 429/5xx = transient — wait briefly and try once more
      if (res.status === 404) return { status: 404, data: null };
    } catch {
      /* network race — retry once below */
    }
    if (attempt === 0) await new Promise((r) => setTimeout(r, 500));
  }
  return { status: 0, data: null };
}

function titleOf(m: MdManga): string {
  const a = m.attributes;
  return (a.title?.en || Object.values(a.title || {})[0] || a.altTitles?.find((t) => t.en)?.en || m.id).trim();
}

function coverOf(m: MdManga): string {
  const file = m.relationships?.find((r) => r.type === "cover_art")?.attributes?.fileName as string | undefined;
  return file ? imgWrap(`https://uploads.mangadex.org/covers/${m.id}/${file}.512.jpg`) : "";
}

function descOf(m: MdManga): string {
  const d = m.attributes.description || {};
  return (d.en || Object.values(d)[0] || "").replace(/\s+/g, " ").trim();
}

const RATING = "&contentRating[]=safe&contentRating[]=suggestive";

export const mangadexEngine: MangaEngine = {
  async browse(ctx, order, page) {
    const off = (Math.max(1, page) - 1) * 24;
    const ob = order === "latest" ? "latestUploadedChapter" : order === "rating" ? "rating" : "followedCount";
    const url = `${API}/manga?limit=24&offset=${off}&order[${ob}]=desc&includes[]=cover_art${RATING}`;
    const data = await mdGet<{ data: MdManga[] }>(url);
    return (data?.data || []).map((m) => ({
      id: m.id,
      title: titleOf(m),
      cover: coverOf(m),
      sourceId: ctx.src.id,
      year: m.attributes.year ?? undefined,
      rating: m.attributes.rating?.bayesian ?? m.attributes.rating?.mean ?? undefined,
      status: m.attributes.status,
    }));
  },
  async search(ctx, q, page) {
    const off = (Math.max(1, page) - 1) * 24;
    const data = await mdGet<{ data: MdManga[] }>(`${API}/manga?limit=24&offset=${off}&title=${encodeURIComponent(q)}&includes[]=cover_art${RATING}`);
    return (data?.data || []).map((m) => ({
      id: m.id,
      title: titleOf(m),
      cover: coverOf(m),
      sourceId: ctx.src.id,
      year: m.attributes.year ?? undefined,
      rating: m.attributes.rating?.bayesian ?? m.attributes.rating?.mean ?? undefined,
    }));
  },
  async details(ctx, mangaId) {
    const data = await mdGet<{ data: MdManga }>(`${API}/manga/${mangaId}?includes[]=cover_art`);
    if (!data?.data) throw new Error("MangaDex: manga not found");
    const m = data.data;
    const chapters = await mangadexEngine.chapters(ctx, mangaId);
    return {
      id: mangaId,
      title: titleOf(m),
      cover: coverOf(m),
      sourceId: ctx.src.id,
      description: descOf(m),
      tags: (m.attributes.tags || []).map((t) => t.attributes?.name?.en || "").filter(Boolean).slice(0, 10),
      status: m.attributes.status,
      year: m.attributes.year ?? undefined,
      chapters,
    };
  },
  async chapters(ctx, mangaId) {
    // No translatedLanguage filter — ANY scanlation language counts (the
    // fixed list used to hide 25+ readable chapters, e.g. ka/he uploads).
    //
    // FULL-LIST PAGINATION (the "random 112, 115 only" bug): the old call
    // asked limit=500, but the MangaDex feed endpoint caps limit at 100 and
    // answers HTTP 400 above that — mdGet returned null and every MangaDex
    // manga collapsed to ZERO chapters. Walk the feed page by page
    // (ascending chapter order so idx+1 is really the next chapter) until
    // `total` is covered, capped at 2000 rows / 20 requests to bound latency.
    const rows: MangaChapterRow[] = [];
    const LIMIT = 100;
    const MAX_ROWS = 2000;
    let offset = 0;
    for (let page = 0; page < 20; page++) {
      const data = await mdGet<{ total?: number; data: Array<Record<string, unknown>> }>(
        `${API}/manga/${mangaId}/feed?limit=${LIMIT}&offset=${offset}&order[chapter]=asc&includes[]=scanlation_group&contentRating[]=safe&contentRating[]=suggestive&contentRating[]=erotica`
      );
      const batch = data?.data || [];
      for (const c of batch) {
        const at = c.attributes as Record<string, unknown>;
        const chapter = String(at.chapter ?? "");
        const title = (at.title as string) || "";
        // The manga-404 fix: publisher-external chapters (official links) and
        // page-less rows are NOT readable in-app — listing them produced
        // "chapter unavailable / 404" taps in the reader. Only chapters that
        // actually carry pages reach the list.
        const external = (at.externalUrl as string) || "";
        const pages = (at.pages as number) || 0;
        if (external || pages <= 0) continue;
        rows.push({
          id: String(c.id),
          chapter: chapter || title,
          title: title || (chapter ? `Chapter ${chapter}` : "Oneshot"),
          language: (at.translatedLanguage as string) || undefined,
          scanlator: at.scanlationGroup ? (at.scanlationGroup as { name?: string }).name || undefined : undefined,
          date: (at.publishAt as string) || undefined,
        });
      }
      offset += batch.length;
      const total = data?.total ?? 0;
      if (batch.length < LIMIT || offset >= total || rows.length >= MAX_ROWS) break;
    }
    // ascending already — the reader's next = chapters[idx + 1]
    return rows;
  },
  async pages(ctx, chapterId) {
    // The MangaDex 404 fix, engine side: at-home answers 404 for chapters
    // rotated off the CDN and 429/5xx under load — those behave differently.
    const { status, data } = await mdGetStatus<{ chapter?: { hash: string; data: string[]; dataSaver: string[] } }>(
      `${API}/at-home/server/${encodeURIComponent(chapterId)}`
    );
    const ch = data?.chapter;
    const base = ch?.hash;
    const files0 = ch ? (ch.data.length ? ch.data : ch.dataSaver) : [];
    if (!ch || !base || !files0.length) {
      if (status === 404) {
        throw new EngineError("This chapter was removed or rotated off the MangaDex CDN — try another chapter or scanlation", ctx.src.id);
      }
      if (ch && !files0.length) {
        // 200 but empty files — the report exists yet storage holds nothing
        throw new EngineError("This chapter's files were rotated off the MangaDex CDN — try another chapter or scanlation", ctx.src.id);
      }
      throw new EngineError("MangaDex is unreachable right now — check the network and retry", ctx.src.id);
    }
    const files = files0;
    // uploads.mangadex.org serves /data/<hash>/<file> for every chapter that
    // still has files in storage (verified 200) and never hotlinks wrong.
    return files.map((f) => imgWrap(`https://uploads.mangadex.org/data/${base}/${f}`));
  },
};

export function mdEngineFactory(_id: string): MangaEngine {
  return mangadexEngine;
}

export type { MangaDetails, MangaCard };
