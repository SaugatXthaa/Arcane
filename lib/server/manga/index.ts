/**
 * Manga engine dispatcher — maps every catalog source to its template-family
 * driver and exposes one call surface for the /api/manga route.
 */
import { MANGA_SOURCES, type MangaSourceDef } from "./sources";
import type { MangaEngine, MangaCard, MangaChapterRow, MangaDetails } from "./engines/base";
import { imgWrap, type EngineContext } from "./engines/base";
import { themesiaEngine } from "./engines/themesia";
import { madaraEngine } from "./engines/madara";
import { mangadexEngine } from "./engines/mangadex";
import {
  mangahubEngine, zeistmangaEngine, gigaviewerEngine,
  natoEngine, weebcentralEngine, foolslideEngine,
  genericEngine, mangafireEngine,
} from "./engines/pack2";
import {
  ikenEngine2, keyoappEngine2, mangapillEngine, mangakatanaEngine, mangacatalogEngine,
} from "./engines/pack3";

export { MANGA_SOURCES, type MangaSourceDef };
export type { MangaCard, MangaChapterRow, MangaDetails, MangaEngine };

const ENGINES: Record<string, MangaEngine> = {
  manga_themesia: themesiaEngine,
  madara: madaraEngine,
  mangadex: mangadexEngine,
  mangahub: mangahubEngine,
  zeistmanga: zeistmangaEngine,
  keyoapp: keyoappEngine2,
  gigaviewer: gigaviewerEngine,
  manganato: natoEngine,
  mangakakalot: natoEngine,
  mangabat: natoEngine,
  mangatown: natoEngine,
  likemanga: natoEngine,
  mgeko: natoEngine,
  mangago: natoEngine,
  weebcentral: weebcentralEngine,
  mangafire: mangafireEngine,
  mangapill: mangapillEngine,
  mangakatana: mangakatanaEngine,
  bato: genericEngine,
  comick: genericEngine,
  iken: ikenEngine2,
  foolslide: foolslideEngine,
  // pizzareader rows are FoolSlide readers (hni-scantrad, hastateam, …)
  pizzareader: foolslideEngine,
  yiimanga: genericEngine,
  mangacatalog: mangacatalogEngine,
  atsumoe: themesiaEngine,
  mangaball: madaraEngine,
};

export function sourceById(id: string): MangaSourceDef | undefined {
  return MANGA_SOURCES.find((s) => s.id === id);
}

export function engineFor(src: MangaSourceDef): MangaEngine {
  return ENGINES[src.engine] || genericEngine;
}

export function catalogRows(adult: boolean): Array<{ id: string; name: string; engine: string; lang: string; language: string; icon: string; base: string; nsfw: boolean }> {
  return MANGA_SOURCES.filter((s) => adult || !s.nsfw).map((s) => ({
    id: s.id,
    name: s.name,
    engine: s.engine,
    lang: s.lang,
    language: s.language,
    icon: s.icon,
    base: s.base,
    nsfw: s.nsfw,
  }));
}

/**
 * Central cover re-wrap (the blank-covers bug): hotlink-guarded CDNs answer
 * 403 to any request whose Referer is not the SOURCE site itself — raw engine
 * cover URLs and relay urls without the referer param both 403 inside the app.
 * The route rewraps every cover against the source's own base exactly once.
 */
export function rewrapCover(cover: string, base: string): string {
  if (!cover) return cover;
  if (cover.startsWith("/api/manga-img?")) {
    const qs = new URLSearchParams(cover.slice("/api/manga-img?".length));
    if (qs.get("r")) return cover; // already carries the referer
    const u = qs.get("u") || "";
    if (!u) return cover;
    try {
      const target = Buffer.from(u, "base64url").toString("utf8");
      return imgWrap(target, base);
    } catch {
      return cover;
    }
  }
  if (/^https?:\/\//i.test(cover)) return imgWrap(cover, base);
  // source-relative path — absolutize against the source site, then relay
  if (cover.startsWith("/")) {
    try {
      return imgWrap(new URL(cover, base).toString(), base);
    } catch {
      return cover;
    }
  }
  return cover;
}

export function rewrapRowCovers<T extends { cover?: string }>(rows: T[], base: string): T[] {
  return rows.map((r) => (r.cover ? { ...r, cover: rewrapCover(r.cover, base) } : r));
}

export type { EngineContext };
