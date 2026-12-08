/**
 * Manga engine base — shared types + fetch/parse helpers for every source
 * driver. All network traffic goes through the Cloudflare-aware cfhttp stack
 * (cookie jars, curl TLS fallback, DoH) and every foreign image URL is
 * wrapped through /api/manga-img so pages render inside the shells.
 */
import * as cheerio from "cheerio";
import { cfFetch, cfJson, cfFetchBinary, chromeHeaders, looksLikeChallenge } from "../../cfhttp";
import type { MangaSourceDef } from "../sources";

export interface MangaCard {
  id: string; // source-local id (slug, url path, uuid…)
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
  /** external chapters (e.g. official-publisher links) — not readable in-app */
  external?: string;
}

export interface MangaDetails extends MangaCard {
  description?: string;
  tags?: string[];
  chapters: MangaChapterRow[];
}

export interface EngineContext {
  src: MangaSourceDef;
  /** adult content unlocked (settings.contentAdult) */
  adult: boolean;
}

export class EngineError extends Error {
  constructor(message: string, public readonly sourceId?: string, public readonly challenge = false) {
    super(message);
  }
}

/* ----------------------------- fetch helpers ----------------------------- */

export async function engFetch(url: string, ctx: EngineContext, opts: { referer?: string; accept?: string; method?: string; body?: string; timeoutMs?: number; extraHeaders?: Record<string, string> } = {}): Promise<{ status: number; text: string }> {
  const res = await cfFetch(url, {
    method: opts.method,
    body: opts.body,
    headers: chromeHeaders(opts.extraHeaders, opts.referer || ctx.src.base + "/"),
    referer: opts.referer || ctx.src.base + "/",
    accept: opts.accept || "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    timeoutMs: opts.timeoutMs ?? 15000,
  });
  if (!res) throw new EngineError("source unreachable (no transport answered)", ctx.src.id);
  if (res.status === 403 || res.status === 503 || looksLikeChallenge(res.body)) {
    throw new EngineError("Cloudflare challenge on " + hostOf(url), ctx.src.id, true);
  }
  return { status: res.status, text: res.body };
}

export async function engJson<T>(url: string, ctx: EngineContext, opts: { referer?: string; method?: string; body?: string; accept?: string; extraHeaders?: Record<string, string> } = {}): Promise<T> {
  const res = await cfFetch(url, {
    method: opts.method,
    body: opts.body,
    headers: chromeHeaders({ ...(opts.extraHeaders || {}), Accept: "application/json, text/plain, */*" }, opts.referer || ctx.src.base + "/"),
    referer: opts.referer || ctx.src.base + "/",
    accept: "application/json, text/plain, */*",
    timeoutMs: 15000,
  });
  if (!res) throw new EngineError("source unreachable (no transport answered)", ctx.src.id);
  if (res.status === 403 || res.status === 503 || looksLikeChallenge(res.body)) {
    throw new EngineError("Cloudflare challenge on " + hostOf(url), ctx.src.id, true);
  }
  try {
    const json = JSON.parse(res.body) as Record<string, unknown>;
    // upstream error bodies are valid JSON — fail loudly instead of parsing
    // them into an empty list (the old silent-empty bug)
    if (res.status >= 400) {
      const msg = String(json.error || json.message || `source answered HTTP ${res.status}`);
      throw new EngineError(msg, ctx.src.id);
    }
    return json as T;
  } catch (e) {
    if (e instanceof EngineError) throw e;
    throw new EngineError("bad JSON from " + hostOf(url), ctx.src.id);
  }
}

export async function engBinary(url: string, referer: string): Promise<{ status: number; buffer: Buffer } | null> {
  return cfFetchBinary(url, { referer });
}

export function hostOf(url: string): string {
  try {
    return new URL(url).host;
  } catch {
    return url;
  }
}

/* ----------------------------- parse helpers ----------------------------- */

export function dom(html: string): cheerio.CheerioAPI {
  return cheerio.load(html);
}

export function abs(base: string, url: string | undefined | null): string {
  if (!url) return "";
  try {
    return new URL(url.trim(), base + "/").toString();
  } catch {
    return url || "";
  }
}

/** /api/manga-img wrapper — every foreign image goes through the relay.
 *  `referer` (the SOURCE site base, not the CDN) is critical: hotlink-protected
 *  page CDNs (readdetectiveconan, many madara/themesia CDNs) 403 any request
 *  whose Referer is the CDN's own origin — that was the "reader opens but every
 *  page is blank/502" bug. Engines pass ctx.src.base so the relay replays the
 *  referer the site itself would send. */
export function imgWrap(url: string, referer?: string): string {
  if (!url) return "";
  try {
    const bytes = new TextEncoder().encode(url);
    let bin = "";
    bytes.forEach((b) => (bin += String.fromCharCode(b)));
    const b64 = Buffer.from(bytes).toString("base64url");
    if (referer) {
      const rbytes = new TextEncoder().encode(referer);
      let rbin = "";
      rbytes.forEach((b) => (rbin += String.fromCharCode(b)));
      const rb64 = Buffer.from(rbytes).toString("base64url");
      return `/api/manga-img?u=${b64}&r=${rb64}`;
    }
    return `/api/manga-img?u=${b64}`;
  } catch {
    return url;
  }
}

