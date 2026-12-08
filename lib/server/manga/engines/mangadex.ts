/**
 * MangaDex engine — the ARCANE original driver, kept as the flagship source of
 * the multi-source catalog. Calls api.mangadex.org directly (uploads served
 * through /api/manga-img).
 */
import {
  imgWrap, type EngineContext, type MangaCard, type MangaChapterRow, type MangaDetails, type MangaEngine,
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
    const data = await mdGet<{ data: Array<Record<string, unknown>> }>(`${API}/manga/${mangaId}/feed?limit=500&order[chapter]=desc&translatedLanguage[]=en&translatedLanguage[]=ja&translatedLanguage[]=es&translatedLanguage[]=fr&translatedLanguage[]=pt&translatedLanguage[]=pt-br&translatedLanguage[]=ru&translatedLanguage[]=ar&translatedLanguage[]=id&translatedLanguage[]=vi&translatedLanguage[]=ko&translatedLanguage[]=zh&translatedLanguage[]=zh-hk&translatedLanguage[]=th&translatedLanguage[]=de&translatedLanguage[]=it&translatedLanguage[]=tr&translatedLanguage[]=pl&translatedLanguage[]=hu&translatedLanguage[]=nl&translatedLanguage[]=hi&translatedLanguage[]=fa&translatedLanguage[]=ms&translatedLanguage[]=tl&contentRating[]=safe&contentRating[]=suggestive&contentRating[]=erotica`);
    const rows: MangaChapterRow[] = [];
    for (const c of data?.data || []) {
      const at = c.attributes as Record<string, unknown>;
      const chapter = String(at.chapter ?? "");
      const title = (at.title as string) || "";
      rows.push({
        id: String(c.id),
        chapter: chapter || title,
        title: title || (chapter ? `Chapter ${chapter}` : "Oneshot"),
        language: (at.translatedLanguage as string) || undefined,
        scanlator: at.scanlationGroup ? (at.scanlationGroup as { name?: string }).name || undefined : undefined,
        date: (at.publishAt as string) || undefined,
      });
    }
    return rows;
  },
  async pages(ctx, chapterId) {
    const data = await mdGet<{ chapter?: { hash: string; data: string[]; dataSaver: string[] } }>(`${API}/at-home/server/${chapterId}`);
    const ch = data?.chapter;
    const base = ch?.hash;
    if (!base || !ch) throw new Error("MangaDex: chapter pages unavailable");
    const files = ch.data.length ? ch.data : ch.dataSaver;
    return (files || []).map((f) => imgWrap(`https://uploads.mangadex.org/data/${base}/${f}`));
  },
};

export function mdEngineFactory(_id: string): MangaEngine {
  return mangadexEngine;
}

export type { MangaDetails, MangaCard };