export function cleanText(s: string | undefined | null): string {
  return (s || "").replace(/\s+/g, " ").trim();
}

export function cleanTitle(s: string): string {
  return cleanText(s)
    .replace(/\s*(manga|manhwa|manhua)\s*$/i, "")
    .replace(/[|【】《》]/g, "")
    .trim();
}

/** Next.js cards hide their markup inside <noscript> — .text() on the card
 *  serializes that markup into the "title". Strip tags and reject anything
 *  that still smells like markup so card titles are always clean words. */
export function stripTags(s: string): string {
  return cleanText(
    (s || "")
      .replace(/<[^>]*>/g, " ")
      .replace(/&[a-z#0-9]+;/gi, " ")
  );
}

export function looksLikeMarkup(s: string): boolean {
  const t = (s || "").trim();
  return !t || /^</.test(t) || /<img|<div|<span|style=|src=/i.test(t);
}

/** Best-effort card title: anchor title attr → first <img> WITH a real alt
 *  (lazy placeholders ship alt="") → heading text → stripped text. */
export function cardTitle($: import("cheerio").CheerioAPI, el: unknown): string {
  const a = $(el as never);
  const cand: Array<string | undefined> = [
    a.attr("title"),
    ...a
      .find("img")
      .map((_i, im) => $(im).attr("alt"))
      .get(),
    a.find("h2, h3, h4, .title, .series-title, figcaption").first().text(),
    a.text(),
  ];
  for (const c of cand) {
    const t = cleanTitle(stripTags(String(c ?? "")));
    if (t && !looksLikeMarkup(t) && t.length >= 2) return t;
  }
  return "";
}

/** First real cover url on a card: skip lazy data:/svg placeholders, then the
 *  <noscript> fallback img which carries the true src. */
export function cardCover($: import("cheerio").CheerioAPI, el: unknown, base: string): string {
  const a = $(el as never);
  const srcs: Array<string | undefined> = [
    ...a
      .find("img")
      .map((_i, im) => ($(im).attr("src") || "").trim())
      .get(),
  ];
  for (const s of srcs) {
    if (s && /^https?:/.test(s) && !/^data:/i.test(s)) return abs(base, s);
  }
  const noscriptHtml = a.find("noscript").first().html() || "";
  const m = noscriptHtml.match(/src=["']([^"']+)["']/i);
  if (m && /^https?:/.test(m[1])) return abs(base, m[1]);
  return "";
}

/* --------------------------- engine interface ---------------------------- */

export interface MangaEngine {
  browse(ctx: EngineContext, order: "popular" | "latest" | "rating", page: number): Promise<MangaCard[]>;
  search(ctx: EngineContext, q: string, page: number): Promise<MangaCard[]>;
  details(ctx: EngineContext, mangaId: string): Promise<MangaDetails>;
  chapters(ctx: EngineContext, mangaId: string): Promise<MangaChapterRow[]>;
  pages(ctx: EngineContext, chapterId: string): Promise<string[]>;
  /** engine probe — used by the catalog UI health dots (optional) */
  probe?(ctx: EngineContext): Promise<boolean>;
}

export function pageOf(page: number): number {
  return Math.max(1, Math.floor(page) || 1);
}

/** Chapter-number extraction that cannot be poisoned by row dates.
 *
 *  The "random 112, 115 only" bug: several engines stripped every non-digit
 *  from the row label — but MangaKatana rows embed the release date inside the
 *  same anchor ("Chapter 110 1/3" → "11013", "Chapter 112 2/2" → "1122"), so
 *  the reader showed mangled pseudo-numbers instead of the real sequence.
 *  Order of truth:
 *   1. the trailing numeric path segment of the chapter URL (site-canonical);
 *   2. `chapter/ch./ep.` + number inside the label (keeps 33.1-style decimals);
 *   3. the FIRST number inside the label (date fragments sit after a separator
 *      — grabbing the first run avoids them entirely). */
export function chapterNumberOf(href: string, label: string): string {
  // 1. url path: .../manga/<slug>/<number>[/...]
  try {
    const parts = new URL(href, "https://x.invalid").pathname.split("/").filter(Boolean);
    for (let i = parts.length - 1; i >= 0; i--) {
      if (/^\d+(\.\d+)?$/.test(parts[i])) return parts[i];
    }
  } catch {
    /* keep to the label */
  }
  const t = cleanText(label);
  // 2. explicit chapter prefix (decimal-safe)
  const m = t.match(/(?:chapter|ch\.?|episode|épisode)\s*([0-9]+(?:\.[0-9]+)?)/i);
  if (m) return m[1];
  // 3. first number run in the label
  const n = t.match(/([0-9]+(?:\.[0-9]+)?)/);
  if (n) return n[1];
  return t;
}
